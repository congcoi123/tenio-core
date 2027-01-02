#!/usr/bin/env python3
"""Run bounded real-client Stream/Message load against exact local Core binaries.

The existing quick, extended and Cluster runners are deliberately independent.
Only loopback fixtures, disposable Players and locally resolved JARs are used.
"""
from __future__ import annotations

import argparse
import ctypes
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

from artifact_origins import verify_classpath

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
HOST = "127.0.0.1"
MODULES = {
    "tenio-foundation": "tenio-foundation",    "tenio-api": "tenio-api",
    "tenio-services": "tenio-services",
    "tenio-transport-spi": "tenio-transport/tenio-transport-spi",
    "tenio-transport-nio": "tenio-transport/tenio-transport-nio",
    "tenio-transport-websocket": "tenio-transport/tenio-transport-websocket",
    "tenio-http": "tenio-http",
    "tenio-runtime": "tenio-runtime",
    "tenio-cluster": "tenio-cluster",
}
STANDALONE = set(MODULES) - {"tenio-cluster"}
SOURCE = HERE / "live" / "src"
SERVER_CLASS = "com.tenio.core.benchmark.live.server.LiveBenchmarkApplication"
DRIVER_CLASS = "com.tenio.core.benchmark.live.client.LiveLoadDriver"
SAMPLE_SECONDS = 5
SAMPLE_RESPONSE_SECONDS = 4
PORT_RECOVERY_SECONDS = 240
PORT_RESERVE = 64
RAM_SAMPLE_SECONDS = 1
DEFAULT_RAM_RESERVE_MIB = 2048
MIN_RAM_RESERVE_MIB = 1024
MAX_RAM_RESERVE_MIB = 65536
STARTUP_SECONDS = 35
DRAIN_SECONDS = 20
SHUTDOWN_SECONDS = 25
MAX_LOG_BYTES = 16 * 1024 * 1024
MAX_WORK = 10_000_000
MAX_SOAK_WORK = 37_200_000
SOAK_MIN_SECONDS = 1800
SOAK_MAX_SECONDS = 3600
LATENCY_WINDOW_SECONDS = 60
STANDARD_MAX_CLIENTS = 1000
LARGE_MAX_CLIENTS = 10_000
LARGE_READY_SECONDS = 600


def sha(path: Path) -> str:
    """Hash a local artifact's exact bytes."""
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def fingerprints(paths):
    """Fingerprint a collection without silently omitting absent files."""
    return {str(path): sha(path) for path in sorted(set(paths))}


def version(root: Path) -> str:
    """Read the actual reactor version from its parent POM."""
    return ET.parse(root / "pom.xml").getroot().findtext("{*}version")


def artifacts(root: Path, candidate: Path | None):
    """Select all nine binaries; a frozen candidate must match its passing receipt."""
    release = version(root)
    expected = None
    if candidate is not None:
        receipt = json.loads((candidate / "receipt.json").read_text(encoding="utf-8-sig"))
        if receipt.get("status") != "passed" or receipt.get("sourceInputs", {}).get("status") != "unchanged":
            raise ValueError("Frozen candidate lacks a passing unchanged-source gate")
        rows = [step["evidence"]["modules"] for step in receipt["steps"]
                if step["step"] == "reactor-artifacts" and step["status"] == "passed"]
        if len(rows) != 1 or len(rows[0]) != len(MODULES):
            raise ValueError("Frozen candidate has an invalid artifact inventory")
        expected = {row["module"]: row["sha256"].lower() for row in rows[0]}
        if set(expected) != set(MODULES):
            raise ValueError("Frozen candidate module mismatch")
    selected = {}
    for module, directory in MODULES.items():
        parent = candidate / module if candidate else root / directory / "target"
        jar = (parent / f"{module}-{release}.jar").resolve()
        value = sha(jar)
        if expected is not None and value != expected[module]:
            raise ValueError(f"Frozen artifact hash mismatch: {module}")
        selected[module] = jar
    return selected, expected is not None


def classpath(root: Path, selected):
    """Replace reactor outputs with exact JARs and reject unexpected TenIO duplicates."""
    original = (root / "tenio-runtime/target/standalone-test-classpath.txt").read_text(encoding="utf-8")
    outputs = {(root / directory / "target" / "classes").resolve(): module
               for module, directory in MODULES.items()}
    for module, directory in MODULES.items():
        outputs[(root / directory / "target" / selected[module].name).resolve()] = module
    tests = (root / "tenio-runtime/target/test-classes").resolve()
    seen = set()
    actual = []
    for raw in original.strip().split(os.pathsep):
        path = Path(raw).resolve()
        if path == tests:
            continue
        if path in outputs:
            name = outputs[path]
            if name in seen or name not in STANDALONE:
                raise ValueError(f"Duplicate or unexpected reactor entry: {name}")
            seen.add(name)
            actual.append(selected[name])
            continue
        if path.suffix.lower() != ".jar" or not path.is_file():
            raise ValueError(f"Invalid dependency entry: {path.name}")
        if any(path.name.startswith(name + "-") for name in (*MODULES, "tenio-common", "tenio-core", "tenio-parent",
                                                            "tenio-transport", "tenio-protocol")):
            raise ValueError(f"Unexpected duplicate TenIO artifact: {path.name}")
        actual.append(path)
    if seen != STANDALONE or len(set(actual)) != len(actual):
        raise ValueError("Incomplete or duplicate standalone classpath")
    reactor = [selected[module] for module in STANDALONE]
    verify_classpath(reactor, [path for path in actual if path not in reactor])
    return actual


def quote_argument(value):
    """Quote one Java argument-file token; no shell interpretation is used."""
    value = str(value)
    if any(ord(char) < 32 or char == '"' for char in value):
        raise ValueError("Invalid Java argument-file value")
    return '"' + value.replace("\\", "/") + '"'


def argfile(path, args):
    path.write_text("\n".join(map(quote_argument, args)) + "\n", encoding="utf-8")
    return "@" + str(path)


def bounded_int(minimum, maximum):
    def validate(text):
        value = int(text)
        if not minimum <= value <= maximum:
            raise argparse.ArgumentTypeError(f"choose {minimum}..{maximum}")
        return value
    return validate


def parse_arguments(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, help="frozen passing candidate directory")
    parser.add_argument("--java", type=Path, help="Java 21 executable; defaults to JAVA_HOME/bin/java")
    parser.add_argument("--transport", choices=("stream", "message", "both"), default="both")
    parser.add_argument("--clients", type=bounded_int(1, LARGE_MAX_CLIENTS), default=16)
    parser.add_argument("--large", action="store_true",
                        help="explicitly allow more than 1000 loopback clients, up to 10000")
    parser.add_argument("--rate", type=bounded_int(1, 50), default=5)
    parser.add_argument("--runs", type=bounded_int(1, 5), default=1,
                        help="independent JVM repetitions for each selected reliable transport")
    parser.add_argument("--warmup", type=bounded_int(0, 120), default=5)
    parser.add_argument("--seconds", type=bounded_int(1, 7200), default=10)
    parser.add_argument("--proof-chars", type=bounded_int(48, 4096), default=64)
    parser.add_argument("--calibrate", action="store_true", help="one fixed-rate peer and a deliberate 200ms scheduler pause")
    parser.add_argument("--smoke", action="store_true", help="restricted low-footprint validation profile")
    parser.add_argument("--min-free-ram-mib", type=bounded_int(MIN_RAM_RESERVE_MIB, MAX_RAM_RESERVE_MIB),
                        default=DEFAULT_RAM_RESERVE_MIB,
                        help="absolute available physical RAM reserve in MiB (default 2048, minimum 1024)")
    parser.add_argument("--allow-long", action="store_true", help="explicitly allow a phase beyond 120 seconds")
    parser.add_argument("--soak", action="store_true",
                        help="one 30-60 minute, 1 Hz endurance run (requires --allow-long)")
    parser.add_argument("--output", type=Path, help="parent output directory; a fresh run directory is created")
    args = parser.parse_args(argv)
    if args.clients > STANDARD_MAX_CLIENTS and not args.large:
        parser.error("more than 1000 clients require --large")
    if args.large and (args.smoke or args.calibrate):
        parser.error("--large cannot be combined with smoke or calibration")
    if args.seconds > 120 and not args.allow_long:
        parser.error("durations exceeding 120 seconds require --allow-long")
    if args.calibrate and (args.clients != 1 or args.rate < 10 or not 2 <= args.seconds <= 10 or args.warmup > 5):
        parser.error("calibration requires --clients 1 --rate >=10 --seconds 2..10 --warmup <=5")
    if args.smoke and (args.clients > 16 or args.rate > 20 or args.warmup > 5 or args.seconds > 30):
        parser.error("low-footprint smoke requires <=16 clients, <=20 Hz, <=5s warmup and <=30s measurement")
    if args.soak and (not args.allow_long or not SOAK_MIN_SECONDS <= args.seconds <= SOAK_MAX_SECONDS
                      or args.rate != 1 or args.runs != 1 or args.transport == "both"
                      or args.smoke or args.calibrate):
        parser.error("--soak requires --allow-long, 1800..3600 seconds, 1 Hz, one transport and one run")
    work_limit = MAX_SOAK_WORK if args.soak else MAX_WORK
    if args.clients * args.rate * (args.warmup + args.seconds) > work_limit:
        parser.error(f"scheduled workload exceeds {work_limit} operations; lower rate, clients or duration")
    return args


def java_tools(explicit):
    java = explicit
    if java is None and "JAVA_HOME" in os.environ:
        java = Path(os.environ["JAVA_HOME"]) / "bin" / ("java.exe" if os.name == "nt" else "java")
    if java is None:
        raise ValueError("Set JAVA_HOME to a Java 21 JDK or pass --java")
    java = java.resolve()
    javac = java.with_name("javac.exe" if os.name == "nt" else "javac")
    if not java.is_file() or not javac.is_file():
        raise ValueError("Java and javac executables are required from the same JDK")
    detail = subprocess.run([str(java), "-version"], capture_output=True, text=True, timeout=10, check=True)
    identity = detail.stdout + detail.stderr
    if '"21.' not in identity and '"21"' not in identity:
        raise ValueError("Use Java 21 for this benchmark")
    return java, javac, identity.strip()


def choose_port():
    """Reserve an available loopback port briefly; actual bind/readiness is checked later."""
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


def config(path, kind, port, args):
    provider = "nio-tcp" if kind == "stream" else "netty-websocket"
    # Small explicit headroom; one loopback IP is intentionally shared by the test clients.
    cap = args.clients + 4
    path.write_text(f"""<Server schemaVersion="2">
  <Properties><Property name="profile">default</Property></Properties>
  <Network>
    <Transports><Transport name="game" provider="{provider}" port="{port}"/></Transports>
    <Properties>
      <Property name="max-connections-per-ip">{cap}</Property>
      <Property name="packet-compression-threshold-bytes">0</Property>
    </Properties>
  </Network>
  <Configuration><Properties>
    <Property name="max-number-players">{cap}</Property>
    <Property name="keep-player-on-disconnection">false</Property>
  </Properties></Configuration>
</Server>
""", encoding="utf-8")


def lines(path):
    if not path.exists():
        return []
    if path.stat().st_size > MAX_LOG_BYTES:
        raise ValueError(f"Fixture log limit exceeded: {path.name}")
    text = path.read_text(encoding="utf-8", errors="replace")
    if text and not text.endswith("\n"):
        text = text[:text.rfind("\n") + 1]
    return text.splitlines()


def records(path, prefix):
    return [json.loads(line[len(prefix):]) for line in lines(path) if line.startswith(prefix)]


def wait_marker(process, path, marker, seconds):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        found = lines(path).count(marker)
        if found == 1:
            return
        if found > 1:
            raise ValueError(f"Duplicate completion marker {marker}")
        if process.poll() is not None:
            raise ValueError(f"Fixture exited before {marker}: {process.returncode}")
        time.sleep(0.05)
    raise TimeoutError(f"Fixture did not emit {marker}")


def control(process, command):
    if process.poll() is not None:
        raise ValueError(f"Server exited before {command}")
    process.stdin.write(command + "\n")
    process.stdin.flush()


def stop_owned(process):
    """Stop only a child explicitly created by this invocation."""
    if process is not None and process.poll() is None:
        process.terminate()
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=5)


def reserve_probe(port):
    """Reserve a distinct bound source before a large workload consumes ephemeral ports."""
    for _ in range(8):
        sock = socket.socket()
        try:
            sock.bind((HOST, 0))
            if sock.getsockname()[1] != port:
                return sock
        except OSError:
            sock.close()
            raise
        sock.close()
    raise ValueError("Could not select distinct source port for closure probe")


def verify_refused(port, probe):
    """Require actual refusal, not a timeout or allocation failure, after server exit."""
    source = probe.getsockname()
    if source[1] == port:
        raise ValueError("Closure probe source and destination must differ")
    probe.settimeout(5)
    try:
        probe.connect((HOST, port))
    except ConnectionRefusedError:
        return
    except TimeoutError as error:
        raise ValueError("Retired listener did not refuse within the probe deadline") from error
    raise ValueError("Retired listener is still reachable")


def windows_port_headroom():
    """Read IPv4 dynamic range and unique occupied local ports without changing OS settings."""
    import re
    result = subprocess.run(["netsh", "int", "ipv4", "show", "dynamicport", "tcp"],
                            capture_output=True, text=True, timeout=10, check=True)
    values = [int(value) for value in re.findall(r":\s*(\d+)\s*$", result.stdout, re.MULTILINE)]
    if len(values) != 2 or values[0] < 1 or values[1] < 1 or sum(values) > 65536:
        raise ResourceSafetyError("Unable to determine Windows dynamic TCP port range")
    start, count = values
    output = subprocess.run(["netstat", "-ano", "-p", "tcp"], capture_output=True,
                            text=True, timeout=15, check=True).stdout
    occupied = set()
    for row in output.splitlines():
        fields = row.split()
        if len(fields) >= 3 and fields[0] == "TCP" and ":" in fields[1]:
            local = fields[1].rsplit(":", 1)[1]
            if local.isdecimal() and start <= int(local) < start + count:
                occupied.add(int(local))
    return {"rangeStart": start, "rangeCount": count, "occupiedPorts": len(occupied),
            "availablePorts": count - len(occupied)}


def wait_for_port_headroom(args, folder):
    """Bound the pre-workload wait on Windows; do not replay a failed cell."""
    if os.name != "nt" or args.clients <= STANDARD_MAX_CLIENTS:
        return None
    required = args.clients + PORT_RESERVE
    deadline = time.monotonic() + PORT_RECOVERY_SECONDS
    while True:
        sample = checked_host_memory()
        if sample is not None:
            ensure_memory_headroom(sample, args.min_free_ram_mib)
        if shutil.disk_usage(folder).free < 1024**3:
            raise ResourceSafetyError("Insufficient disk space during port recovery")
        ports = windows_port_headroom()
        if ports["availablePorts"] >= required:
            return ports
        if ports["rangeCount"] < required or time.monotonic() >= deadline:
            raise ResourceSafetyError(f"Only {ports['availablePorts']} dynamic TCP ports available; requires {required}")
        time.sleep(RAM_SAMPLE_SECONDS)


def process_resources(pid):
    """Best-effort OS counters; absence is null, not zero or proof of stability."""
    try:
        if os.name == "nt":
            from ctypes import wintypes

            class Counters(ctypes.Structure):
                _fields_ = [("cb", wintypes.DWORD), ("PageFaultCount", wintypes.DWORD),
                            ("PeakWorkingSetSize", ctypes.c_size_t), ("WorkingSetSize", ctypes.c_size_t),
                            ("QuotaPeakPagedPoolUsage", ctypes.c_size_t), ("QuotaPagedPoolUsage", ctypes.c_size_t),
                            ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t), ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                            ("PagefileUsage", ctypes.c_size_t), ("PeakPagefileUsage", ctypes.c_size_t),
                            ("PrivateUsage", ctypes.c_size_t)]

            kernel = ctypes.WinDLL("kernel32", use_last_error=True)
            psapi = ctypes.WinDLL("psapi", use_last_error=True)
            kernel.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
            kernel.OpenProcess.restype = wintypes.HANDLE
            kernel.CloseHandle.argtypes = [wintypes.HANDLE]
            psapi.GetProcessMemoryInfo.argtypes = [wintypes.HANDLE, ctypes.POINTER(Counters), wintypes.DWORD]
            kernel.GetProcessHandleCount.argtypes = [wintypes.HANDLE, ctypes.POINTER(wintypes.DWORD)]
            kernel.GetProcessTimes.argtypes = [wintypes.HANDLE] + [ctypes.POINTER(wintypes.FILETIME)] * 4
            handle = kernel.OpenProcess(0x0410, False, pid)
            if not handle:
                return None
            try:
                counters = Counters()
                counters.cb = ctypes.sizeof(counters)
                handles = wintypes.DWORD()
                times = [wintypes.FILETIME() for _ in range(4)]
                if not psapi.GetProcessMemoryInfo(handle, ctypes.byref(counters), counters.cb):
                    return None
                handle_count = handles.value if kernel.GetProcessHandleCount(handle, ctypes.byref(handles)) else None
                cpu = None
                if kernel.GetProcessTimes(handle, *(ctypes.byref(t) for t in times)):
                    cpu = sum((t.dwHighDateTime << 32) + t.dwLowDateTime for t in times[2:]) * 100
                return {"rssBytes": counters.WorkingSetSize, "privateBytes": counters.PrivateUsage,
                        "handles": handle_count, "cpuNanos": cpu}
            finally:
                kernel.CloseHandle(handle)
        proc = Path("/proc") / str(pid)
        status = {}
        for line in (proc / "status").read_text().splitlines():
            if line.startswith(("VmRSS:", "RssAnon:", "Threads:")):
                key, value = line.split(":", 1)
                status[key] = int(value.split()[0]) * (1 if key == "Threads" else 1024)
        stat = (proc / "stat").read_text().rsplit(")", 1)[1].split()
        cpu = int((int(stat[11]) + int(stat[12])) * 1_000_000_000 / os.sysconf("SC_CLK_TCK"))
        return {"rssBytes": status.get("VmRSS"), "anonymousBytes": status.get("RssAnon"),
                "threads": status.get("Threads"), "handles": len(list((proc / "fd").iterdir())),
                "cpuNanos": cpu}
    except (OSError, ValueError, IndexError, AttributeError):
        return None


def validate_phase(row, planned, calibration):
    """Reconcile every scheduled action and all histogram populations."""
    offered, sent, ack, unsent, pending = (row[key] for key in
                                         ("offered", "sent", "acknowledged", "unsent", "outstanding"))
    if any(type(value) is not int or value < 0 for value in (offered, sent, ack, unsent, pending)):
        raise ValueError("Negative or invalid outcome count")
    if offered != planned or offered != sent + unsent or sent != ack or pending != 0:
        raise ValueError("Incomplete or unreconciled reliable traffic")
    if not 0 <= row["acknowledgedWithinWindow"] <= ack or row["nominalSeconds"] < 0 or row["offeringDurationSeconds"] < row["nominalSeconds"] or row["drainDurationSeconds"] < 0:
        raise ValueError("Invalid measured window")
    if row["dueToAck"]["samples"] != ack or row["sendToAck"]["samples"] != ack or row["launchLag"]["samples"] != offered:
        raise ValueError("Missing or duplicate latency observations")
    if row["nominalSeconds"] >= LATENCY_WINDOW_SECONDS:
        validate_windows(row, planned)
    if calibration:
        if unsent == 0 or row["launchLag"]["maxMs"] < 100:
            raise ValueError("Known scheduling pause was hidden by the driver")
    elif unsent != 0:
        raise ValueError("Nominal fixed-rate workload missed scheduled actions")


def validate_windows(row, planned):
    """Reconcile bounded minute cohorts from scheduled due times, including the final partial minute."""
    seconds = row["nominalSeconds"]
    windows = row.get("minuteWindows")
    if type(seconds) is not int or seconds <= 0 or planned % seconds != 0:
        raise ValueError("Invalid minute window duration")
    expected = (seconds + LATENCY_WINDOW_SECONDS - 1) // LATENCY_WINDOW_SECONDS
    if not isinstance(windows, list) or len(windows) != expected:
        raise ValueError("Missing or duplicate minute latency windows")
    totals = {key: 0 for key in ("sent", "acknowledged", "unsent")}
    for index, window in enumerate(windows):
        start = index * LATENCY_WINDOW_SECONDS
        duration = min(LATENCY_WINDOW_SECONDS, seconds - start)
        if window["startSecond"] != start or window["durationSeconds"] != duration:
            raise ValueError("Incorrect minute window boundary")
        for key in totals:
            value = window[key]
            if type(value) is not int or value < 0:
                raise ValueError("Invalid minute window count")
            totals[key] += value
        if (window["sent"] + window["unsent"] != duration * (planned // seconds)
                or window["sent"] != window["acknowledged"]
                or window["dueToAck"]["samples"] != window["acknowledged"]
                or window["sendToAck"]["samples"] != window["acknowledged"]):
            raise ValueError("Unreconciled minute latency window")
    if any(totals[key] != row[key] for key in totals):
        raise ValueError("Minute windows do not reconcile with phase totals")


class ResourceSafetyError(ValueError):
    """The host cannot safely run the requested workload at this moment."""


def host_memory():
    """Read available host physical memory without starting another process."""
    try:
        if os.name == "nt":
            from ctypes import wintypes

            class MemoryStatus(ctypes.Structure):
                _fields_ = [
                    ("length", wintypes.DWORD), ("load", wintypes.DWORD),
                    ("totalPhysical", ctypes.c_ulonglong), ("availablePhysical", ctypes.c_ulonglong),
                    ("totalPageFile", ctypes.c_ulonglong), ("availablePageFile", ctypes.c_ulonglong),
                    ("totalVirtual", ctypes.c_ulonglong), ("availableVirtual", ctypes.c_ulonglong),
                    ("availableExtendedVirtual", ctypes.c_ulonglong),
                ]

            status = MemoryStatus()
            status.length = ctypes.sizeof(status)
            kernel = ctypes.WinDLL("kernel32", use_last_error=True)
            kernel.GlobalMemoryStatusEx.argtypes = [ctypes.POINTER(MemoryStatus)]
            kernel.GlobalMemoryStatusEx.restype = wintypes.BOOL
            if kernel.GlobalMemoryStatusEx(ctypes.byref(status)):
                return {"totalPhysicalBytes": status.totalPhysical,
                        "freePhysicalBytes": status.availablePhysical, "source": "windows"}
            return None
        if sys.platform.startswith("linux"):
            values = {}
            for line in Path("/proc/meminfo").read_text(encoding="ascii").splitlines():
                key, _, value = line.partition(":")
                if key in ("MemTotal", "MemAvailable"):
                    values[key] = int(value.split()[0]) * 1024
            if "MemAvailable" in values and "MemTotal" in values:
                return {"totalPhysicalBytes": values["MemTotal"],
                        "freePhysicalBytes": values["MemAvailable"], "source": "linux"}
    except (OSError, ValueError, AttributeError):
        return None
    return None


def ensure_memory_headroom(sample, reserve_mib):
    """Reject insufficient host RAM with measured and required headroom."""
    total = sample["totalPhysicalBytes"]
    available = sample["freePhysicalBytes"]
    if total <= 0 or not 0 <= available <= total:
        raise ValueError("Invalid host memory measurement")
    if not MIN_RAM_RESERVE_MIB <= reserve_mib <= MAX_RAM_RESERVE_MIB:
        raise ValueError("Invalid configured RAM reserve")
    required = reserve_mib * 1024**2
    if available < required:
        raise ResourceSafetyError(
            f"Available physical RAM {available / 1024**3:.2f} GiB "
            f"({available / total:.1%} of {total / 1024**3:.2f} GiB); "
            f"requires at least {required / 1024**3:.2f} GiB ({required / total:.1%}). "
            "Free memory before retrying.")


def checked_host_memory():
    """Require OS RAM telemetry where supported; elsewhere the JVM provides the bounded fallback."""
    sample = host_memory()
    if sample is None and (os.name == "nt" or sys.platform.startswith("linux")):
        raise ResourceSafetyError("Host physical memory measurement unavailable")
    return sample


def expected_capacities(processors, heap, players, rooms):
    """Compute the expected automatic defaults independently from observed JVM and fixture intent."""
    if min(processors, heap, players, rooms) <= 0:
        raise ValueError("Invalid effective JVM or fixture inputs")
    lanes = max(1, min(players + rooms, processors * 128, 16384, heap // (128 * 1024)))
    commands = max(1, min(2 * lanes, heap // (32 * 1024)))
    return {"commandCapacity": commands, "commandLaneCapacity": min(lanes, commands),
            "pendingCommandByteCapacity": max(1, min(64 * 1024**2, heap // 16)),
            "admissionCapacity": max(1, min(players, processors * 16, 256, heap // (256 * 1024))),
            "adminCapacity": max(1, min(processors, 4, heap // (16 * 1024**2))),
            "outboundBudgetCapacityBytes": max(1, min(256 * 1024**2, heap // 8))}


def validate_server_sample(sample, sequence, clients, baseline=None):
    """Validate a fresh sample, population limits, positive capacities and stable effective JVM inputs."""
    if sample["sequence"] != sequence:
        raise ValueError(f"Expected fresh server resource sample {sequence}, got {sample['sequence']}")
    if sample["maxPlayers"] != clients + 4 or sample["maxRooms"] != 1000:
        raise ValueError("Unexpected fixture population limits")
    expected = expected_capacities(sample["effectiveProcessors"], sample["effectiveHeapBytes"],
                                   sample["maxPlayers"], sample["maxRooms"])
    expected["listenerCapacity"] = min(65535, clients + 4 + expected["admissionCapacity"])
    if any(sample[key] != value for key, value in expected.items()):
        raise ValueError("Automatic resource ceilings differ from expected fixture values")
    stable = ("effectiveProcessors", "effectiveHeapBytes", "heapMax", "maxPlayers", "maxRooms", *expected)
    if baseline is not None and any(sample[key] != baseline[key] for key in stable):
        raise ValueError("Effective sizing unexpectedly changed during workload")
    if not 0 <= sample["heapUsed"] <= sample["heapMax"] or sample["heapMax"] <= 0:
        raise ValueError("Invalid heap sample")
    if not 0 <= sample["outboundBudgetUsedBytes"] <= sample["outboundBudgetCapacityBytes"]:
        raise ValueError("Shared outbound workload budget was exceeded")


def await_initial_sample(process, path):
    """Wait for the server's first snapshot before admitting any load clients."""
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        samples = records(path, "LIVE_SAMPLE ")
        if samples:
            return samples[-1]
        if process.poll() is not None:
            raise ValueError("Server exited before initial resource sample")
        time.sleep(0.05)
    raise TimeoutError("Missing initial server resource sample")


def missing_driver_result(log, server_samples, returncode, clients):
    """Distinguish a client process failure from a malformed result."""
    if returncode == 0:
        return "Missing client result from a successful process exit"
    ready = f"LIVE_CLIENTS_READY {clients}" in log
    stage = "after client readiness" if ready else "during client admission"
    exception = next((line for line in log if "OutOfMemoryError" in line), "")
    if not exception:
        exception = next((line for line in log if line.startswith("Exception in thread ")), "")
    observed = server_samples[-1]["loginCount"] if server_samples else None
    detail = f"Client exited {returncode} {stage}"
    if observed is not None:
        detail += f"; last sampled login count {observed}/{clients}"
    if exception:
        detail += f"; {exception}"
    return detail


def driver_heap_mib(kind, args):
    """Bound the independent driver heap; large Message soaks need additional JDK client headroom."""
    if args.calibrate or args.smoke:
        return 128
    if args.clients <= STANDARD_MAX_CLIENTS:
        return 512
    return 2048 if args.soak and kind == "message" else 1024


def run_cell(java, cp, kind, args, folder):
    """Run one real server and independent client JVM with owned bounded cleanup."""
    folder.mkdir()
    xml = folder / "fixture.xml"
    logs = folder / "log4j2.xml"
    logs.write_text('<Configuration status="off"><Appenders><Console name="Probe"><PatternLayout pattern="%level %m%n%throwable"/></Console></Appenders><Loggers><Root level="error"><AppenderRef ref="Probe"/></Root></Loggers></Configuration>', encoding="utf-8")
    server_log, client_log = folder / "server.log", folder / "client.log"
    server, client, probe = None, None, None
    samples = []
    ram_samples = []
    low_footprint = args.calibrate or args.smoke
    large = args.clients > STANDARD_MAX_CLIENTS
    driver_heap = driver_heap_mib(kind, args)
    result = {"transport": kind, "status": "failed", "port": None,
              "driverHeapMaxMiB": driver_heap,
              "resourceGuard": f"absolute: {args.min_free_ram_mib} MiB available"}
    try:
        result["phase"] = "port-preflight"
        result["portHeadroom"] = wait_for_port_headroom(args, folder)
        port = choose_port()
        result["port"] = port
        config(xml, kind, port, args)
        probe = reserve_probe(port)
        result["closureProbeSourcePort"] = probe.getsockname()[1]
        result["phase"] = "server-startup"
        initial_host = checked_host_memory()
        if initial_host is not None:
            ram_samples.append({"time": datetime.now(timezone.utc).isoformat(), **initial_host})
            ensure_memory_headroom(initial_host, args.min_free_ram_mib)
        server_args = argfile(folder / "server.args", [
            "-Xms128m" if low_footprint else "-Xms256m",
            "-Xmx256m" if low_footprint else ("-Xmx2g" if large else "-Xmx1g"),
            "-Djava.awt.headless=true",
            "-Dlog4j.configurationFile=" + logs.as_uri(), "-cp", cp, SERVER_CLASS,
            "--profile=default", "--server-address=" + HOST, "--config=" + str(xml)])
        with server_log.open("wb") as out:
            server = subprocess.Popen([str(java), server_args], cwd=folder, stdin=subprocess.PIPE,
                                      stdout=out, stderr=subprocess.STDOUT, text=True)
        wait_marker(server, server_log, "LIVE_READY", STARTUP_SECONDS)
        initial = await_initial_sample(server, server_log)
        validate_server_sample(initial, 1, args.clients)
        ensure_memory_headroom(initial, args.min_free_ram_mib)
        if driver_heap == 2048:
            needed = (args.min_free_ram_mib + driver_heap) * 1024**2
            if initial["freePhysicalBytes"] < needed:
                raise ResourceSafetyError(
                    f"Large Message soak driver needs {driver_heap} MiB heap plus the "
                    f"{args.min_free_ram_mib} MiB RAM reserve after server startup; "
                    f"observed {initial['freePhysicalBytes'] / 1024**2:.0f} MiB available")
        driver_args = argfile(folder / "client.args", [
            "-Xms64m" if low_footprint else "-Xms128m",
            f"-Xmx{driver_heap}m", "-XX:+ExitOnOutOfMemoryError",
            "-Xlog:gc*:file=driver-gc.log:time,uptime,level,tags:filecount=3,filesize=10M",
            "-cp", cp, DRIVER_CLASS, kind, port, args.clients,
            args.rate, args.warmup, args.seconds, args.proof_chars, str(args.calibrate).lower()])
        result["phase"] = "client-workload"
        with client_log.open("wb") as out:
            client = subprocess.Popen([str(java), driver_args], cwd=folder, stdout=out,
                                      stderr=subprocess.STDOUT)
        # Admission is serial and every handshake has a finite timeout. Allow a bounded total
        # readiness window, then measure from the actual driver readiness marker.
        ready_deadline = time.monotonic() + min(LARGE_READY_SECONDS if large else 120,
                                               STARTUP_SECONDS + args.clients * 0.1)
        measure_deadline = None
        next_sample = 0.0
        next_ram_sample = 0.0
        high_heap = 0
        high_cpu = 0
        last_sequence = 1
        sample_deadline = None
        while client.poll() is None:
            now = time.monotonic()
            if "LIVE_CLIENTS_READY " + str(args.clients) in lines(client_log) and measure_deadline is None:
                measure_deadline = now + args.warmup + args.seconds + DRAIN_SECONDS * 2
            if now > (measure_deadline if measure_deadline is not None else ready_deadline):
                raise TimeoutError("Driver readiness or finite workload deadline exceeded")
            if server.poll() is not None:
                raise ValueError("Server exited during client workload")
            if now >= next_ram_sample:
                current_host = checked_host_memory()
                if current_host is not None:
                    ram_samples.append({"time": datetime.now(timezone.utc).isoformat(), **current_host})
                    ensure_memory_headroom(current_host, args.min_free_ram_mib)
                next_ram_sample = now + RAM_SAMPLE_SECONDS
            if sample_deadline is not None:
                current = records(server_log, "LIVE_SAMPLE ")
                if len(current) > last_sequence:
                    if len(current) != last_sequence + 1:
                        raise ValueError("Unexpected duplicate or extra server resource samples")
                    last = current[-1]
                    validate_server_sample(last, last_sequence + 1, args.clients, initial)
                    last_sequence += 1
                    sample_deadline = None
                    high_heap = high_heap + 1 if last["heapUsed"] > last["heapMax"] * 0.85 else 0
                    ensure_memory_headroom(last, args.min_free_ram_mib)
                    if high_heap >= 6:
                        raise ResourceSafetyError("Server heap exceeded 85% for six fresh samples")
                elif now >= sample_deadline:
                    raise TimeoutError("Server failed to return a fresh resource sample")
            if now >= next_sample and sample_deadline is None:
                control(server, "SAMPLE")
                sample_deadline = now + SAMPLE_RESPONSE_SECONDS
                sample = {"time": datetime.now(timezone.utc).isoformat(), "monotonic": now,
                          "server": process_resources(server.pid), "driver": process_resources(client.pid)}
                if samples:
                    old = samples[-1]
                    cpus = os.cpu_count() or 1
                    utilizations = []
                    for process in ("server", "driver"):
                        a = (sample[process] or {}).get("cpuNanos")
                        b = (old[process] or {}).get("cpuNanos")
                        if a is not None and b is not None:
                            utilization = (a - b) / (1e9 * (now - old["monotonic"]) * cpus)
                            sample[process + "CpuFractionOfHost"] = utilization
                            utilizations.append(utilization)
                    high_cpu = high_cpu + 1 if utilizations and max(utilizations) > 0.85 else 0
                samples.append(sample)
                if high_cpu >= 6:
                    raise ResourceSafetyError("Server or driver CPU exceeded 85% of host capacity for six samples")
                available_disk = shutil.disk_usage(folder).free
                if available_disk < 1024**3:
                    raise ResourceSafetyError(f"Only {available_disk / 1024**3:.2f} GiB log disk space available; requires 1 GiB")
                next_sample = now + SAMPLE_SECONDS
            time.sleep(0.1)
        output = records(client_log, "LIVE_RESULT ")
        if not output:
            raise ValueError(missing_driver_result(lines(client_log), records(server_log, "LIVE_SAMPLE "),
                                                   client.returncode, args.clients))
        if len(output) != 1:
            raise ValueError("Duplicate client result")
        measured = output[0]
        result["driver"] = measured
        expected_format = "zero" if kind == "stream" else "msgpack"
        expected = {"transport": kind, "format": expected_format, "clients": args.clients,
                    "rate": args.rate, "proofChars": args.proof_chars, "calibration": args.calibrate}
        if any(measured.get(key) != value for key, value in expected.items()):
            raise ValueError("Driver result does not identify the requested fixture")
        validate_phase(measured["warmup"], args.clients * args.rate * args.warmup, False)
        validate_phase(measured["measurement"], args.clients * args.rate * args.seconds, args.calibrate)
        if client.returncode:
            raise ValueError(f"Client exited {client.returncode}")
        result["phase"] = "drain"
        control(server, "DRAIN")
        wait_marker(server, server_log, "LIVE_DRAINED", DRAIN_SECONDS)
        snapshots = records(server_log, "LIVE_SAMPLE ")
        expected_samples = last_sequence + (1 if sample_deadline is not None else 0) + 1
        if len(snapshots) != expected_samples:
            raise ValueError("Missing, duplicate or extra startup/workload/drained server samples")
        for sequence, snapshot in enumerate(snapshots, 1):
            validate_server_sample(snapshot, sequence, args.clients, initial)
        last = snapshots[-1]
        total = measured["warmup"]["acknowledged"] + measured["measurement"]["acknowledged"]
        if last["connections"] != 0 or last["players"] != 0 or last["rooms"] != 0:
            raise ValueError("Framework objects remain after drain")
        if last["handled"] != total or last["loginCount"] != args.clients:
            raise ValueError("Server execution and client acknowledgement counts differ")
        if last["commandRejected"] != 0 or last["commandOutstanding"] != 0:
            raise ValueError("Shared execution rejected or retained application work")
        if last["outboundBudgetUsedBytes"] != 0 or any(
                not 0 <= sample["outboundBudgetUsedBytes"] <= sample["outboundBudgetCapacityBytes"]
                for sample in snapshots):
            raise ValueError("Shared outbound workload budget was exceeded or retained after drain")
        result["phase"] = "shutdown"
        control(server, "STOP")
        server.wait(timeout=SHUTDOWN_SECONDS)
        if server.returncode or lines(server_log).count("LIVE_STOPPED") != 1:
            raise ValueError("Server failed to stop normally")
        result["phase"] = "closure-probe"
        verify_refused(port, probe)
        if any(line.startswith("ERROR ") for line in lines(server_log)):
            raise ValueError("Unexpected framework error recorded in server log")
        result["status"] = "passed"
        result["phase"] = "completed"
    except ResourceSafetyError as error:
        result["status"] = "aborted"
        result["error"] = str(error)
    except (OSError, ValueError, TimeoutError, subprocess.TimeoutExpired, KeyError) as error:
        result["error"] = str(error)
        if isinstance(error, OSError):
            result["socketErrno"] = error.errno
            result["socketWinError"] = getattr(error, "winerror", None)
    finally:
        if probe is not None:
            probe.close()
        stop_owned(client)
        stop_owned(server)
        (folder / "os-samples.json").write_text(json.dumps(samples, indent=2), encoding="utf-8")
        (folder / "host-memory-samples.json").write_text(json.dumps(ram_samples, indent=2), encoding="utf-8")
        try:
            result["serverSamples"] = records(server_log, "LIVE_SAMPLE ")
        except (ValueError, json.JSONDecodeError):
            result["serverSamples"] = []
            result["status"] = "failed"
            result["error"] = "Invalid server sample evidence"
        (folder / "cell.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    return result


def main(argv=None):
    args = parse_arguments(argv)
    output = (args.output or HERE / "target" / "live").resolve()
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    receipt = {"schemaVersion": 1, "status": "failed", "productionCapacityVerified": False,
               "startedAt": datetime.now(timezone.utc).isoformat(), "cells": [],
               "settings": {key: str(value) if isinstance(value, Path) else value
                            for key, value in vars(args).items()},
               "host": {"platform": platform.platform(), "architecture": platform.machine(),
                        "logicalCpus": os.cpu_count(), "processor": platform.processor()}}
    print(f"Live benchmark evidence: {run}", flush=True)
    try:
        initial_host = checked_host_memory()
        if initial_host is not None:
            receipt["initialHostMemory"] = initial_host
            ensure_memory_headroom(initial_host, args.min_free_ram_mib)
        java, javac, identity = java_tools(args.java)
        selected, verified = artifacts(ROOT, args.candidate)
        dependencies = classpath(ROOT, selected)
        source = sorted(SOURCE.rglob("*.java"))
        if not source:
            raise ValueError("No live fixture sources")
        inputs = [*selected.values(), *dependencies, *source, Path(__file__),
                  HERE / "run-live.cmd", HERE / "run-live.sh",
                  ROOT / "tenio-runtime/target/standalone-test-classpath.txt"]
        if args.candidate:
            inputs.append((args.candidate / "receipt.json").resolve())
        before = fingerprints(inputs)
        receipt["java"] = identity
        receipt["gateVerified"] = verified
        receipt["artifactSha256"] = {name: before[str(path)] for name, path in selected.items()}
        receipt["inputSha256"] = before
        classes = run / "classes"
        classes.mkdir()
        cp = os.pathsep.join(map(str, dependencies))
        compile_args = argfile(run / "compile.args", ["--release", "21", "-proc:none", "-encoding", "UTF-8",
                                                       "-cp", cp, "-d", classes, *source])
        with (run / "compile.log").open("wb") as out:
            subprocess.run([str(javac), compile_args], stdout=out, stderr=subprocess.STDOUT,
                           cwd=run, timeout=90, check=True)
        javadoc = javac.with_name("javadoc.exe" if os.name == "nt" else "javadoc")
        if not javadoc.is_file():
            raise ValueError("JDK javadoc executable is required")
        docs_args = argfile(run / "javadoc.args", ["-quiet", "-private", "-Xdoclint:all", "-Werror",
                                                  "-encoding", "UTF-8", "-cp", cp, "-d",
                                                  run / "javadoc", *source])
        with (run / "javadoc.log").open("wb") as out:
            subprocess.run([str(javadoc), docs_args], stdout=out, stderr=subprocess.STDOUT,
                           cwd=run, timeout=90, check=True)
        cp = os.pathsep.join((str(classes), cp))
        verification_args = argfile(run / "schedule.args", ["-cp", cp,
            "com.tenio.core.benchmark.live.client.LiveScheduleVerification"])
        with (run / "schedule.log").open("wb") as out:
            subprocess.run([str(java), verification_args], stdout=out, stderr=subprocess.STDOUT,
                           cwd=run, timeout=15, check=True)
        if not any(row.startswith("LIVE_SCHEDULE_VERIFIED ") for row in lines(run / "schedule.log")):
            raise ValueError("Missing live schedule verification")
        receipt["scheduleVerified"] = True
        kinds = ("stream", "message") if args.transport == "both" else (args.transport,)
        failed = False
        for repetition in range(1, args.runs + 1):
            parent = run if args.runs == 1 else run / f"round-{repetition:02d}"
            parent.mkdir(exist_ok=True)
            for kind in kinds:
                cell = run_cell(java, cp, kind, args, parent / kind)
                cell["repetition"] = repetition
                receipt["cells"].append(cell)
                if cell["status"] != "passed":
                    print(f"{kind:8} {cell['status'].upper()} round={repetition} {cell.get('error', '')}", flush=True)
                    failed = True
                    break
                row = cell["driver"]["measurement"]
                peak = max(sample["heapUsed"] for sample in cell["serverSamples"]) / 1024**2
                print(f"{kind:8} PASSED round={repetition} clients={args.clients} "
                      f"offered={row['offered']} acked={row['acknowledged']} "
                      f"unsent={row['unsent']} ack/s={row['ackPerSecond']:.1f} "
                      f"p99(due)={row['dueToAck']['p99Ms']}ms peakHeap={peak:.1f}MiB", flush=True)
            if failed:
                break
        receipt["inputsUnchanged"] = before == fingerprints(inputs)
        expected = len(kinds) * args.runs
        if receipt["inputsUnchanged"] and len(receipt["cells"]) == expected and all(
                cell["status"] == "passed" for cell in receipt["cells"]):
            receipt["status"] = "passed"
    except ResourceSafetyError as error:
        receipt["status"] = "aborted"
        receipt["error"] = str(error)
        print(f"Live benchmark ABORTED: {error}", file=sys.stderr)
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
        receipt["error"] = str(error)
        print(f"Live benchmark failed: {error}", file=sys.stderr)
    finally:
        receipt["finishedAt"] = datetime.now(timezone.utc).isoformat()
        (run / "receipt.json").write_text(json.dumps(receipt, indent=2), encoding="utf-8")
    return 0 if receipt["status"] == "passed" else 1


if __name__ == "__main__":
    sys.exit(main())


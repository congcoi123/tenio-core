"""Run private loopback Cluster peers against the packaged Core candidate."""
import argparse
import contextlib
import json
import os
from pathlib import Path
from statistics import median
import queue
import socket
import subprocess
import sys
import tempfile
import threading
import time
import xml.etree.ElementTree as ET

from artifact_origins import verify_classpath


ROOT = Path(__file__).resolve().parents[1]
MAIN = "com.tenio.core.cluster.ClusterPeerProcess"
PASSWORD = "disposable-loopback"
MODULES = ("tenio-foundation", "tenio-api", "tenio-services", "tenio-transport-spi", "tenio-transport-nio",
           "tenio-transport-websocket", "tenio-http", "tenio-runtime")


def classpaths():
    runtime = ROOT / "tenio-runtime"
    original = (runtime / "target/standalone-test-classpath.txt").read_text(
        encoding="utf-8").strip().split(os.pathsep)
    version = ET.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
    found = set()
    reactor = []
    external = []
    for entry in original:
        path = Path(entry).resolve()
        if path == runtime / "target/test-classes":
            continue
        if path.parent.name == "target" and path.parent.parent.name in MODULES:
            module = path.parent.parent.name
            if module in found:
                raise ValueError(f"Duplicate reactor module: {module}")
            found.add(module)
            reactor.append(path.parent / f"{module}-{version}.jar")
        else:
            if path.name.startswith("tenio-common-"):
                raise ValueError("Retired Common artifact in Cluster classpath")
            if not path.is_file() or path.suffix.lower() != ".jar":
                raise ValueError(f"Invalid Cluster dependency: {path}")
            external.append(path)
    if found != set(MODULES):
        raise ValueError(f"Unexpected Maven runtime classpath: {found}")
    cluster = ROOT / f"tenio-cluster/target/tenio-cluster-{version}.jar"
    reactor.append(cluster)
    if len(set(external)) != len(external):
        raise ValueError("Duplicate Cluster dependency path")
    verify_classpath(reactor, external)
    yield from reactor[:-1]
    yield from external
    yield cluster


def port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


def keytool(executable, work, *args):
    subprocess.run([executable, *args], cwd=work, check=True, timeout=30, capture_output=True)


def credentials(executable, work):
    for name in ("alpha", "beta", "intruder"):
        keytool(executable, work, "-genkeypair", "-alias", name, "-keyalg", "EC",
                "-groupname", "secp256r1", "-dname", f"CN={name}", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", f"{name}.p12", "-storepass", PASSWORD)
        keytool(executable, work, "-exportcert", "-alias", name, "-keystore", f"{name}.p12",
                "-storepass", PASSWORD, "-file", f"{name}.cer")
    for local, peer in (("alpha", "beta"), ("beta", "alpha"), ("intruder", "alpha")):
        keytool(executable, work, "-importcert", "-noprompt", "-alias", peer,
                "-file", f"{peer}.cer", "-keystore", f"{local}.p12", "-storepass", PASSWORD)


def config(work, name, local, local_port, peer, peer_port, enabled="true", profiles="default",
           provider="jdk-tls", address="127.0.0.1", game_port=None):
    tree = ET.parse(ROOT / "tenio-runtime/src/main/resources/configuration.tenio.xml")
    root = tree.getroot()
    root.find("./Properties/Property[@name='profile']").text = profiles
    root.find("./Properties/Property[@name='server-address']").text = "127.0.0.1"
    if game_port is None:
        root.find("Network/Transports").remove(root.find("Network/Transports/Transport"))
    else:
        root.find("Network/Transports/Transport").set("port", str(game_port))
    if enabled is not None:
        cluster = ET.SubElement(root, "Cluster", enabled=enabled, provider=provider, id=local,
                                address=address, port=str(local_port), store=f"{local}.p12",
                                capacity="1", **{"password-env": "TENIO_CLUSTER_TEST_PASSWORD",
                                                "max-bytes": "32", "timeout-ms": "3000"})
        ET.SubElement(cluster, "Peer", id=peer, address="127.0.0.1", port=str(peer_port),
                      routes="echo,wait")
    path = work / f"{name}.xml"
    tree.write(path, encoding="utf-8", xml_declaration=True)
    return path


def available(value):
    with socket.socket() as listener:
        listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        listener.bind(("127.0.0.1", value))


class Peer:
    """Captures process output and terminates the child if a check fails."""

    def __init__(self, java, classpath, work, path, mode):
        argfile = work / f"{path.stem}.args"
        argfile.write_text("-cp\n" + '"' + os.pathsep.join(map(str, classpath)).replace(
            "\\", "/") + '"\n' + MAIN + '\n' + path.name + "\n" + mode + "\n",
            encoding="utf-8")
        self.lines = queue.Queue()
        self.process = subprocess.Popen([java, "@" + str(argfile)], cwd=work, text=True,
                                        encoding="utf-8", errors="replace", stdin=subprocess.PIPE,
                                        stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                        env={**os.environ, "TENIO_CLUSTER_TEST_PASSWORD": PASSWORD})
        self.log = path.with_suffix(".log")
        self.reader = threading.Thread(target=self.read, daemon=True)
        self.reader.start()

    def read(self):
        with self.log.open("w", encoding="utf-8") as log:
            for line in self.process.stdout:
                log.write(line)
                log.flush()
                self.lines.put(line.strip())
        self.lines.put(None)

    def send(self, value):
        self.process.stdin.write(value + "\n")
        self.process.stdin.flush()

    def wait(self, fragment):
        end = time.monotonic() + 18
        while time.monotonic() < end:
            try:
                line = self.lines.get(timeout=max(0.001, end - time.monotonic()))
            except queue.Empty:
                break
            if line is None:
                break
            if fragment in line:
                return line
        raise AssertionError(f"Missing {fragment!r} in {self.log}")

    def close(self):
        if self.process.poll() is None:
            try:
                if not self.process.stdin.closed:
                    self.send("stop")
                self.process.wait(timeout=8)
            except (OSError, subprocess.TimeoutExpired):
                self.process.kill()
                self.process.wait(timeout=8)
        self.reader.join(timeout=3)
        with contextlib.suppress(OSError):
            self.process.stdin.close()
        self.process.stdout.close()


def run(java, keytool_path, output, verbose=True, exchanges=24):
    cp = list(classpaths())
    for path in cp:
        if not path.exists():
            raise ValueError(f"Missing packaged classpath entry {path}")
    if any("tenio-cluster" in path.name for path in cp[:-1]):
        raise AssertionError("Standalone classpath already resolves the provider")
    output.mkdir(parents=True, exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix="cluster-", dir=output))
    fixture = work / "fixture"
    fixture.mkdir()
    javac = Path(java).with_name("javac" + Path(java).suffix)
    source = ROOT / ("tenio-runtime/src/test/java/com/tenio/core/cluster/ClusterPeerProcess.java")
    subprocess.run([str(javac), "-proc:none", "-cp", os.pathsep.join(map(str, cp[:-1])),
                    "-d", str(fixture), str(source)], check=True, timeout=30)
    cp.insert(0, fixture)
    credentials(keytool_path, work)
    ports = set()
    while len(ports) < 4:
        ports.add(port())
    alpha_port, beta_port, bad_port, game_port = ports
    checks = []

    with contextlib.ExitStack() as stack:
        def spawn(name, local="alpha", local_port=alpha_port, peer="beta",
                  peer_port=beta_port, mode="normal", included=True, **settings):
            path = config(work, name, local, local_port, peer, peer_port, **settings)
            child = Peer(java, cp if included else cp[:-1], work, path, mode)
            stack.callback(child.close)
            return child

        def check(name):
            checks.append(name)
            if verbose:
                print(f"PASS {name}", flush=True, file=sys.stderr)

        for name, enabled in (("absent", None), ("disabled", "false")):
            child = spawn(name, enabled=enabled, included=False)
            child.wait("CLUSTER_READY")
            child.send("status")
            child.wait("CLUSTER_ENABLED false")
            available(alpha_port)
            child.close()
            check(name)

        for name, expected, options in (
            ("missing-handler", "exactly one active", {"mode": "missing"}),
            ("duplicate-handler", "exactly one active", {"mode": "duplicate", "profiles": "default,second"}),
            ("missing-provider", "one matching Cluster provider", {"included": False}),
            ("unknown-provider", "one matching Cluster provider", {"provider": "missing"}),
            ("invalid-address", "Invalid Cluster settings", {"address": "0.0.0.0"}),
            ("invalid-enabled", "Cluster enabled must be", {"enabled": "yes"}),
        ):
            child = spawn(name, game_port=game_port, **options)
            child.wait(expected)
            if child.process.wait(timeout=12) == 0:
                raise AssertionError(f"{name} unexpectedly returned success")
            available(alpha_port)
            available(game_port)
            check(name)

        with socket.socket() as blocker:
            blocker.bind(("127.0.0.1", game_port))
            blocker.listen()
            rollback = spawn("rollback", game_port=game_port)
            rollback.wait("CLUSTER_FAILURE")
            if rollback.process.wait(timeout=12) == 0:
                raise AssertionError("Occupied game endpoint unexpectedly started")
            available(alpha_port)
            check("startup-rollback")

        alpha = spawn("alpha", mode="inactive")
        alpha.wait("CLUSTER_READY")
        beta = spawn("beta", "beta", beta_port, "alpha", alpha_port)
        beta.wait("CLUSTER_READY")

        alpha.send("request beta echo ping 3000")
        alpha.wait("CLUSTER_RESULT ping alpha/ping")
        beta.send("request alpha echo pong 3000")
        beta.wait("CLUSTER_RESULT pong beta/pong")
        check("two-jvm-authenticated-round-trip")

        alpha.send("request beta forbidden denied 3000")
        if "alpha/denied" in alpha.wait("CLUSTER_RESULT denied "):
            raise AssertionError("Unauthorized route was dispatched")
        check("route-authorization")

        bad = spawn("intruder", "intruder", bad_port, "alpha", alpha_port)
        bad.wait("CLUSTER_READY")
        bad.send("request alpha echo wrong 3000")
        if "intruder/wrong" in bad.wait("CLUSTER_RESULT wrong "):
            raise AssertionError("Unpinned client certificate accepted")
        bad.close()
        check("certificate-rejection")

        alpha.send("request beta wait blocked 1600")
        beta.wait("CLUSTER_INBOUND_WAIT")
        alpha.send("request beta echo overflow 3000")
        alpha.wait("CLUSTER_RESULT overflow RejectedExecutionException")
        alpha.wait("CLUSTER_RESULT blocked TimeoutException")
        check("saturation-and-deadline")
        time.sleep(2)

        alpha.send("snapshots beta")
        alpha.wait("CLUSTER_SNAPSHOTS alpha/snapshot")
        check("bounded-snapshot-demand")

        beta.send("stop")
        beta.wait("CLUSTER_SHUTDOWN")
        if beta.process.wait(timeout=12) != 0:
            raise AssertionError("Beta shutdown failed")
        beta = spawn("beta-rebind", "beta", beta_port, "alpha", alpha_port)
        beta.wait("CLUSTER_READY")
        alpha.send("request beta echo rebound 3000")
        alpha.wait("CLUSTER_RESULT rebound alpha/rebound")
        check("peer-restart-and-rebind")

        elapsed = []
        for index in range(exchanges):
            value = f"sample{index}"
            started = time.perf_counter_ns()
            alpha.send(f"request beta echo {value} 3000")
            expected = f"CLUSTER_RESULT {value} alpha/{value}"
            actual = alpha.wait(f"CLUSTER_RESULT {value} ")
            if actual != expected:
                raise AssertionError(f"Expected {expected!r}, received {actual!r}; see {alpha.log}")
            elapsed.append((time.perf_counter_ns() - started) / 1e6)
        workload = {"exchanges": len(elapsed), "medianMs": round(median(elapsed), 3),
                    "maxMs": round(max(elapsed), 3)}
        check("bounded-loopback-workload")

    return {"status": "packaged-cluster-verified", "checks": checks, "directory": str(work),
            "workload": workload}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", required=True, help="path to the Windows Java 21 executable")
    parser.add_argument("--output", type=Path, default=ROOT / "benchmarks/target/cluster")
    parser.add_argument("--json-only", action="store_true", help="emit only the structured receipt")
    parser.add_argument("--exchanges", type=int, default=24, help="sequential capacity-one exchanges (24-1024)")
    args = parser.parse_args()
    if not 24 <= args.exchanges <= 1024:
        parser.error("--exchanges must be between 24 and 1024")
    java = Path(args.java).resolve()
    keytool_path = java.with_name("keytool" + java.suffix)
    print(json.dumps(run(str(java), str(keytool_path), args.output.resolve(),
                         not args.json_only, args.exchanges)))


if __name__ == "__main__":
    main()

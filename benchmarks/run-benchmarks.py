#!/usr/bin/env python3
"""Run reproducible TenIO benchmarks with human-readable and machine-readable evidence."""
import argparse
from datetime import datetime, timezone
import importlib.util
import json
import math
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

from source_identity import source_identity

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
SPEC = importlib.util.spec_from_file_location("rollout", HERE / "run-staged-rollout.py")
ROLLOUT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(ROLLOUT)
SOURCE = HERE / "src/test/java/com/tenio/core"
CATALOGUES = ("Transport", "Reconnection", "Rollout", "Fault injection", "Scheduler", "Runtime/headless")
CURRENT_RUNTIME_TESTS = ("ConfiguredTransportLauncherTest", "ApplicationLauncherProfilesTest", "ModuleBoundaryTest")
HISTORICAL_ZERO_TESTS = ("SocketReaderWriterRetryLoopbackIntegrationTest", "SocketWriterHandlerLoopbackIntegrationTest",
                         "ZeroWriterWorkerLoopbackIntegrationTest")
RUNTIME_TESTS = CURRENT_RUNTIME_TESTS + HISTORICAL_ZERO_TESTS


def java_tool():
    home = os.environ.get("JAVA_HOME")
    executable = "java.exe" if os.name == "nt" else "java"
    return str(Path(home) / "bin" / executable) if home else executable


def argfile(path, args):
    def quoted(value):
        value = str(value)
        if any(ord(c) < 32 or c == '"' for c in value):
            raise ValueError("Invalid Java argument-file path")
        return '"' + value.replace("\\", "/") + '"'
    path.write_text("\n".join(map(quoted, args)) + "\n", encoding="utf-8")
    return "@" + str(path)


def execute(command, log, timeout, cwd=ROOT):
    with log.open("w", encoding="utf-8") as file:
        result = subprocess.run(command, cwd=cwd, stdout=file, stderr=subprocess.STDOUT,
                                timeout=timeout, check=False)
    text = log.read_text(encoding="utf-8", errors="replace")
    if result.returncode:
        raise ValueError(f"Exit code {result.returncode}; see {log.name}\n{text[-1500:]}")
    return text


def median(values):
    data = sorted(values)
    index = len(data) // 2
    return data[index] if len(data) % 2 else (data[index - 1] + data[index]) / 2


def headless(java, out, runs, scheduler_runs, record):
    inputs = sorted(path for part in ROLLOUT.PARTS for path in ROLLOUT.main_sources("transport/" + part))
    inputs += [path for path in ROLLOUT.main_sources("entity/internal") if path.stem in {
            "PlayerIncarnation", "DefaultPlayerIncarnation", "PlayerIncarnationRegistry"}]
    inputs += [ROOT / "benchmarks/src/test/java/com/tenio/core/transport/staging" / name
                for name in ("HistoricalCapacity.java", "HistoricalSelection.java",
                             "LocalStagingPilot.java", "StagedPlayerEndpoint.java", "StagedPlayerDirectory.java")]
    inputs += [ROLLOUT.protocol_source(name) for name in ROLLOUT.PROTOCOL]
    inputs += [ROLLOUT.SCENARIOS, ROLLOUT.DRAIN_SCENARIOS, ROLLOUT.PILOT_SCENARIOS,
               ROLLOUT.PROCESS_SCENARIOS, ROLLOUT.RECOVERY_SCENARIOS, ROLLOUT.RETIREMENT_SCENARIOS,
               SOURCE / "transport/staging/StagingProviderBoundaryScenarios.java",
               SOURCE / "transport/channel/RetrySchedulerShutdownSmoke.java"]
    with tempfile.TemporaryDirectory(prefix="tenio-benchmarks-") as directory:
        root = Path(directory)
        compile_args = argfile(root / "compile.args",
                               ["-source", "21", "-target", "21", "-Xlint:all", "-d", root, *inputs])
        execute([java, "-m", "jdk.compiler/com.sun.tools.javac.Main", compile_args],
                out / "compile.log", 120)
        reports = []
        for i in range(1, runs + 1):
            print(f"  Local transport workload {i}/{runs} ...", flush=True)
            text = execute([java, "-cp", directory,
                            "com.tenio.core.transport.staging.StagedRolloutScenarios"],
                           out / f"rollout-{i:03}.log", 90)
            reports.append(ROLLOUT.parse_evidence(text))
        record("Local transport scenarios", f"{43 * runs} checks; {runs} runs", {
            "runs": reports, "scenarioExecutions": 43 * runs,
            "pilotRoundTripP50MedianMs": median([r["p50Nanos"] for r in reports]) / 1e6,
            "pilotRoundTripP95MedianMs": median([r["p95Nanos"] for r in reports]) / 1e6,
            "pilotRoundTripMaxMs": max(r["maxNanos"] for r in reports) / 1e6,
            "scope": "loopback-only; transport workload, not game capacity"})
        for i in range(1, scheduler_runs + 1):
            text = execute([java, "-cp", directory,
                            "com.tenio.core.transport.channel.RetrySchedulerShutdownSmoke"],
                           out / f"scheduler-{i:03}.log", 30)
            if text.splitlines().count("RetrySchedulerShutdownSmoke: PASS") != 1:
                raise ValueError("Missing or repeated scheduler completion marker")
        record("Retry scheduler concurrency", f"4 cases x {scheduler_runs} repetitions",
               {"checks": 4 * scheduler_runs})
        print("  Provider boundary repetitions ...", flush=True)
        text = execute([java, "-cp", directory,
                        "com.tenio.core.transport.staging.StagingProviderBoundaryScenarios"],
                       out / "provider-boundaries.log", 180)
        if text.splitlines().count("Six injected-provider contracts passed in 100 repetitions.") != 1:
            raise ValueError("Missing provider contract completion marker")
        record("Injected provider boundaries", "6 cases x 100 repetitions",
               {"checks": 600, "scope": "synthetic provider contract, not network throughput"})


def microbenchmark_metrics(output):
    """Require all three measured paths and the disabled-worker assertion."""
    metrics = {}
    pattern = re.compile(r"^(packet-creation|fifo|inline) ns/op=([0-9.]+) bytes/op=([0-9.]+)$", re.MULTILINE)
    for name, nanos, allocated in pattern.findall(output):
        values = (float(nanos), float(allocated))
        if name in metrics or not all(math.isfinite(value) and value >= 0 for value in values):
            raise ValueError("Invalid or duplicate microbenchmark measurement")
        metrics[name] = {"nanosPerOperation": values[0], "allocatedBytesPerOperation": values[1]}
    if set(metrics) != {"packet-creation", "fifo", "inline"} or len(
            re.findall(r"^disabledFeatureWorkers=0 sink=-?[0-9]+$", output, re.MULTILINE)) != 1:
        raise ValueError("Incomplete microbenchmark output")
    return metrics


def runtime(java, maven, out, record):
    print("  Maven headless runtime tests ...", flush=True)
    execute([maven, "--batch-mode", "--no-transfer-progress", "clean", "test",
             "-Dtest=" + ",".join(RUNTIME_TESTS)], out / "runtime-maven.log", 1200)
    reports = ROOT / "tenio-runtime/target/surefire-reports"
    counts = {}
    for path in reports.glob("TEST-*.xml"):
        suite = ET.parse(path).getroot()
        name = suite.get("name", "").rsplit(".", 1)[-1]
        if name not in RUNTIME_TESTS:
            continue
        if name in counts:
            raise ValueError(f"Duplicate Surefire suite {name}")
        values = {key: int(suite.get(key, "0")) for key in ("tests", "failures", "errors", "skipped")}
        if not values["tests"] or any(values[key] for key in ("failures", "errors", "skipped")):
            raise ValueError(f"Headless runtime suite did not pass completely: {name}")
        counts[name] = values
    if set(counts) != set(RUNTIME_TESTS):
        raise ValueError("Missing executed headless runtime suite")
    record("Full-runtime headless tests", f"{sum(row['tests'] for row in counts.values())} tests",
           {"suites": counts, "scope": "local process tests"})
    cp = (ROOT / "tenio-runtime/target/standalone-test-classpath.txt").read_text(encoding="utf-8")
    args = argfile(out / "microbenchmark.args",
                   ["-Xms256m", "-Xmx256m", "-cp", cp, "com.tenio.core.benchmark.DisabledFeatureBenchmark"])
    text = execute([java, args], out / "disabled-feature.log", 180)
    metrics = microbenchmark_metrics(text)
    record("Disabled-feature microbenchmark", "packet creation / FIFO / inline",
           {"scope": "single synthetic JVM fork", "metrics": metrics, "output": text.strip()})
    panel = out / "performance-panel.png"
    args = argfile(out / "panel.args",
                   ["-Djava.awt.headless=true", "-cp", cp, "com.tenio.core.admin.PanelSmoke", panel])
    text = execute([java, args], out / "panel.log", 60)
    if not panel.is_file() or panel.stat().st_size == 0 or "Offscreen history panel loaded and painted" not in text:
        raise ValueError("Missing headless dashboard image or completion message")
    record("Headless performance dashboard", "archive loaded; panel painted", {"image": panel.name})


def positive(value):
    count = int(value)
    if not 1 <= count <= 100:
        raise argparse.ArgumentTypeError("choose a value from 1 to 100")
    return count


def catalogue_report(checks, runs, scheduler_runs, runtime_requested):
    """Project completed workload evidence into disjoint scenario catalogues."""
    by_name = {row["name"]: row["evidence"] for row in checks}
    local = by_name.get("Local transport scenarios")
    provider = by_name.get("Injected provider boundaries")
    scheduler = by_name.get("Retry scheduler concurrency")
    runtime = by_name.get("Full-runtime headless tests")
    micro = by_name.get("Disabled-feature microbenchmark")
    panel = by_name.get("Headless performance dashboard")
    categories = []
    for label, key in zip(CATALOGUES[:4], ("transport", "reconnection", "rollout", "fault-injection")):
        planned = sum(value == key for value in ROLLOUT.CASE_CATALOG.values()) * runs
        completed = sum(run["caseCounts"][key] for run in local["runs"]) if local else 0
        detail = {}
        if key == "fault-injection":
            planned += 600
            completed += provider["checks"] if provider else 0
            detail["injectedProviderChecks"] = provider["checks"] if provider else 0
        if local:
            if key == "transport":
                detail.update({name: local[name] for name in ("pilotRoundTripP50MedianMs",
                              "pilotRoundTripP95MedianMs", "pilotRoundTripMaxMs")})
                detail["totalMixedTcpEchoes"] = sum(run["mixedWorkload"]["tcpEchoes"] for run in local["runs"])
                detail["totalMixedUdpEchoes"] = sum(run["mixedWorkload"]["udpEchoes"] for run in local["runs"])
                detail["capacityPerRun"] = [local["runs"][-1][name]
                                            for name in ("capacityWorkload", "configuredCapacityWorkload")]
            elif key == "reconnection":
                detail["recoveryWorkload"] = "passed-loopback-only"
            elif key == "rollout":
                detail["switchbackRehearsal"] = "passed-loopback-jvms"
        categories.append({"name": label, "status": "passed" if completed == planned else "not-verified",
                           "planned": planned, "completed": completed, "evidence": detail})
    planned = 4 * scheduler_runs
    completed = scheduler["checks"] if scheduler else 0
    categories.append({"name": "Scheduler", "status": "passed" if completed == planned else "not-verified",
                       "planned": planned, "completed": completed, "evidence": {}})
    suites = runtime["suites"] if runtime else {}
    historical = {name: counts for name, counts in suites.items() if name in HISTORICAL_ZERO_TESTS}
    detail = {"junitSuites": suites,
              "junitTests": sum(row["tests"] for row in suites.values()),
              "historicalZeroSuites": historical,
              "historicalZeroTests": sum(row["tests"] for row in historical.values()),
              "currentRuntimeTests": sum(row["tests"] for name, row in suites.items() if name not in historical),
              "microbenchmark": micro, "dashboard": panel}
    status = ("skipped" if not runtime_requested else
              "passed" if runtime and micro and panel else "not-verified")
    categories.append({"name": "Runtime/headless", "status": status, "evidence": detail})
    return categories


def print_catalogues(categories):
    print("\n" + "-" * 76)
    print(f"{'BENCHMARK CATALOGUE':<23} {'RESULT':<15} EVIDENCE")
    print("-" * 76)
    for row in categories:
        name, status, detail = row["name"], row["status"].upper(), row["evidence"]
        summary = (f"{row['completed']}/{row['planned']} cases" if "planned" in row else
                   "Enable --runtime" if status == "SKIPPED" else
                   f"{detail['junitTests']} executed JUnit tests; "
                   f"microbenchmark={'PASS' if detail['microbenchmark'] else 'NOT VERIFIED'}; "
                   f"dashboard={'PASS' if detail['dashboard'] else 'NOT VERIFIED'}")
        print(f"{name:<23} {status:<15} {summary}")
        if name == "Transport" and detail:
            print(f"  Pilot RTT: median run p50 {detail['pilotRoundTripP50MedianMs']:.3f} ms; "
                  f"p95 {detail['pilotRoundTripP95MedianMs']:.3f} ms; "
                  f"max {detail['pilotRoundTripMaxMs']:.3f} ms")
            print(f"  Mixed transport: {detail['totalMixedTcpEchoes']} TCP / "
                  f"{detail['totalMixedUdpEchoes']} UDP verified echoes across complete runs")
            for cap in detail["capacityPerRun"]:
                print(f"  Capacity: {cap['peers']} peers, {cap['echoes']} echoes, {cap['bytes']} bytes; "
                      f"{cap['rejectedCapacity']} intended rejection, {cap['retired']} retirements (last run)")
        elif name == "Reconnection" and detail:
            print("  Connection replacement, stale close/write handling and capacity reuse: PASS (loopback)")
        elif name == "Rollout" and detail:
            print("  Safe startup, shutdown and local JVM switchback: PASS")
        elif name == "Fault injection":
            print(f"  Injected provider contracts: {detail['injectedProviderChecks']}/600")
        elif name == "Runtime/headless" and detail["junitSuites"]:
            print(f"  Current runtime: {detail['currentRuntimeTests']} tests; "
                  f"historical Zero baseline: {detail['historicalZeroTests']} tests (correctness only)")
            for suite, counts in sorted(detail["junitSuites"].items()):
                label = "historical Zero" if suite in detail["historicalZeroSuites"] else "current runtime"
                print(f"  [{label}] {suite}: {counts['tests']} tests, 0 failures/errors/skips")
            if detail["microbenchmark"]:
                for line in detail["microbenchmark"]["output"].splitlines():
                    print(f"  {line}")
            if detail["dashboard"]:
                print(f"  Dashboard: {detail['dashboard']['image']}")
    planned = sum(row.get("planned", 0) for row in categories)
    completed = sum(row.get("completed", 0) for row in categories)
    print(f"Unique quick-scenario executions: {completed}/{planned} "
          "(runtime tests and microbenchmarks reported separately)")



def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runs", type=positive, default=3, help="local rollout repetitions (1-100)")
    parser.add_argument("--scheduler-runs", type=positive, default=20, help="scheduler repetitions (1-100)")
    parser.add_argument("--runtime", action="store_true", help="also run Maven process tests, microbenchmark and UI smoke")
    parser.add_argument("--maven", default="mvn.cmd" if os.name == "nt" else "mvn")
    args = parser.parse_args()
    base = HERE / "target/results"
    base.mkdir(parents=True, exist_ok=True)
    out = Path(tempfile.mkdtemp(prefix=datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S-"), dir=base))
    evidence = {"kind": "tenio-framework-benchmarks", "scope": "single-machine",
                "status": "failed", "startedAt": datetime.now(timezone.utc).isoformat(),
                "requestedRuntime": args.runtime, "productionCapacityVerified": False, "checks": []}
    started = time.monotonic()
    failure = None

    def record(name, summary, detail):
        evidence["checks"].append({"name": name, "status": "passed", "summary": summary, "evidence": detail})

    print("\n" + "=" * 76)
    print("  TENIO  |  HEADLESS BENCHMARKS")
    print("  Local workload and lifecycle verification")
    print("=" * 76)
    try:
        evidence["sourceBefore"] = source_identity(ROOT)
        java = java_tool()
        version = execute([java, "-version"], out / "java-version.log", 15)
        if not re.search(r'version "21(?:[.+"-])', version):
            raise ValueError("Java 21 is required; set JAVA_HOME or PATH")
        headless(java, out, args.runs, args.scheduler_runs, record)
        if args.runtime:
            runtime(java, args.maven, out, record)
        evidence["sourceAfter"] = source_identity(ROOT)
        if evidence["sourceBefore"] != evidence["sourceAfter"]:
            raise ValueError("Framework or benchmark inputs changed during the run")
        evidence["status"] = "passed"
    except (OSError, ValueError, subprocess.SubprocessError, ET.ParseError) as error:
        failure = str(error)
        evidence["error"] = failure
    finally:
        evidence["catalogues"] = catalogue_report(evidence["checks"], args.runs, args.scheduler_runs, args.runtime)
        evidence["quickScenarioExecutions"] = {
            "planned": sum(row.get("planned", 0) for row in evidence["catalogues"]),
            "completed": sum(row.get("completed", 0) for row in evidence["catalogues"])}
        evidence["finishedAt"] = datetime.now(timezone.utc).isoformat()
        evidence["elapsedSeconds"] = round(time.monotonic() - started, 2)
        (out / "receipt.json").write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")

    print_catalogues(evidence["catalogues"])
    if failure:
        print(f"\nFAILED: {failure}")
    print("-" * 76)
    print(f"{evidence['status'].upper()} in {evidence['elapsedSeconds']:.2f} seconds")
    print(f"Logs and JSON receipt: {out}")
    print("Scope: single-machine verification; no production capacity claim.")
    return 0 if evidence["status"] == "passed" else 1


if __name__ == "__main__":
    sys.exit(main())

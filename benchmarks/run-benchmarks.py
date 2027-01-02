#!/usr/bin/env python3
"""Run reproducible TenIO benchmarks with human-readable and machine-readable evidence."""
import argparse
from datetime import datetime, timezone
import json
import math
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time

from source_identity import source_identity

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
# Every suite has exactly one primary catalogue. The process tests are separate.
QUICK_SUITES = {
    "Transport": ("NioTcpListenerLifecycleTest", "NioTcpStreamTransportProviderTest",
                  "NioDatagramIngressTest", "MessageIngressTest",
                  "OrderedReliablePacketWriterTest", "ReliablePacketStreamTest", "OutboundQueueAdmissionTest", "BinaryPacketFramerRegressionTest",
                  "MessageEndpointTest", "OutboundQueueDispatcherTest", "NetworkImplementationTest"),
    "Reconnection": ("RecoveryProcessorTest", "RecoveryRetentionTest", "PlayerIncarnationConcurrencyTest",
                     "ConnectionBindingAssociationTest", "ConnectionManagerTest"),
    "Rollout": ("ServerImplementationTest", "StreamPacketEndpointTest", "NamedTransportConfigurationTest",
                "StreamEndpointConnectionTest"),
    "Fault injection": ("ConnectionLifecycleTest", "CommandContextRejectionTest",
                        "FinalWriteFailureTest", "ConnectionAdmissionTest", "CommandExecutionTest",
                        "OutboundRejectionWarningTest"),
    "Scheduler": ("CronScheduleTest", "ScheduledJobsTest", "InjectorScheduledJobsTest"),
}
CATALOGUES = (*QUICK_SUITES, "Foundation", "Runtime/headless")
FOUNDATION_WORKLOADS = {"Zero round trip", "MessagePack round trip", "Detached Zero reads",
                        "Immutable generic copy", "Builder borrow and repay", "Worker task execution",
                        "Create and cancel", "Class discovery"}
RUNTIME_TESTS = ("ConfiguredTransportLauncherTest", "ApplicationLauncherProfilesTest", "ModuleBoundaryTest")
CLASS_RESULT = re.compile(r"^.*?Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+).*? -- in ([\w.$]+)\s*$", re.MULTILINE)


def suite_evidence(output, requested):
    """Use only the current Maven invocation's class rows, never cached XML reports."""
    counts = {}
    for ran, failed, errored, skipped, qualified in CLASS_RESULT.findall(re.sub(r"\x1b\[[0-?]*[ -/]*[@-~]", "", output)):
        name = qualified.rsplit(".", 1)[-1]
        if name not in requested or name in counts:
            raise ValueError(f"Unexpected or duplicate Surefire suite {name}")
        values = dict(zip(("tests", "failures", "errors", "skipped"), map(int, (ran, failed, errored, skipped))))
        if not values["tests"] or any(values[key] for key in ("failures", "errors", "skipped")):
            raise ValueError(f"Suite did not pass completely: {name}")
        counts[name] = values
    if set(counts) != set(requested):
        raise ValueError("Missing executed Surefire suite: " + ", ".join(sorted(set(requested) - set(counts))))
    return counts


def selected_tests(maven, out, requested, log, clean=False):
    command = [maven, "--batch-mode", "--no-transfer-progress", "-Dstyle.color=never"]
    if clean:
        command.append("clean")
    command += ["test", "-Dtest=" + ",".join(requested)]
    return suite_evidence(execute(command, out / log, 1200), requested)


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


def headless(maven, out, runs, record):
    requested = tuple(name for suites in QUICK_SUITES.values() for name in suites)
    if len(set(requested)) != len(requested):
        raise ValueError("Duplicate catalogue suite")
    for index in range(1, runs + 1):
        print(f"  Current transport and service suite {index}/{runs} ...", flush=True)
        counts = selected_tests(maven, out, requested, f"quick-{index:03}.log", clean=index == 1)
        record("Current framework regressions", f"Run {index}/{runs}", {"run": index, "suites": counts})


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
    counts = selected_tests(maven, out, RUNTIME_TESTS, "runtime-maven.log")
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


FOUNDATION_CATEGORIES = {
    "Zero round trip": "Serialization", "MessagePack round trip": "Serialization",
    "Detached Zero reads": "Snapshots", "Immutable generic copy": "Snapshots",
    "Builder borrow and repay": "Concurrency", "Worker task execution": "Concurrency",
    "Create and cancel": "Scheduler", "Class discovery": "Startup discovery",
}


def foundation_metrics(output, suite):
    """Validate all eight named measurements from the current Maven invocation."""
    metrics = [json.loads(row) for row in re.findall(r"^BENCHMARK (\{.*\})\s*$", output, re.MULTILINE)]
    if {row["workload"] for row in metrics} != FOUNDATION_WORKLOADS or len(metrics) != len(FOUNDATION_WORKLOADS):
        raise ValueError("Incomplete Foundation benchmark evidence")
    if suite not in ("quick", "extended"):
        raise ValueError("Unknown Foundation benchmark suite")
    expected = 100_000 if suite == "extended" else 10_000
    for row in metrics:
        count = expected // 100 if row["workload"] in ("Create and cancel", "Class discovery") else expected
        if row["category"] != FOUNDATION_CATEGORIES[row["workload"]] or row["operations"] != count:
            raise ValueError("Unexpected Foundation workload category or operation count")
        if row["operations"] <= 0 or row["elapsedNanos"] <= 0:
            raise ValueError("Invalid Foundation measurement")
        row["operationsPerSecond"] = row["operations"] * 1e9 / row["elapsedNanos"]
    return metrics


def foundation(maven, out, extended, record):
    suite = "extended" if extended else "quick"
    print(f"  Foundation {suite} workloads ...", flush=True)
    command = [maven, "--batch-mode", "--no-transfer-progress", "-Dstyle.color=never",
               "-pl", "tenio-foundation", "-am", "-Pbenchmarks", "-Djacoco.skip=true",
               "-Dtest=CommonBenchmarkTest", f"-Dtenio.benchmark.suite={suite}", "test"]
    output = execute(command, out / "foundation-maven.log", 600)
    metrics = foundation_metrics(output, suite)
    record("Foundation workloads", f"{suite}: {len(metrics)} workloads",
           {"suite": suite, "metrics": metrics, "scope": "single synthetic JVM"})


def positive(value):
    count = int(value)
    if not 1 <= count <= 100:
        raise argparse.ArgumentTypeError("choose a value from 1 to 100")
    return count


def catalogue_report(checks, runs, runtime_requested):
    """Aggregate only completed runs; actual test executions are counted once."""
    local = [row["evidence"]["suites"] for row in checks if row["name"] == "Current framework regressions"]
    categories = []
    for category, suites in QUICK_SUITES.items():
        detail = {name: sum(run[name]["tests"] for run in local) for name in suites}
        categories.append({"name": category, "status": "passed" if len(local) == runs else "not-verified",
                           "plannedRuns": runs, "completedRuns": len(local), "executedTests": sum(detail.values()),
                           "evidence": {"suiteExecutions": detail}})
    by_name = {row["name"]: row["evidence"] for row in checks}
    measured = by_name.get("Foundation workloads")
    categories.append({"name": "Foundation", "status": "passed" if measured else "not-verified",
                       "evidence": measured or {"metrics": []}})
    runtime = by_name.get("Full-runtime headless tests")
    micro = by_name.get("Disabled-feature microbenchmark")
    panel = by_name.get("Headless performance dashboard")
    suites = runtime["suites"] if runtime else {}
    categories.append({"name": "Runtime/headless", "status": "skipped" if not runtime_requested else
                       "passed" if runtime and micro and panel else "not-verified",
                       "evidence": {"junitSuites": suites, "junitTests": sum(row["tests"] for row in suites.values()),
                                    "microbenchmark": micro, "dashboard": panel}})
    return categories


def print_catalogues(categories):
    print("\n" + "-" * 76)
    print(f"{'BENCHMARK CATALOGUE':<23} {'RESULT':<15} EVIDENCE")
    print("-" * 76)
    for row in categories:
        name, status, detail = row["name"], row["status"].upper(), row["evidence"]
        if "plannedRuns" in row:
            print(f"{name:<23} {status:<15} {row['completedRuns']}/{row['plannedRuns']} runs; {row['executedTests']} tests")
            for suite, count in sorted(detail["suiteExecutions"].items()):
                print(f"  {suite}: {count} executed")
        elif name == "Foundation":
            print(f"{name:<23} {status:<15} {len(detail['metrics'])} workloads")
            for metric in detail["metrics"]:
                print(f"  {metric['category']} / {metric['workload']}: "
                      f"{metric['operations']:,} ops, {metric['operationsPerSecond']:,.0f} ops/s")
        else:
            summary = "Enable --runtime" if status == "SKIPPED" else f"{detail['junitTests']} executed JUnit tests"
            print(f"{name:<23} {status:<15} {summary}")
            for suite, counts in sorted(detail["junitSuites"].items()):
                print(f"  {suite}: {counts['tests']} tests, 0 failures/errors/skips")
            if detail["microbenchmark"]:
                for line in detail["microbenchmark"]["output"].splitlines():
                    print(f"  {line}")
            if detail["dashboard"]:
                print(f"  Dashboard: {detail['dashboard']['image']}")
    print(f"Unique quick test executions: {sum(row.get('executedTests', 0) for row in categories)} "
          "(runtime tests and microbenchmarks reported separately)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runs", type=positive, default=3, help="current framework suite repetitions (1-100)")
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
        headless(args.maven, out, args.runs, record)
        foundation(args.maven, out, args.runtime, record)
        if args.runtime:
            runtime(java, args.maven, out, record)
        evidence["sourceAfter"] = source_identity(ROOT)
        if evidence["sourceBefore"] != evidence["sourceAfter"]:
            raise ValueError("Framework or benchmark inputs changed during the run")
        evidence["status"] = "passed"
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        failure = str(error)
        evidence["error"] = failure
    finally:
        evidence["catalogues"] = catalogue_report(evidence["checks"], args.runs, args.runtime)
        evidence["quickTestExecutions"] = sum(row.get("executedTests", 0) for row in evidence["catalogues"])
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

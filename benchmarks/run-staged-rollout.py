#!/usr/bin/env python3
"""Exercise and optionally record local rollout checks using only Java 21."""

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
MAIN_ROOTS = tuple(sorted((*ROOT.glob("tenio-*/src/main/java/com/tenio/core"),
                            *ROOT.glob("tenio-transport/tenio-*/src/main/java/com/tenio/core"))))

def main_sources(relative):
    """Select classes from their actual module source directories."""
    return sorted(path for main in MAIN_ROOTS for path in (main / relative).glob("*.java"))

def protocol_source(name):
    matches = [main / "transport/protocol" / (name + ".java") for main in MAIN_ROOTS
               if (main / "transport/protocol" / (name + ".java")).is_file()]
    if len(matches) != 1:
        raise ValueError(f"Expected one protocol source for {name}")
    return matches[0]

SCENARIOS = ROOT / "benchmarks/src/test/java/com/tenio/core/transport/staging/StagedRolloutScenarios.java"
DRAIN_SCENARIOS = SCENARIOS.with_name("StagedDrainScenarios.java")
PILOT_SCENARIOS = SCENARIOS.with_name("LocalStagingPilotScenarios.java")
PROCESS_SCENARIOS = SCENARIOS.with_name("LocalPilotProcessScenarios.java")
RECOVERY_SCENARIOS = SCENARIOS.with_name("LocalPilotRecoveryScenarios.java")
RETIREMENT_SCENARIOS = SCENARIOS.with_name("StagedRetirementScenarios.java")
PARTS = ("api", "capability", "channel", "configuration", "lifecycle", "nio", "binding", "staging")
PROTOCOL = ("GenerationFencedReliablePacketWriter", "OrderedReliablePacketWriter",
            "ReliableStreamPacketWriter", "ReliablePacketWriter", "ReliablePacketStream",
            "SerialPacketIngress", "StagedPacketRoute")
SCENARIO_COUNT = 43
CASE_CATALOG = {
    "boundedWriterKeepsOrderAndRejectsWithoutPoisoningTail": "transport",
    "failedWriterDrainsItsRepresentedWork": "fault-injection",
    "boundedDirectoryRetainsOwnersAndEvictsLeastRecentlyDetached": "reconnection",
    "replacementAndExplicitForgetMaintainAccounting": "reconnection",
    "slowFactoryDoesNotBlockAnotherConnection": "fault-injection",
    "stoppingWithAnOpeningBindingWaitsForItsCleanup": "rollout",
    "rejectedSetupReleasesConnectionCapacity": "fault-injection",
    "freshEndpointRebindsWithNoPriorOwnership": "rollout",
    "peerCloseRejectsLateWriteWithoutFailingTheRoute": "reconnection",
    "rejectedWriteDuringCloseAwaitsPhysicalOutcome": "reconnection",
    "validatesDurationBeforeBinding": "fault-injection",
    "rawSocketDeadlineIsNotExtended": "fault-injection",
    "armedSocketCanDrainAnAdmittedWrite": "transport",
    "blockedFactoryDoesNotKeepSocketOpen": "fault-injection",
    "stoppedQueuedFactoryIsNotInvoked": "fault-injection",
    "disabledDoesNotOpenOrCallApplication": "rollout",
    "planRejectsOversizedEnvelope": "fault-injection",
    "healthyConcurrentClientsAndRebind": "transport",
    "bindConflictDoesNotBecomeReady": "fault-injection",
    "stopBeforeStartDoesNotBind": "rollout",
    "observedTimeoutDoesNotPermitRestart": "fault-injection",
    "concurrentStartAndStopAlwaysTerminates": "rollout",
    "reversibleRouteRehearsal": "rollout",
    "sequentialWavesRetireAndReuseCapacity": "reconnection",
    "stagedTrafficStatisticsHaveBoundedPercentiles": "transport",
    "stagedCapacityWorkloadMeasuresTraffic": "transport",
    "stagedSettingsBoundAndExerciseLargerCapacity": "transport",
    "awaitExecutorEvenWhenCleanupCompletesOnItsOwnThread": "rollout",
    "failedCleanupFencesReplacementButDrainsExecutor": "fault-injection",
    "synchronousStopFailureDoesNotCancelUnconfirmedLiveApplication": "fault-injection",
    "defaultNioOmitsLocalCompanion": "rollout",
    "invalidTransportSelectionsCannotEnableAListener": "fault-injection",
    "companionSelectionRejectsListenerConflicts": "fault-injection",
    "replacementSelectionOwnsOnlyTheConfiguredPort": "rollout",
    "replacementRejectsNonLocalOrUnsupportedConfiguration": "fault-injection",
    "replacementRejectsInvalidModesAndBounds": "fault-injection",
    "localDatagramDeliveryPreservesPacketAndBufferBoundaries": "transport",
    "localDatagramDeliveryRejectsUnsupportedPeersAndBuffers": "fault-injection",
    "replacementUdpRequiresAnIndependentBoundedLocalConfiguration": "rollout",
    "exclusiveLocalDatagramBindsAndReusesTheExactPort": "transport",
    "exclusiveLocalDatagramRefusesExistingOwner": "fault-injection",
    "independentUdpAndTcpCarryConcurrentTraffic": "transport",
    "replacementHttpRequiresDistinctFixedEndpoint": "rollout",
}
CASE_MARKER = re.compile(r"^benchmark-case category=([a-z-]+) name=([A-Za-z0-9]+)$", re.MULTILINE)
MIXED = "independent-mixed-workload tcpEchoes=200 udpEchoes=201"
RECOVERY = "recovery-workload scope=loopback-only outcome=passed"
WORKLOAD = re.compile(
    r"^pilot-workload peers=(\d+) exchanges=(\d+) p50Nanos=(\d+) "
    r"p95Nanos=(\d+) maxNanos=(\d+)$", re.MULTILINE)
CAPACITY = re.compile(
    r"^staged-capacity-workload peers=(\d+) echoes=(\d+) bytes=(\d+) "
    r"rejectedCapacity=(\d+) retired=(\d+) callbackP99UpperNanos=(\d+) "
    r"callbackMaxNanos=(\d+)$", re.MULTILINE)
CONFIGURED_CAPACITY = re.compile(CAPACITY.pattern.replace("staged-capacity-workload",
                                                            "configured-capacity-workload"),
                                 re.MULTILINE)
SWITCHBACK = "switchback-rehearsal scope=loopback-jvms outcome=passed"
PASS = re.compile(r"^(\d+) staging rollout scenarios passed$", re.MULTILINE)


def parse_evidence(output):
    """Reject missing, duplicate or inconsistent completion and workload summaries."""
    matches = PASS.findall(output)
    if matches != [str(SCENARIO_COUNT)]:
        raise ValueError(f"Expected exactly one {SCENARIO_COUNT}-scenario pass summary")
    workload = WORKLOAD.findall(output)
    if len(workload) != 1:
        raise ValueError("Expected exactly one pilot workload summary")
    peers, exchanges, p50, p95, max_nanos = map(int, workload[0])
    if peers != 4 or exchanges != 96:
        raise ValueError("Pilot workload did not complete all expected peer exchanges")
    if not 0 <= p50 <= p95 <= max_nanos:
        raise ValueError("Pilot timing samples are out of order")
    if output.splitlines().count(SWITCHBACK) != 1:
        raise ValueError("Expected exactly one successful local switchback marker")
    if output.splitlines().count(RECOVERY) != 1:
        raise ValueError("Expected exactly one successful local recovery marker")
    def read_capacity(pattern, expected_peers):
        capacity = pattern.findall(output)
        if len(capacity) != 1:
            raise ValueError("Expected exactly one staged capacity workload summary")
        peers, echoes, byte_count, rejected, retired, callback_p99, callback_max = map(
            int, capacity[0])
        if (peers, echoes, byte_count, rejected, retired) != (
                expected_peers, 513, 8208, 1, expected_peers + 1):
            raise ValueError("Staged capacity workload did not reconcile")
        if not 0 <= callback_p99 <= callback_max:
            raise ValueError("Staged callback timing samples are out of order")
        return {"peers": peers, "echoes": echoes, "bytes": byte_count,
                "rejectedCapacity": rejected, "retired": retired,
                "callbackP99UpperNanos": callback_p99, "callbackMaxNanos": callback_max}

    if output.splitlines().count(MIXED) != 1:
        raise ValueError("Expected exactly one reconciled independent mixed workload marker")
    cases = CASE_MARKER.findall(output)
    if (len(cases) != SCENARIO_COUNT
            or sum(line.startswith("benchmark-case ") for line in output.splitlines()) != SCENARIO_COUNT
            or {name: category for category, name in cases} != CASE_CATALOG):
        raise ValueError("Missing, duplicate or misclassified benchmark cases")
    case_counts = {category: sum(value == category for value in CASE_CATALOG.values())
                   for category in sorted(set(CASE_CATALOG.values()))}
    return {"caseCounts": case_counts, "mixedWorkload": {"tcpEchoes": 200, "udpEchoes": 201},
            "capacityWorkload": read_capacity(CAPACITY, 8),
            "configuredCapacityWorkload": read_capacity(CONFIGURED_CAPACITY, 16),
            "scenarios": SCENARIO_COUNT, "peers": peers, "exchanges": exchanges,
            "p50Nanos": p50, "p95Nanos": p95, "maxNanos": max_nanos,
            "switchbackRehearsal": "passed-loopback-jvms",
            "recoveryWorkload": "passed-loopback-only"}


def run_rollout(java, runs, invoke=subprocess.run):
    reports = []
    phase = "java-version"
    try:
        version = invoke([java, "-version"], capture_output=True, text=True, timeout=15, check=True)
        if not re.search(r'version "21(?:[.+"-])', version.stdout + version.stderr):
            raise ValueError("Run this check on Java 21")
        sources = sorted(path for part in PARTS for path in main_sources("transport/" + part))
        sources += [path for path in main_sources("entity/internal") if path.stem in {
            "PlayerIncarnation", "DefaultPlayerIncarnation", "PlayerIncarnationRegistry"}]
        sources += [ROOT / "benchmarks/src/test/java/com/tenio/core/transport/staging" / name
                for name in ("HistoricalCapacity.java", "HistoricalSelection.java",
                             "LocalStagingPilot.java", "StagedPlayerEndpoint.java", "StagedPlayerDirectory.java")]
        sources += [protocol_source(name) for name in PROTOCOL]
        phase = "compile"
        with tempfile.TemporaryDirectory(prefix="tenio-staged-rollout-") as directory:
            inputs = [*sources, SCENARIOS, DRAIN_SCENARIOS, PILOT_SCENARIOS,
                      PROCESS_SCENARIOS, RECOVERY_SCENARIOS, RETIREMENT_SCENARIOS]
            compile_args = ["-source", "21", "-target", "21", "-Xlint:all",
                            "-d", directory, *map(str, inputs)]
            # Keep list length independent of checkout path on CMD.
            args_file = Path(directory) / "compile.args"
            args_file.write_text("\n".join('"' + arg.replace("\\", "/").replace('"', '\\"')
                                           + '"' for arg in compile_args), encoding="utf-8")
            invoke([java, "-m", "jdk.compiler/com.sun.tools.javac.Main", "@" + str(args_file)],
                   check=True, timeout=90)
            for run in range(1, runs + 1):
                phase = f"run-{run}"
                print(f"Staging rollout pass {run}/{runs}", flush=True)
                result = invoke([java, "-cp", directory,
                                 "com.tenio.core.transport.staging.StagedRolloutScenarios"],
                                capture_output=True, text=True, check=True, timeout=75)
                print(result.stdout.strip(), flush=True)
                reports.append(parse_evidence(result.stdout))
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        if isinstance(error, subprocess.CalledProcessError) and error.stderr:
            print(error.stderr.strip(), flush=True)
        return reports, phase, str(error)
    return reports, None, None


def write_receipt(path, started, runs, reports, failed_at, source_evidence=None):
    receipt = {
        "kind": "local-loopback-staging-rollout",
        "status": "failed" if failed_at else "passed",
        "startedAt": started,
        "finishedAt": datetime.now(timezone.utc).isoformat(),
        "requestedRuns": runs,
        "completedRuns": len(reports),
        "productionReadiness": "not-verified",
        "runs": reports,
    }
    if failed_at:
        receipt["failedAt"] = failed_at
    if source_evidence is not None:
        receipt["sourceInputs"] = source_evidence
    with path.open("x", encoding="utf-8") as file:
        json.dump(receipt, file, indent=2)
        file.write("\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runs", type=int, choices=range(1, 101), default=3, metavar="1..100")
    parser.add_argument("--receipt", type=Path, help="optional new JSON file; never overwritten")
    args = parser.parse_args()
    if args.receipt is not None and args.receipt.exists():
        parser.error("Choose a new receipt path; an existing file will not be overwritten")
    home = os.environ.get("JAVA_HOME")
    executable = "java.exe" if os.name == "nt" else "java"
    java = str(Path(home) / "bin" / executable) if home else executable
    started = datetime.now(timezone.utc).isoformat()
    from source_identity import source_identity as snapshot
    before = None
    if args.receipt is not None:
        try:
            before = snapshot(ROOT)
        except OSError as read_error:
            parser.exit(1, f"Could not read initial source inventory: {read_error}\n")
    reports, failed_at, error = run_rollout(java, args.runs)
    if args.receipt is not None:
        source_evidence = {"before": before}
        try:
            after = snapshot(ROOT)
            source_evidence.update(after=after, status="unchanged" if before == after else "changed")
        except OSError:
            source_evidence["status"] = "unreadable-after-run"
        if not failed_at and source_evidence["status"] != "unchanged":
            failed_at, error = "source-inputs", "source inputs did not verify as unchanged"
        try:
            write_receipt(args.receipt, started, args.runs, reports, failed_at, source_evidence)
        except OSError as write_error:
            parser.exit(1, f"Could not write receipt: {write_error}\n")
    if failed_at:
        parser.exit(1, f"Could not complete staging verification ({failed_at}): {error}\n")


if __name__ == "__main__":
    main()

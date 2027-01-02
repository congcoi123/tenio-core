"""Verify the additional live runner's accounting and exact-artifact guards."""
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import socket
import sys
from zipfile import ZipFile

from test_license_headers import full_header

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "benchmarks"))
SPEC = importlib.util.spec_from_file_location("live_runner", ROOT / "benchmarks/run-live.py")
LIVE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(LIVE)


def phase(offered=20, sent=20, acknowledged=20, unsent=0, lag=1):
    """Minimal consistent report for runner validation."""
    return {"offered": offered, "sent": sent, "acknowledged": acknowledged, "unsent": unsent,
            "outstanding": sent - acknowledged, "nominalSeconds": 1,
            "offeringDurationSeconds": 1.01, "drainDurationSeconds": 0.01,
            "acknowledgedWithinWindow": acknowledged,
            "dueToAck": {"samples": acknowledged}, "sendToAck": {"samples": acknowledged},
            "launchLag": {"samples": offered, "maxMs": lag}}


class LiveRunnerTest(unittest.TestCase):
    def test_server_samples_require_exact_sequence_capacity_and_stable_inputs(self):
        expected = LIVE.expected_capacities(16, 2 * 1024**3, 10004, 1000)
        self.assertEqual(2048, expected["commandLaneCapacity"])
        self.assertEqual(4096, expected["commandCapacity"])
        row = dict(expected, sequence=1, effectiveProcessors=16, effectiveHeapBytes=2 * 1024**3,
                   maxPlayers=10004, maxRooms=1000, listenerCapacity=10260, heapMax=2 * 1024**3, heapUsed=0,
                   outboundBudgetUsedBytes=0)
        LIVE.validate_server_sample(row, 1, 10000)
        with self.assertRaisesRegex(ValueError, "fresh"):
            LIVE.validate_server_sample(row, 2, 10000, row)
        with self.assertRaisesRegex(ValueError, "ceilings"):
            LIVE.validate_server_sample(dict(row, commandCapacity=0), 1, 10000)
        with self.assertRaisesRegex(ValueError, "changed"):
            LIVE.validate_server_sample(dict(row, heapMax=3 * 1024**3), 1, 10000, row)
        with self.assertRaisesRegex(ValueError, "budget"):
            LIVE.validate_server_sample(dict(row, outboundBudgetUsedBytes=expected["outboundBudgetCapacityBytes"] + 1), 1, 10000)

    def test_missing_supported_host_memory_is_not_silently_skipped(self):
        with patch.object(LIVE, "host_memory", return_value=None), patch.object(LIVE.os, "name", "nt"):
            with self.assertRaisesRegex(LIVE.ResourceSafetyError, "unavailable"):
                LIVE.checked_host_memory()

    def test_closure_probe_reservation_remains_distinct_and_requires_refusal(self):
        with socket.socket() as listener:
            listener.bind((LIVE.HOST, 0))
            port = listener.getsockname()[1]
            with LIVE.reserve_probe(port) as probe:
                self.assertNotEqual(probe.getsockname()[1], port)
                listener.listen(1)
                with self.assertRaisesRegex(ValueError, "still reachable"):
                    LIVE.verify_refused(port, probe)
            with LIVE.reserve_probe(port) as probe:
                listener.close()
                LIVE.verify_refused(port, probe)

    def test_windows_port_recovery_rechecks_resources_and_never_replays_workload(self):
        args = LIVE.parse_arguments(["--clients", "10000", "--large"])
        high = {"rangeCount": 16384, "availablePorts": 12000}
        low = {"rangeCount": 16384, "availablePorts": 1000}
        free = {"totalPhysicalBytes": 32 * 1024**3, "freePhysicalBytes": 5 * 1024**3}
        with patch.object(LIVE.os, "name", "nt"), patch.object(LIVE, "checked_host_memory", return_value=free), \
                patch.object(LIVE, "windows_port_headroom", side_effect=[low, high]), \
                patch.object(LIVE.time, "sleep"):
            self.assertEqual(high, LIVE.wait_for_port_headroom(args, ROOT))
        with patch.object(LIVE.os, "name", "nt"), patch.object(LIVE, "checked_host_memory", return_value=free), \
                patch.object(LIVE, "windows_port_headroom", return_value=low), \
                patch.object(LIVE.time, "monotonic", side_effect=[0, LIVE.PORT_RECOVERY_SECONDS + 1]):
            with self.assertRaisesRegex(LIVE.ResourceSafetyError, "dynamic TCP ports"):
                LIVE.wait_for_port_headroom(args, ROOT)

    def test_resource_guard_reports_actual_required_headroom(self):
        sample = {"totalPhysicalBytes": 32 * 1024**3, "freePhysicalBytes": 5 * 1024**3}
        LIVE.ensure_memory_headroom(sample, LIVE.DEFAULT_RAM_RESERVE_MIB)
        with self.assertRaisesRegex(LIVE.ResourceSafetyError,
                                    r"5\.00 GiB.*15\.6%.*6\.00 GiB.*18\.8%"):
            LIVE.ensure_memory_headroom(sample, 6144)
        sample["freePhysicalBytes"] = 1536 * 1024**2
        with self.assertRaisesRegex(LIVE.ResourceSafetyError, r"1\.50 GiB.*2\.00 GiB"):
            LIVE.ensure_memory_headroom(sample, LIVE.DEFAULT_RAM_RESERVE_MIB)
        LIVE.ensure_memory_headroom(sample, 1024)
        sample["freePhysicalBytes"] = 768 * 1024**2
        with self.assertRaises(LIVE.ResourceSafetyError):
            LIVE.ensure_memory_headroom(sample, 1024)
        with self.assertRaises(ValueError):
            LIVE.ensure_memory_headroom(sample, 0)

    def test_ram_reserve_cli_bound(self):
        self.assertEqual(LIVE.DEFAULT_RAM_RESERVE_MIB, LIVE.parse_arguments([]).min_free_ram_mib)
        self.assertEqual(1024, LIVE.parse_arguments(["--min-free-ram-mib", "1024"]).min_free_ram_mib)
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            LIVE.parse_arguments(["--min-free-ram-mib", "0"])


    def test_driver_failure_discloses_admission_timeout(self):
        message = LIVE.missing_driver_result(
            ['Exception in thread "main" java.util.concurrent.TimeoutException'],
            [{"loginCount": 254}], 1, 256)
        self.assertIn("during client admission", message)
        self.assertIn("254/256", message)
        self.assertIn("TimeoutException", message)
        self.assertIn("after client readiness",
                      LIVE.missing_driver_result(["LIVE_CLIENTS_READY 16"], [], 1, 16))
        self.assertIn("successful process exit", LIVE.missing_driver_result([], [], 0, 1))

    def test_large_message_soak_driver_heap_and_oom_diagnostics(self):
        soak = LIVE.parse_arguments(["--large", "--allow-long", "--soak", "--transport",
                                     "message", "--clients", "10000", "--rate", "1",
                                     "--seconds", "1800"])
        self.assertEqual(2048, LIVE.driver_heap_mib("message", soak))
        self.assertEqual(1024, LIVE.driver_heap_mib("stream", soak))
        short = LIVE.parse_arguments(["--large", "--clients", "10000"])
        self.assertEqual(1024, LIVE.driver_heap_mib("message", short))
        self.assertEqual(512, LIVE.driver_heap_mib("message", LIVE.parse_arguments([])))
        smoke = LIVE.parse_arguments(["--smoke"])
        self.assertEqual(128, LIVE.driver_heap_mib("message", smoke))
        message = LIVE.missing_driver_result(
            ["LIVE_CLIENTS_READY 10000", "Terminating due to java.lang.OutOfMemoryError: Java heap space"],
            [{"loginCount": 10000}], 3, 10000)
        self.assertIn("after client readiness", message)
        self.assertIn("OutOfMemoryError", message)

    def test_accepts_exact_nominal_counts(self):
        LIVE.validate_phase(phase(), 20, False)

    def test_rejects_missing_ack_and_omitted_actions(self):
        for row in (phase(acknowledged=19), phase(offered=19, sent=19, acknowledged=19),
                    phase(sent=19, acknowledged=19), phase(sent=19, acknowledged=19, unsent=1)):
            with self.subTest(row=row), self.assertRaises(ValueError):
                LIVE.validate_phase(row, 20, False)

    def test_rejects_missing_histogram_and_bad_window(self):
        row = phase()
        row["dueToAck"]["samples"] = 19
        with self.assertRaises(ValueError):
            LIVE.validate_phase(row, 20, False)
        row = phase()
        row["offeringDurationSeconds"] = 0.5
        with self.assertRaises(ValueError):
            LIVE.validate_phase(row, 20, False)

    def test_calibration_rejects_hidden_pause(self):
        LIVE.validate_phase(phase(sent=16, acknowledged=16, unsent=4, lag=200), 20, True)
        with self.assertRaises(ValueError):
            LIVE.validate_phase(phase(), 20, True)
        with self.assertRaises(ValueError):
            LIVE.validate_phase(phase(sent=16, acknowledged=16, unsent=4, lag=10), 20, True)

    def test_profile_bounds(self):
        with contextlib.redirect_stderr(io.StringIO()):
            for arguments in (["--seconds", "121"], ["--runs", "6"], ["--clients", "1001"], ["--smoke", "--clients", "17"],
                              ["--calibrate"], ["--calibrate", "--clients", "1", "--rate", "20",
                                                "--seconds", "11"]):
                with self.subTest(arguments=arguments), self.assertRaises(SystemExit):
                    LIVE.parse_arguments(arguments)
        args = LIVE.parse_arguments(["--smoke", "--clients", "16", "--seconds", "30"])
        self.assertTrue(args.smoke)
        args = LIVE.parse_arguments(["--seconds", "121", "--allow-long"])
        self.assertTrue(args.allow_long)
        self.assertEqual(3, LIVE.parse_arguments(["--runs", "3"]).runs)

    def test_large_profile_requires_explicit_opt_in(self):
        args = LIVE.parse_arguments(["--large", "--clients", "10000", "--rate", "1"])
        self.assertEqual(10000, args.clients)
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            LIVE.parse_arguments(["--large", "--clients", "10001"])
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            LIVE.parse_arguments(["--large", "--smoke"])
        with tempfile.TemporaryDirectory() as directory:
            config = Path(directory) / "fixture.xml"
            LIVE.config(config, "stream", 12345, args)
            text = config.read_text(encoding="utf-8")
            self.assertIn('name="max-number-players">10004<', text)
            self.assertNotIn('name="max-connections"', text)
            self.assertNotIn('name="max-concurrent-command-lanes"', text)
            self.assertNotIn('name="max-pending-commands"', text)
            self.assertNotIn('name="max-concurrent-admissions"', text)
            self.assertNotIn('name="max-connection-response-queue-bytes"', text)
            LIVE.config(config, "stream", 12345, LIVE.parse_arguments(["--clients", "1000"]))
            self.assertNotIn('name="max-concurrent-command-lanes"', config.read_text(encoding="utf-8"))

    def test_soak_limits_are_explicit_and_bounded(self):
        args = ["--large", "--allow-long", "--soak", "--transport", "stream",
                "--clients", "10000", "--rate", "1", "--seconds", "3600", "--warmup", "120"]
        self.assertTrue(LIVE.parse_arguments(args).soak)
        with contextlib.redirect_stderr(io.StringIO()):
            for altered in ([x for x in args if x != "--soak"], args + ["--rate", "2"],
                            args + ["--seconds", "3601"], args + ["--transport", "both"],
                            args + ["--runs", "2"], [x for x in args if x != "--allow-long"]):
                with self.subTest(altered=altered), self.assertRaises(SystemExit):
                    LIVE.parse_arguments(altered)

    def test_minute_windows_require_exact_counts_and_latency_populations(self):
        row = phase(offered=122, sent=122, acknowledged=122)
        row.update(nominalSeconds=61, offeringDurationSeconds=61.01,
                   minuteWindows=[
                       {"startSecond": 0, "durationSeconds": 60, "sent": 120,
                        "acknowledged": 120, "unsent": 0, "dueToAck": {"samples": 120},
                        "sendToAck": {"samples": 120}},
                       {"startSecond": 60, "durationSeconds": 1, "sent": 2,
                        "acknowledged": 2, "unsent": 0, "dueToAck": {"samples": 2},
                        "sendToAck": {"samples": 2}}])
        LIVE.validate_phase(row, 122, False)
        row["minuteWindows"][1]["acknowledged"] = 1
        with self.assertRaisesRegex(ValueError, "Unreconciled minute"):
            LIVE.validate_phase(row, 122, False)
        row["minuteWindows"] = []
        with self.assertRaisesRegex(ValueError, "Missing or duplicate minute"):
            LIVE.validate_phase(row, 122, False)

    def test_freeze_validation_rejects_modified_binary(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "pom.xml").write_text("<project><version>2.0.0</version></project>", encoding="utf-8")
            candidate = root / "candidate"
            candidate.mkdir()
            rows = []
            for name in LIVE.MODULES:
                module = candidate / name
                module.mkdir()
                jar = module / f"{name}-2.0.0.jar"
                jar.write_bytes(name.encode())
                rows.append({"module": name, "sha256": LIVE.sha(jar)})
            receipt = {"status": "passed", "sourceInputs": {"status": "unchanged"},
                       "steps": [{"step": "reactor-artifacts", "status": "passed",
                                  "evidence": {"modules": rows}}]}
            (candidate / "receipt.json").write_text(json.dumps(receipt), encoding="utf-8")
            selected, verified = LIVE.artifacts(root, candidate)
            self.assertTrue(verified)
            self.assertEqual(len(LIVE.MODULES), len(selected))
            selected["tenio-api"].write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "hash mismatch"):
                LIVE.artifacts(root, candidate)

    def test_classpath_rejects_duplicate_reactor_output(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            selected = {}
            entries = []
            for module, path in LIVE.MODULES.items():
                target = root / path / "target"
                target.mkdir(parents=True)
                jar = target / f"{module}-2.0.0.jar"
                with ZipFile(jar, "w") as archive:
                    archive.writestr("com/tenio/core/" + module + ".class", b"fixture")
                selected[module] = jar
                if module in LIVE.STANDALONE:
                    entries.append(str(target / "classes"))
            manifest = root / "tenio-runtime/target/standalone-test-classpath.txt"
            manifest.write_text(os.pathsep.join(entries), encoding="utf-8")
            self.assertEqual(len(LIVE.STANDALONE), len(LIVE.classpath(root, selected)))
            manifest.write_text(os.pathsep.join([*entries, entries[0]]), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Duplicate"):
                LIVE.classpath(root, selected)

    def test_partial_marker_not_observed_until_newline(self):
        with tempfile.TemporaryDirectory() as directory:
            log = Path(directory) / "fixture.log"
            log.write_text('LIVE_SAMPLE {"value":1}\nLIVE_RESULT {"unfin', encoding="utf-8")
            self.assertEqual([{"value": 1}], LIVE.records(log, "LIVE_SAMPLE "))
            self.assertEqual([], LIVE.records(log, "LIVE_RESULT "))
            log.write_text('LIVE_RESULT {"completed":true}\n', encoding="utf-8")
            self.assertEqual([{"completed": True}], LIVE.records(log, "LIVE_RESULT "))

    def test_fixture_sources_have_full_mit_headers(self):
        license_text = (ROOT / "LICENSE").read_text(encoding="utf-8")
        sources = list(LIVE.SOURCE.rglob("*.java"))
        self.assertEqual(4, len(sources))
        for source in sources:
            self.assertTrue(full_header(source.read_text(encoding="utf-8"), license_text), str(source))


if __name__ == "__main__":
    unittest.main()


"""Verify the additional live runner's accounting and exact-artifact guards."""
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import tempfile
import unittest

from test_license_headers import full_header

ROOT = Path(__file__).resolve().parents[2]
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
                jar.write_bytes(b"fixture")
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
        self.assertEqual(3, len(sources))
        for source in sources:
            self.assertTrue(full_header(source.read_text(encoding="utf-8"), license_text), str(source))


if __name__ == "__main__":
    unittest.main()


import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / "run-staged-rollout.py"
SPEC = importlib.util.spec_from_file_location("tenio_rollout", SCRIPT)
ROLLOUT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(ROLLOUT)
SUCCESS = ("pilot-workload peers=4 exchanges=96 p50Nanos=10 p95Nanos=30 maxNanos=40\n"
           "switchback-rehearsal scope=loopback-jvms outcome=passed\n"
           "recovery-workload scope=loopback-only outcome=passed\n"
           "staged-capacity-workload peers=8 echoes=513 bytes=8208 rejectedCapacity=1 "
           "retired=9 callbackP99UpperNanos=127 callbackMaxNanos=150\n"
           "configured-capacity-workload peers=16 echoes=513 bytes=8208 rejectedCapacity=1 "
           "retired=17 callbackP99UpperNanos=127 callbackMaxNanos=150\n"
           "independent-mixed-workload tcpEchoes=200 udpEchoes=201\n"
           "43 staging rollout scenarios passed\n" + "".join(
               f"benchmark-case category={category} name={name}\n"
               for name, category in ROLLOUT.CASE_CATALOG.items()))


def fake_java(responses, calls):
    def invoke(args, **options):
        calls.append((args, options))
        data = next(responses)
        if isinstance(data, BaseException):
            raise data
        return subprocess.CompletedProcess(args, 0, stdout=data, stderr="")
    return invoke


class StagedRolloutReceiptTest(unittest.TestCase):
    def test_exact_expected_workload_and_case_count(self):
        actual = ROLLOUT.parse_evidence(SUCCESS)
        self.assertEqual({"caseCounts": {'transport': 9, 'fault-injection': 18, 'reconnection': 5, 'rollout': 11},
                          "mixedWorkload": {"tcpEchoes": 200, "udpEchoes": 201},
                          "capacityWorkload": {"peers": 8, "echoes": 513, "bytes": 8208,
                                               "rejectedCapacity": 1, "retired": 9,
                                               "callbackP99UpperNanos": 127,
                                               "callbackMaxNanos": 150},
                          "configuredCapacityWorkload": {"peers": 16, "echoes": 513, "bytes": 8208,
                                                         "rejectedCapacity": 1, "retired": 17,
                                                         "callbackP99UpperNanos": 127,
                                                         "callbackMaxNanos": 150},
                          "scenarios": 43, "peers": 4, "exchanges": 96, "p50Nanos": 10,
                          "p95Nanos": 30, "maxNanos": 40,
                          "switchbackRehearsal": "passed-loopback-jvms",
                          "recoveryWorkload": "passed-loopback-only"}, actual)

    def test_wrong_or_missing_case_count_fails(self):
        for text in ("", SUCCESS.replace("43 staging", "18 staging"), SUCCESS + SUCCESS):
            with self.subTest(text=text), self.assertRaisesRegex(ValueError, "43-scenario"):
                ROLLOUT.parse_evidence(text)

    def test_missing_workload_line_is_not_a_pass(self):
        with self.assertRaisesRegex(ValueError, "workload summary"):
            ROLLOUT.parse_evidence("43 staging rollout scenarios passed")

    def test_one_missing_exchange_is_not_a_pass(self):
        with self.assertRaisesRegex(ValueError, "peer exchanges"):
            ROLLOUT.parse_evidence(SUCCESS.replace("exchanges=96", "exchanges=95"))

    def test_unordered_samples_fail(self):
        with self.assertRaisesRegex(ValueError, "out of order"):
            ROLLOUT.parse_evidence(SUCCESS.replace("maxNanos=40", "maxNanos=20"))

    def test_switchback_summary_is_required_once_per_run(self):
        for result in (SUCCESS.replace(ROLLOUT.SWITCHBACK, ""),
                       SUCCESS + ROLLOUT.SWITCHBACK + "\n"):
            with self.subTest(result=result), self.assertRaisesRegex(ValueError, "switchback marker"):
                ROLLOUT.parse_evidence(result)

    def test_capacity_receipt_does_not_accept_missing_or_inconsistent_accounting(self):
        for result in (SUCCESS.replace("echoes=513", "echoes=512"),
                       SUCCESS.replace("rejectedCapacity=1", "rejectedCapacity=0"),
                       SUCCESS.replace("callbackMaxNanos=150", "callbackMaxNanos=100"),
                       "\n".join(line for line in SUCCESS.splitlines()
                                 if not line.startswith("staged-capacity-workload"))):
            with self.subTest(result=result), self.assertRaises(ValueError):
                ROLLOUT.parse_evidence(result)

    def test_mixed_receipt_requires_exact_independent_exchange_count(self):
        for result in (SUCCESS.replace(ROLLOUT.MIXED, ""),
                       SUCCESS.replace("udpEchoes=201", "udpEchoes=200"),
                       SUCCESS + ROLLOUT.MIXED + "\n"):
            with self.subTest(result=result), self.assertRaisesRegex(ValueError, "mixed workload"):
                ROLLOUT.parse_evidence(result)

    def test_missing_duplicate_or_misclassified_case_fails(self):
        marker = "benchmark-case category=transport name=boundedWriterKeepsOrderAndRejectsWithoutPoisoningTail"
        for text in (SUCCESS.replace(marker, ""), SUCCESS + marker + "\n",
                     SUCCESS.replace(marker, marker.replace("transport", "rollout"))):
            with self.subTest(text=text), self.assertRaisesRegex(ValueError, "benchmark cases"):
                ROLLOUT.parse_evidence(text)

    def test_java_version_mismatch_does_not_compile(self):
        calls = []
        reports, phase, _ = ROLLOUT.run_rollout(
            "java", 1, fake_java(iter(['openjdk version "25.0.1"']), calls))
        self.assertEqual([], reports)
        self.assertEqual("java-version", phase)
        self.assertEqual(1, len(calls))

    def test_repeated_runs_preserve_each_summary(self):
        calls = []
        data = iter(['openjdk version "21.0.1"', "", SUCCESS, SUCCESS])
        reports, phase, error = ROLLOUT.run_rollout("java", 2, fake_java(data, calls))
        self.assertEqual(2, len(reports))
        self.assertIsNone(phase)
        self.assertIsNone(error)
        self.assertEqual([15, 90, 75, 75], [opts["timeout"] for _, opts in calls])

    def test_second_run_failure_preserves_first_result_only(self):
        calls = []
        failure = subprocess.TimeoutExpired(["java"], 45)
        data = iter(['openjdk version "21.0.1"', "", SUCCESS, failure])
        reports, phase, _ = ROLLOUT.run_rollout("java", 2, fake_java(data, calls))
        self.assertEqual(1, len(reports))
        self.assertEqual("run-2", phase)

    def test_failed_receipt_is_not_maven_or_production_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "staging receipt.json"
            ROLLOUT.write_receipt(path, "2026-12-22T00:00:00+00:00", 2,
                                  [ROLLOUT.parse_evidence(SUCCESS)], "run-2")
            content = json.loads(path.read_text(encoding="utf-8"))
            self.assertEqual("local-loopback-staging-rollout", content["kind"])
            self.assertEqual("not-verified", content["productionReadiness"])
            self.assertEqual("failed", content["status"])
            self.assertEqual(2, content["requestedRuns"])
            self.assertEqual(1, content["completedRuns"])
            self.assertEqual("run-2", content["failedAt"])
            self.assertNotIn("steps", content)

    def test_receipt_will_not_overwrite_prior_file(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "existing.json"
            path.write_text("unchanged", encoding="utf-8")
            with self.assertRaises(FileExistsError):
                ROLLOUT.write_receipt(path, "2026-12-22T00:00:00+00:00", 1, [], "compile")
            self.assertEqual("unchanged", path.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()

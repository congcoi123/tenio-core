"""Tests for reporting, source fingerprints and command construction."""
import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(HERE))
SPEC = importlib.util.spec_from_file_location("benchmark_runner", HERE / "run-benchmarks.py")
RUN = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(RUN)


class BenchmarkRunnerTest(unittest.TestCase):
    def test_java_argfile_preserves_spaces_and_classpath(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "args"
            self.assertEqual("@" + str(path), RUN.argfile(path, ["-cp", r'C:\my folder\a.jar;C:\b.jar']))
            self.assertEqual('"-cp"\n"C:/my folder/a.jar;C:/b.jar"\n', path.read_text())
            with self.assertRaises(ValueError):
                RUN.argfile(path, ["unsafe\nargument"])

    def test_median_uses_all_runs(self):
        self.assertEqual(4, RUN.median([9, 1, 4]))
        self.assertEqual(2.5, RUN.median([4, 1]))

    def test_catalogue_counts_never_double_count_and_runtime_is_separate(self):
        counts = {key: sum(category == key for category in RUN.ROLLOUT.CASE_CATALOG.values())
                  for key in set(RUN.ROLLOUT.CASE_CATALOG.values())}
        run = {"caseCounts": counts, "mixedWorkload": {"tcpEchoes": 200, "udpEchoes": 201},
               "capacityWorkload": {}, "configuredCapacityWorkload": {}}
        local = {"runs": [run] * 3, "pilotRoundTripP50MedianMs": 1,
                 "pilotRoundTripP95MedianMs": 2, "pilotRoundTripMaxMs": 3}
        checks = [{"name": "Local transport scenarios", "evidence": local},
                  {"name": "Injected provider boundaries", "evidence": {"checks": 600}},
                  {"name": "Retry scheduler concurrency", "evidence": {"checks": 80}}]
        rows = RUN.catalogue_report(checks, 3, 20, False)
        self.assertEqual(list(RUN.CATALOGUES), [row["name"] for row in rows])
        self.assertEqual([27, 15, 33, 654, 80], [row["completed"] for row in rows[:-1]])
        self.assertEqual(809, sum(row.get("completed", 0) for row in rows))
        self.assertEqual("skipped", rows[-1]["status"])
        self.assertTrue(all(row["status"] == "passed" for row in rows[:-1]))
        partial = RUN.catalogue_report(checks[:1], 3, 20, True)
        self.assertEqual("not-verified", partial[3]["status"])
        self.assertEqual(54, partial[3]["completed"])
        self.assertEqual("not-verified", partial[4]["status"])
        self.assertEqual("not-verified", partial[-1]["status"])

    def test_historical_zero_tests_are_not_current_runtime_evidence(self):
        suites = {name: {"tests": 2, "failures": 0, "errors": 0, "skipped": 0}
                  for name in RUN.RUNTIME_TESTS}
        checks = [{"name": "Full-runtime headless tests", "evidence": {"suites": suites}}]
        detail = RUN.catalogue_report(checks, 3, 20, True)[-1]["evidence"]
        self.assertEqual(12, detail["junitTests"])
        self.assertEqual(6, detail["historicalZeroTests"])
        self.assertEqual(6, detail["currentRuntimeTests"])
        self.assertEqual(set(RUN.HISTORICAL_ZERO_TESTS), set(detail["historicalZeroSuites"]))

    def test_microbenchmark_requires_measurements_and_disabled_workers(self):
        sample = ("packet-creation ns/op=35.1 bytes/op=64.0\n"
                  "fifo ns/op=34.0 bytes/op=24.0\n"
                  "inline ns/op=2.4 bytes/op=0.0\n"
                  "disabledFeatureWorkers=0 sink=123\n")
        metrics = RUN.microbenchmark_metrics(sample)
        self.assertEqual({"nanosPerOperation": 2.4, "allocatedBytesPerOperation": 0.0}, metrics["inline"])
        for text in (sample.replace("disabledFeatureWorkers=0", "disabledFeatureWorkers=1"),
                     sample + sample, sample.replace("ns/op=2.4", "ns/op=NaN")):
            with self.assertRaises(ValueError):
                RUN.microbenchmark_metrics(text)

    def test_source_inventory_includes_moved_test_and_excludes_run_outputs(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in ("pom.xml", "configuration.example.xml", "checkstyle.xml",
                         "benchmarks/src/test/java/Case.java"):
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("before")
            before = RUN.source_identity(root)
            output = root / "benchmarks/target/results/receipt.json"
            output.parent.mkdir(parents=True)
            output.write_text("generated")
            self.assertEqual(before, RUN.source_identity(root))
            (root / "benchmarks/src/test/java/Case.java").write_text("after")
            self.assertNotEqual(before, RUN.source_identity(root))


if __name__ == "__main__":
    unittest.main()

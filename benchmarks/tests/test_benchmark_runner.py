"""Tests for reporting, source fingerprints and command construction."""
import importlib.util
import json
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

    def test_catalogue_counts_never_double_count_and_runtime_is_separate(self):
        names = [name for suites in RUN.QUICK_SUITES.values() for name in suites]
        self.assertEqual(len(names), len(set(names)))
        run = {name: {"tests": 2, "failures": 0, "errors": 0, "skipped": 0} for name in names}
        checks = [{"name": "Current framework regressions", "evidence": {"suites": run}}] * 3
        rows = RUN.catalogue_report(checks, 3, False)
        self.assertEqual(list(RUN.CATALOGUES), [row["name"] for row in rows])
        self.assertEqual(len(names) * 6, sum(row.get("executedTests", 0) for row in rows))
        self.assertEqual("skipped", rows[-1]["status"])
        self.assertTrue(all(row["status"] == "passed" for row in rows[:-2]))
        self.assertEqual("not-verified", rows[-2]["status"])
        partial = RUN.catalogue_report(checks[:1], 3, True)
        self.assertTrue(all(row["status"] == "not-verified" for row in partial))

    def test_current_invocation_must_have_exact_passing_suite_rows(self):
        sample = "[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.1 s -- in example.OneTest\n"
        self.assertEqual(4, RUN.suite_evidence(sample, ("OneTest",))["OneTest"]["tests"])
        for invalid in (sample + sample, sample.replace("Skipped: 0", "Skipped: 1"),
                        sample.replace("Failures: 0", "Failures: 1"), "", sample.replace("OneTest", "OtherTest")):
            with self.assertRaises(ValueError):
                RUN.suite_evidence(invalid, ("OneTest",))

    def test_runtime_evidence_is_separate(self):
        suites = {name: {"tests": 2, "failures": 0, "errors": 0, "skipped": 0} for name in RUN.RUNTIME_TESTS}
        checks = [{"name": "Full-runtime headless tests", "evidence": {"suites": suites}}]
        row = RUN.catalogue_report(checks, 3, True)[-1]
        self.assertEqual(len(suites) * 2, row["evidence"]["junitTests"])
        self.assertEqual("not-verified", row["status"])

    def test_foundation_workloads_require_exact_unique_positive_measurements(self):
        rows = [{"workload": name, "category": RUN.FOUNDATION_CATEGORIES[name],
                 "operations": 100 if name in ("Create and cancel", "Class discovery") else 10_000,
                 "elapsedNanos": 1000}
                for name in sorted(RUN.FOUNDATION_WORKLOADS)]
        text = "\n".join("BENCHMARK " + json.dumps(row) for row in rows)
        self.assertEqual(8, len(RUN.foundation_metrics(text, "quick")))
        for invalid in (text + "\n" + text.splitlines()[0], "\n".join(text.splitlines()[1:]),
                        text.replace('"operations": 10', '"operations": 0')):
            with self.assertRaises(ValueError):
                RUN.foundation_metrics(invalid, "quick")

        with self.assertRaises(ValueError):
            RUN.foundation_metrics(text, "extended")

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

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

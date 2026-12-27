#!/usr/bin/env python3
"""Run the locally resolvable transport contract tests, not the Maven release gate."""

import argparse
import os
from pathlib import Path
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

TEST_ROOT = ROOT / "tenio-runtime/src/test/java"
TEST = TEST_ROOT / "com/tenio/core/transport"
BENCHMARK = ROOT / "benchmarks/src/test/java/com/tenio/core/transport"
JARS = (
    "junit-platform-console-standalone-1.11.2.jar",
    "mockito-core-5.14.1.jar",
    "byte-buddy-1.15.3.jar",
    "byte-buddy-agent-1.15.3.jar",
    "objenesis-3.3.jar",
)
WRITERS = (
    "GenerationFencedReliablePacketWriter",
    "OrderedReliablePacketWriter",
    "ReliableStreamPacketWriter",
)


def java_tool(name):
    home = os.environ.get("JAVA_HOME")
    executable = name + (".exe" if os.name == "nt" else "")
    return str(Path(home) / "bin" / executable) if home else executable


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jars", required=True, type=Path, help="directory of existing test JARs")
    parser.add_argument("--runs", type=int, default=3, choices=range(1, 101),
                        metavar="1..100", help="number of complete repetitions (default: 3)")
    args = parser.parse_args()
    jars = [(args.jars / name).resolve() for name in JARS]
    missing = [jar.name for jar in jars if not jar.is_file()]
    if missing:
        parser.error("missing test JARs: " + ", ".join(missing))

    sources = sorted(path for part in ("api", "capability", "channel", "configuration",
                                  "lifecycle", "nio", "binding", "staging")
                     for path in main_sources("transport/" + part))
    sources += [path for path in main_sources("entity/internal") if path.stem in {
            "PlayerIncarnation", "DefaultPlayerIncarnation", "PlayerIncarnationRegistry"}]
    sources += [ROOT / "benchmarks/src/test/java/com/tenio/core/transport/staging" / name
                for name in ("HistoricalCapacity.java", "HistoricalSelection.java",
                             "LocalStagingPilot.java", "StagedPlayerEndpoint.java", "StagedPlayerDirectory.java")]
    sources += [protocol_source(name)
                for name in (*WRITERS, "ReliablePacketWriter", "ReliablePacketStream",
                             "SerialPacketIngress", "StagedPacketRoute")]
    tests = [TEST / "TransportSpiTest.java", TEST / "TransportConnectionRegistryTest.java"]
    tests += sorted(path for root in (TEST, BENCHMARK)
                    for part in ("channel", "lifecycle", "nio", "binding", "staging")
                    for path in (root / part).glob("*Test.java"))
    tests += [TEST / "protocol" / (name + "Test.java")
              for name in (*WRITERS, "ReliablePacketStream", "SerialPacketIngress", "StagedPacketRoute")]
    tests += [BENCHMARK / "protocol" / (name + "Test.java")
              for name in ("TcpWriterLoopbackParity", "TcpWriterParityHarness")]
    helpers = [BENCHMARK / "staging" / name
               for name in ("StagedRolloutScenarios.java", "StagedDrainScenarios.java",
                            "LocalStagingPilotScenarios.java", "LocalPilotProcessScenarios.java",
                            "LocalPilotRecoveryScenarios.java", "StagedRetirementScenarios.java",
                            "StagingProviderBoundaryScenarios.java")]
    selectors = [arg for path in tests
                 for arg in ("--select-class", ".".join(path.relative_to(TEST_ROOT if path.is_relative_to(TEST_ROOT) else ROOT / "benchmarks/src/test/java").with_suffix("").parts))]

    try:
        with tempfile.TemporaryDirectory(prefix="tenio-contracts-") as directory:
            dependencies = os.pathsep.join(map(str, jars))
            compile_args = ["--release", "21", "-Xlint:all", "-cp", dependencies,
                            "-d", directory, *map(str, sources + helpers + tests)]
            args_file = Path(directory) / "compile.args"
            args_file.write_text("\n".join('"' + arg.replace("\\", "/") + '"' for arg in compile_args) + "\n",
                                 encoding="utf-8")
            subprocess.run([java_tool("javac"), "@" + str(args_file)], check=True, timeout=90)
            classpath = os.pathsep.join((directory, dependencies))
            for iteration in range(1, args.runs + 1):
                print(f"Transport contract pass {iteration}/{args.runs}", flush=True)
                subprocess.run([java_tool("java"), f"-javaagent:{jars[1]}", "-cp", classpath,
                                "org.junit.platform.console.ConsoleLauncher", "execute",
                                "--disable-ansi-colors", "--fail-if-no-tests", "--details", "summary",
                                *selectors], check=True, timeout=60)
    except subprocess.CalledProcessError as error:
        parser.exit(1, f"{Path(error.cmd[0]).name} exited with status {error.returncode}\n")
    except subprocess.TimeoutExpired as error:
        parser.exit(1, f"{Path(error.cmd[0]).name} exceeded {error.timeout} seconds\n")
    except OSError as error:
        parser.exit(1, f"Could not start transport verification: {error}\n")


if __name__ == "__main__":
    main()

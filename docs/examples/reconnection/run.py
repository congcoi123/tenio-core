"""Compile and run the local reconnection walkthroughs against this reactor's test receipt."""
import argparse
import os
from pathlib import Path
import socket
import subprocess

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", required=True, help="Java 21 executable path")
    parser.add_argument("--mode", choices=("both", "application", "token"), default="both")
    args = parser.parse_args()
    java = Path(args.java).resolve()
    javac = java.with_name("javac.exe" if os.name == "nt" else "javac")
    if not java.is_file() or not javac.is_file():
        parser.error("--java must point to a JDK with a sibling javac")
    receipt = ROOT / "tenio-runtime/target/standalone-test-classpath.txt"
    if not receipt.is_file():
        parser.error("Build current sources and run ModuleBoundaryTest first (see docs/reconnection.md)")
    entries = receipt.read_text(encoding="utf-8").strip().split(os.pathsep)
    expected = ROOT / "tenio-runtime/target/classes"
    if expected.resolve() not in [Path(entry).resolve() for entry in entries]:
        parser.error("The classpath receipt is from a different checkout; rebuild here")
    if not all(Path(entry).exists() for entry in entries):
        parser.error("The classpath receipt is stale; rebuild here")
    cp = os.pathsep.join(entry for entry in entries if Path(entry).name != "test-classes")
    output = ROOT / "target/reconnection-example"
    output.mkdir(parents=True, exist_ok=True)
    subprocess.run([str(javac), "-cp", cp, "-d", str(output), str(HERE / "ReconnectionDemo.java")],
                   check=True, cwd=ROOT, timeout=60)
    modes = ("application", "token") if args.mode == "both" else (args.mode,)
    for mode in modes:
        with socket.socket() as reservation:
            reservation.bind(("127.0.0.1", 0))
            port = reservation.getsockname()[1]
        subprocess.run([str(java), "-Djava.awt.headless=true", "-cp", str(output) + os.pathsep + cp,
                        "example.reconnection.ReconnectionDemo", mode, str(HERE / f"{mode}.xml"), str(port)],
                       check=True, cwd=output, timeout=90)


if __name__ == "__main__":
    main()

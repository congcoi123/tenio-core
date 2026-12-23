# TenIO benchmarks

Reproducible, headless framework workloads. Everything in this directory is
test-only: no benchmark JAR is published. The Maven
runtime module includes these Java test sources, so moving them here does not
remove the regression tests from `mvn test`.

## Run

Install Java 21 and Python 3.10 or later. Set `JAVA_HOME` (or put Java on your
PATH). No external server, database, Maven repository or game client is
required for the default benchmark.

Windows CMD, from the repository root:

```cmd
benchmarks\run.cmd
```

Linux/macOS:

```sh
./benchmarks/run.sh
```

The runner prints a result table, observed local latency statistics and the
output directory. All raw logs and a structured `receipt.json` are written
to an ignored, unique `benchmarks/target/results/` directory. A failed
workload returns a nonzero exit code; no previous result is overwritten.

Customize repetitions or include the full-runtime tests (Maven required):

```cmd
benchmarks\run.cmd --runs 10 --scheduler-runs 100 --runtime
```

```sh
./benchmarks/run.sh --runs 10 --scheduler-runs 100 --runtime
```

The runtime mode builds from source and runs actual Maven process tests,
the disabled-feature microbenchmark and the offscreen performance-history
panel. It does not install or publish any artifacts. Artifact-level
verification is separately covered by the normal build and packaged-runtime
tests.

## GitHub Actions

The [Benchmarks workflow](../.github/workflows/benchmarks.yml) runs the public
scripts on Windows and Ubuntu for pushes and pull requests. A nightly and
manual extended run includes Maven-based runtime workloads on Ubuntu.
Download the workflow artifacts for raw logs, receipts and the dashboard image
when generated. Correctness failures fail the job; latency and throughput are
informational on shared CI runners, not machine-independent performance limits.

## Workloads

| Workload | What is exercised |
| --- | --- |
| Local staging rollout | 43 scenarios per repetition: real TCP/UDP loopback, concurrent reliable writes, ordered ingress, capacity, retirement, recovery and local JVM switchback. |
| Retry scheduler smoke | Four shutdown and concurrency cases per repetition; verifies bounded signals and callback cleanup. |
| Injected provider | Six contract cases repeated 100 times, using a synthetic provider without a concrete NIO dependency. |
| Full-runtime headless tests | Standalone child-JVM TCP, UDP, WebSocket and HTTP traffic, launcher profile selection, session recovery and replacement, and socket reader/writer parity. |
| Disabled-feature microbenchmark | Packet creation, FIFO and inline dispatch; reports median ns/op and allocated bytes/op. |
| Offscreen dashboard | Loads the performance archive off the event-dispatch thread and renders a diagnostic PNG without opening a desktop window. |

The focused JUnit tests, their process fixtures, and their shared scenarios
are in [src/test/java](src/test/java) and still run in the runtime Maven
suite. Additional transport contract repetitions can be run with
`python benchmarks/run-transport-contracts.py --jars <directory>` using the
explicit JUnit and Mockito test JARs required by that script. The standalone
rollout can also be run with
`python benchmarks/run-staged-rollout.py --runs 3 --receipt <new-json-path>`.

## Recorded results and limits

- [Local headless run receipt](results/local-headless-2026-12-23.json): 129 rollout checks, 80 scheduler checks and 600 injected-provider checks passed. Timing is illustrative; the host was also running an independent checkout test.
- [Disabled-feature comparison](results/disabled-results.md): historical
  isolated before/after timing and allocation measurements.
- [Local application workload](results/application-local-2026-12-23.md):
  historical integration measurements from a separate game application.

These are finite, single-machine workloads. The staging echo figures are not
the maximum number of real players a production JVM can handle. The
microbenchmark measures individual operations, not network throughput. The
external application numbers were observed before the module split and must
not be treated as acceptance for the new modular build. Measure realistic
game logic, visibility, persistence, combat, latency, GC and multi-host
deployment separately before making a capacity claim.

# TenIO benchmarks

Reproducible, headless framework workloads. Benchmark classes are test sources compiled into the runtime test classpath; no benchmark JAR is published. Both profiles execute the current framework, without an external server, database or graphical client.

## Requirements and commands

Use Java 21, Maven and Python 3.10 or later. Set `JAVA_HOME`; Maven must use the same JDK. Maven resolves the normal test dependencies. On Unix, Bash and Python 3 are required.

| Profile | Windows CMD | Linux/macOS |
| --- | --- | --- |
| Quick | `benchmarks\run.cmd` | `./benchmarks/run.sh` |
| Extended | `benchmarks\run.cmd --runtime` | `./benchmarks/run.sh --runtime` |
| Repeated | `benchmarks\run.cmd --runs 5 --runtime` | `./benchmarks/run.sh --runs 5 --runtime` |

`--runs N` repeats the quick suite (default 3, range 1–100). `--runtime` additionally runs the full headless process suites, allocation/time microbenchmark and dashboard smoke. `--maven PATH` selects the Maven executable. The first repetition runs `clean test`; subsequent repetitions reuse compilation but execute the selected tests again. Keep other builds off the same checkout while running. The tests do not install or publish artifacts.

## Workloads and acceptance criteria

The [runner](run-benchmarks.py) requests exact test classes, assigns each one to a single catalogue, and reads only the current Maven invocation's test results. Missing, duplicate, skipped, failed or errored suites fail the workload. Counts are actual executed tests, including parameterized cases, not estimates of concurrency or throughput.

| Catalogue | Current workload |
| --- | --- |
| Transport | NIO Stream and Datagram provider operations, exact packet framing, Message ingress, bounded ordered writes, queue admission and framing regressions. |
| Reconnection | Recovery and retention, generation fencing, incarnation concurrency, exact binding ownership and stale removal. |
| Rollout | Provider endpoint lifecycle, capacity reuse, admission readiness, shutdown, named listener configuration and cleanup. |
| Fault injection | Failed/stale writes, connection refusal, mailbox/rate rejection, execution ordering and cancellation. |
| Scheduler | Cron, active-job execution, scheduling lifecycle and registration. |
| Runtime/headless | Real configured server JVMs, independent transport provider canaries, login/recovery, multi-listener isolation, mixed traffic, HTTP, bounded admission, rollback and module ownership. |

The extended process tests are in [ConfiguredTransportLauncherTest](src/test/java/com/tenio/core/ConfiguredTransportLauncherTest.java), [ApplicationLauncherProfilesTest](src/test/java/com/tenio/core/ApplicationLauncherProfilesTest.java), and the runtime module's ModuleBoundaryTest. They exercise actual loopback connections, authenticated Stream and Message companion traffic (including Message-only startup and cross-kind replacement), capacity enforcement and reuse, fault handling, fresh-process restart and recovery. The suite also checks real Player inputs execute exactly once and in order via the selected event or command mode. These finite workloads verify correctness under controlled pressure, not maximum player capacity. Loopback Stream probes explicitly bind a different source port from the destination to prevent a TCP self-connection from masquerading as an active listener. Shutdown requires the exact child process to exit and the connection attempt to be refused; neither successful connections nor timeouts are accepted as closure.

### Operation microbenchmark (`--runtime`)

[DisabledFeatureBenchmark](src/test/java/com/tenio/core/benchmark/DisabledFeatureBenchmark.java) uses one JVM fork with a fixed 256 MiB heap. Packet creation, FIFO enqueue/peek/dequeue and inline command dispatch each run four warm-up rounds and seven measured rounds of two million operations. Output includes median nanoseconds and allocated bytes per operation. The runner requires all three measurements and verifies no command-dispatch or performance-export worker exists with those features disabled. Compare equivalent JVM settings and hardware across multiple forks; no absolute performance threshold is applied.

### Headless dashboard (`--runtime`)

[PanelSmoke](src/test/java/com/tenio/core/admin/PanelSmoke.java) loads the performance archive off the event-dispatch thread and renders `performance-panel.png`. Both a completion marker and a nonempty image are required. This checks archive loading and rendering, not interactive frame rate.

### Cluster process workload

Package the reactor first (`mvn clean verify`), then run:

```sh
python benchmarks/run-cluster.py --java PATH_TO_JAVA
```

This launches packaged peers with disposable TLS credentials and checks configuration, authorization, peer messaging, bounded admission, snapshot demand and restart. The default workload requires 24 exact successful exchanges at capacity one after peer restart, with no retries or skipped failures. `--exchanges 128` increases the workload (range 24–1024). Its receipt and round-trip timing are separate from the quick and extended runner results.

## Results and troubleshooting

Results are written under a new `benchmarks/target/results/<run-id>/` directory. The console groups actual test executions by catalogue; the JSON receipt records completed repetitions, per-suite counts, workload status, source SHA-256 fingerprints, and elapsed wall time. Extended mode also records the microbenchmark measurements and dashboard image. `productionCapacityVerified` is always false for these single-machine tests.

Example summary from a three-repetition quick run (counts come from the executed test suites):

```text
BENCHMARK CATALOGUE     RESULT          EVIDENCE
Transport               PASSED          3/3 runs; 327 tests
Reconnection            PASSED          3/3 runs; 168 tests
Rollout                 PASSED          3/3 runs; 213 tests
Fault injection         PASSED          3/3 runs; 66 tests
Scheduler               PASSED          3/3 runs; 33 tests
Runtime/headless        SKIPPED         Enable --runtime
Unique quick test executions: 807 (runtime tests and microbenchmarks reported separately)
```

A successful invocation returns exit code 0; any incomplete workload returns nonzero and preserves the logs and receipt. Inspect `receipt.json`, then `quick-*.log`, `runtime-maven.log`, `disabled-feature.log` or `panel.log` as applicable. Run `python -m unittest discover -s benchmarks/tests` to verify the runner and source-license checks. Confirm Java 21, Maven dependencies and free loopback ports before repeating a failed test.

## GitHub Actions

The [Benchmarks workflow](../.github/workflows/benchmarks.yml) runs the quick profile on Ubuntu and Windows for pull requests targeting develop or master and pushes to either branch. Pushes, including merges, also run the extended profile on Ubuntu. Results are archived even on failure. Shared-runner timings are informational; do not treat them as production capacity guarantees.

## Maintaining benchmarks

Update this guide and the catalogue whenever a workload changes. Retain tests of current public contracts, actual providers and runtime behavior; do not introduce independent implementations of framework features into the benchmark fixtures. Compare only identical workloads, hardware and JVM settings. For production capacity, measure representative application logic, persistence, visibility, latency, CPU, memory, garbage collection and multi-host behavior.

> Happy coding !

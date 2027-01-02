# TenIO benchmarks

Reproducible, headless framework workloads. Benchmark classes are test sources compiled into the runtime or Foundation test classpath; no benchmark JAR is published. Both profiles execute the current framework and Foundation, without an external server, database or graphical client.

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

Verified summary from a three-repetition quick and extended run:

```text
BENCHMARK CATALOGUE     RESULT          EVIDENCE
Transport               PASSED          3/3 runs; 426 tests
Reconnection            PASSED          3/3 runs; 168 tests
Rollout                 PASSED          3/3 runs; 264 tests
Fault injection         PASSED          3/3 runs; 222 tests
Scheduler               PASSED          3/3 runs; 36 tests
Runtime/headless        PASSED          61 JUnit tests; microbenchmark and dashboard
Unique quick test executions: 1116 (runtime tests and microbenchmarks reported separately)
```

Single-fork median time and allocation: packet creation 8.154 ns / 64 bytes per operation,
FIFO 37.496 ns / 48 bytes, inline command 1.845 ns / 0 bytes. The headless dashboard
rendered successfully. All suites passed without failures, errors or skips, and the 636
benchmark source inputs were unchanged. Timings are informational, not production capacity.
[Verified audit and live capacity receipts](results/live-audit-verified-2027-01-02.json).

A successful invocation returns exit code 0; any incomplete workload returns nonzero and preserves the logs and receipt. Inspect `receipt.json`, then `quick-*.log`, `runtime-maven.log`, `disabled-feature.log` or `panel.log` as applicable. Run `python -m unittest discover -s benchmarks/tests` to verify the runner and source-license checks. Confirm Java 21, Maven dependencies and free loopback ports before repeating a failed test.

## GitHub Actions

The [Benchmarks workflow](../.github/workflows/benchmarks.yml) runs the quick profile on Ubuntu and Windows for pull requests targeting develop or master and pushes to either branch. Pushes, including merges, also run the extended profile on Ubuntu. Results are archived even on failure. Shared-runner timings are informational; do not treat them as production capacity guarantees.

## Sustained live-client benchmark

This additional profile runs separate, disposable server and client JVMs over real loopback listeners. It does not replace the quick, extended or Cluster profiles above. It starts authenticated Players, sends unique echo requests at a fixed offered rate independent of replies, validates each acknowledgement in order, and reconciles every scheduled action. The Stream workload uses the Zero codec; the Message workload uses MessagePack on WebSocket. Both use the actual Core packet codec and runtime event/response path, not a simulated transport or a separate echo engine.

### Run locally

First package the project with Java 21 (`mvn clean verify`) to create the reactor JARs and resolved standalone classpath. Run from the repository root with Python 3.10+ and `JAVA_HOME` pointing to the JDK.

| Profile | Windows CMD | Linux/macOS |
| --- | --- | --- |
| Small smoke | `benchmarks\run-live.cmd --smoke` | `bash benchmarks/run-live.sh --smoke` |
| 16 clients, 10 Hz | `benchmarks\run-live.cmd --smoke --clients 16 --rate 10 --warmup 3 --seconds 10` | `bash benchmarks/run-live.sh --smoke --clients 16 --rate 10 --warmup 3 --seconds 10` |
| Known-pause calibration | `benchmarks\run-live.cmd --calibrate --clients 1 --rate 20 --warmup 1 --seconds 3` | `bash benchmarks/run-live.sh --calibrate --clients 1 --rate 20 --warmup 1 --seconds 3` |
| 64 clients, 20 Hz | `benchmarks\run-live.cmd --clients 64 --rate 20 --warmup 30 --seconds 60` | `bash benchmarks/run-live.sh --clients 64 --rate 20 --warmup 30 --seconds 60` |
| 64 clients, 20 Hz, 1,024 chars (1,280 req/s) | `benchmarks\run-live.cmd --clients 64 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` | `bash benchmarks/run-live.sh --clients 64 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` |
| 128 clients, 20 Hz, 1,024 chars (2,560 req/s) | `benchmarks\run-live.cmd --clients 128 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` | `bash benchmarks/run-live.sh --clients 128 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` |
| 256 clients, 20 Hz, 1,024 chars (5,120 req/s) | `benchmarks\run-live.cmd --clients 256 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` | `bash benchmarks/run-live.sh --clients 256 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` |
| 512 clients, 20 Hz, 1,024 chars (10,240 req/s) | `benchmarks\run-live.cmd --clients 512 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` | `bash benchmarks/run-live.sh --clients 512 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` |
| 1,000 clients, 5 Hz, 1,024 chars (5,000 req/s) | `benchmarks\run-live.cmd --clients 1000 --rate 5 --proof-chars 1024 --warmup 10 --seconds 30` | `bash benchmarks/run-live.sh --clients 1000 --rate 5 --proof-chars 1024 --warmup 10 --seconds 30` |
| 1,000 clients, 10 Hz, 1,024 chars (10,000 req/s) | `benchmarks\run-live.cmd --clients 1000 --rate 10 --proof-chars 1024 --warmup 10 --seconds 30` | `bash benchmarks/run-live.sh --clients 1000 --rate 10 --proof-chars 1024 --warmup 10 --seconds 30` |
| 1,000 clients, 20 Hz, 1,024 chars (20,000 req/s) | `benchmarks\run-live.cmd --clients 1000 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` | `bash benchmarks/run-live.sh --clients 1000 --rate 20 --proof-chars 1024 --warmup 30 --seconds 60 --runs 3` |
| 256 clients, 20 Hz, 4,096 chars (5,120 req/s) | `benchmarks\run-live.cmd --clients 256 --rate 20 --proof-chars 4096 --warmup 30 --seconds 60 --runs 3` | `bash benchmarks/run-live.sh --clients 256 --rate 20 --proof-chars 4096 --warmup 30 --seconds 60 --runs 3` |
| 2,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --transport stream --clients 2000 --rate 1 --proof-chars 1024 --warmup 5 --seconds 10` | `bash benchmarks/run-live.sh --large --transport stream --clients 2000 --rate 1 --proof-chars 1024 --warmup 5 --seconds 10` |
| 5,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --transport stream --clients 5000 --rate 1 --proof-chars 1024 --warmup 5 --seconds 10` | `bash benchmarks/run-live.sh --large --transport stream --clients 5000 --rate 1 --proof-chars 1024 --warmup 5 --seconds 10` |
| 10,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --transport stream --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 30` | `bash benchmarks/run-live.sh --large --transport stream --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 30` |
| 10,000 Message clients, 1 Hz | `benchmarks\run-live.cmd --large --transport message --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 30` | `bash benchmarks/run-live.sh --large --transport message --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 30` |

By default both reliable transports are run sequentially; use `--runs 3` for three independent JVM repetitions per transport (maximum five), or select one with `--transport stream` or `--transport message`. The client count can range from 1 to 1,000 normally, or up to 10,000 with explicit `--large`; the offered rate from 1 to 50 Hz, and the proof string from 48 to 4,096 characters (`--proof-chars`). These are configured limits of the harness, not verified server capacity. A phase exceeding 120 seconds requires explicit `--allow-long` (maximum 7,200 seconds and ten million scheduled operations per cell). Increase one dimension at a time only after passing smaller profiles. The small smoke profile is capped at 16 clients, 20 Hz, five seconds of warmup and 30 seconds of measurement with smaller JVM heaps. Calibration intentionally inserts one 200 ms scheduling pause in a single client; its unsent ticks must be counted, not hidden. It is not a nominal load result.

The opt-in large profile increases the disposable fixture's Player target (requested clients plus four fixture slots), per-IP allowance, server/driver maximum heaps to 2 GiB/1 GiB and finite login readiness allowance to ten minutes. Reliable listener capacity and shared execution/admission budgets are derived by the framework rather than explicitly inflated by the harness. Each sample verifies the resulting capacities independently. For a large Message soak only, the independent
JDK WebSocket driver uses a bounded 2 GiB heap and requires that capacity in available RAM in addition to the
configured reserve after server startup. This does not increase server heap or change the offered workload. It does not override framework resource defaults, disable backpressure, modify OS settings, or guarantee that a given machine can sustain the requested population. Start at 2,000, then 5,000, then 10,000 clients; increase rate after passing. On Windows, the available dynamic source-port range and residual TCP TIME_WAIT connections may limit closely repeated loopback runs. Wait for ports to become available instead of changing system settings.

The runner replaces reactor classpath entries with the exact packaged JARs (no compiled main or test classes from the reactor), compiles the dedicated non-published fixtures and checks their JavaDocs in the result directory, and fingerprints all nine candidate artifacts, resolved dependencies and fixture inputs before and after the run, selecting eight modules for standalone execution. Optionally pass `--candidate PATH_TO_ARCHIVED_CANDIDATE` with a passing unchanged-source gate `receipt.json` and nine module JAR directories to require the frozen artifact hashes. The local resolved dependency classpath must still be available. The runner does not clean, reinstall or publish any artifacts. It does not start Cluster as part of this workload.

### Endurance and soak profiles

A short capacity pass is not a long-duration stability test. After passing the smaller
profiles, run a separate five-minute measurement at 10,000 clients first, then a
30-minute soak at the same offered rate. A 60-minute soak can be selected explicitly
if the shorter runs pass and host headroom is sufficient.

| Profile | Windows CMD | Linux/macOS |
| --- | --- | --- |
| 5-minute Stream, 10,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --allow-long --transport stream --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 300` | `bash benchmarks/run-live.sh --large --allow-long --transport stream --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 300` |
| 5-minute Message, 10,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --allow-long --transport message --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 300` | `bash benchmarks/run-live.sh --large --allow-long --transport message --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 300` |
| 30-minute Stream soak, 10,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --allow-long --soak --transport stream --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 1800` | `bash benchmarks/run-live.sh --large --allow-long --soak --transport stream --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 1800` |
| 30-minute Message soak, 10,000 clients, 1 Hz | `benchmarks\run-live.cmd --large --allow-long --soak --transport message --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 1800` | `bash benchmarks/run-live.sh --large --allow-long --soak --transport message --clients 10000 --rate 1 --proof-chars 1024 --warmup 10 --seconds 1800` |

For a 60-minute soak use `--seconds 3600` with the same explicit options. The
`--soak` profile permits one transport and one repetition at 1 Hz, 1,800–3,600
seconds, with at most 37.2 million scheduled actions per run including warmup.
The ordinary ten-million-action ceiling remains unchanged. Do not run these profiles
concurrently on the same host; allow Windows TCP ports to recover between runs.
The memory, CPU, heap, log-disk and deadline safeguards remain enabled. The driver terminates immediately
on JVM out-of-memory failure and records rotation-bounded GC logs (three 10 MiB files) for diagnosis;
server and driver resource use are measured separately.

The driver verifies rational per-peer tick offsets for every supported frequency before launching work, including exact minute boundaries. Phases of at least one minute additionally produce fixed-size minute latency cohorts
associated with intended send times. Every cohort must reconcile sent, unsent,
acknowledged, and histogram populations against its duration and the aggregate.
The five-second server snapshots and one-second host RAM samples provide timeseries
for heap, GC, thread count, live owners and command counters. Retained memory
after GC and complete final connection cleanup matter more than peak heap alone.

### Results and bounds

For each cell, the console prints transport, client count, scheduled requests, acknowledgements, unsent requests, achieved acknowledgements per second during the actual offering window and due-to-ACK p99. The JSON records the warmup and measured durations, drain interval, acknowledged-within-window count, encoded application packet bytes (not link-layer bytes), p50/p95/p99/max for intended-due-to-ACK, actual-send-to-ACK and launch lag. Quantiles use bounded one-millisecond upper-bound buckets with an explicit overflow count. A successful reliable nominal cell has no unsent, missing, duplicate or reordered acknowledgements, server callbacks match the acknowledged count, shared command rejection and outstanding counts are zero after draining, every Player and connection is retired after client close, and the owned JVM exits with an actually refused loopback port. A timeout is not accepted as proof of closure.

The live profile uses an absolute available physical RAM reserve, rather than a fixed percentage of the machine's memory. The default is 2,048 MiB (2 GiB), configurable with `--min-free-ram-mib` (range 1,024–65,536). For a machine already running other applications, `--min-free-ram-mib 1024` explicitly permits a smaller 1 GiB reserve; use a small workload first. The reserve cannot be disabled. Preflight checks run before launching the load clients, and on supported Windows/Linux hosts before compilation and server startup as well. While the workload runs, the runner monitors available RAM every second on Windows/Linux and retains the JVM resource snapshots every five seconds as an additional guard and fallback on other systems. An insufficient reserve produces ABORTED with the observed and required available RAM; it is not evidence of a framework failure. The explicitly bounded low-footprint smoke/calibration uses 128/256 MiB server heap and 64/128 MiB driver heap. Sustained heap or process CPU pressure and insufficient log disk space also stop the workload; incomplete results fail. The runner logs JVM heap use/commit/max, direct buffer memory, GC count/time, platform threads, process CPU, connection/Player/Room counts, shared command rejection and outstanding-work counts, and separate OS samples for the owned server and driver (RSS/private memory or anonymous memory, handles, CPU where supported). Missing optional OS process counters are null; missing expected Windows/Linux physical RAM telemetry fails the cell. Server samples have strictly increasing sequence identifiers and independently verified automatic capacity (including reliable listener limit); stale or missing responses fail instead of inflating resource observations. Large Windows cells wait a bounded time for dynamic source-port headroom without changing OS settings. Reserve a distinct closure-probe source before the workload and require actual refusal after server exit; a failed cell is not automatically replayed. Retained RSS alone does not demonstrate a leak; this is a local synthetic echo workload, not a proof of long-running production stability or cross-host capacity.

Each invocation writes to a new `benchmarks/target/live/run-*/` directory. Inspect `receipt.json`, individual `cell.json` files (under `round-NN/` for repeated runs), server/client logs, and `os-samples.json` / `host-memory-samples.json`. A failing or incomplete cell returns nonzero and preserves its observed evidence. No automatic multi-hour run or new CI job is enabled; retain the normal benchmark CI profiles. The current live-client suite covers reliable echo, exact acknowledgement and drain; Datagram, recovery churn, room fanout, explicit saturation/fault workloads and cross-host testing remain separate workloads, not implied by a passing echo cell.


## Maintaining benchmarks

Update this guide and the catalogue whenever a workload changes. Retain tests of current public contracts, actual providers and runtime behavior; do not introduce independent implementations of framework features into the benchmark fixtures. Compare only identical workloads, hardware and JVM settings. For production capacity, measure representative application logic, persistence, visibility, latency, CPU, memory, garbage collection and multi-host behavior.

> Happy coding !

## Verified current candidate results

See the [current Core verification table](../README.md#foundation-candidate-verification-current-module-layout) and [final audited evidence](results/foundation-audited-verified-2027-01-02.json). The final exact candidate passed 4-client smoke and 64-client, 20 Hz, 20-second Stream and Message workloads with zero unreconciled requests. The [earlier frozen Foundation candidate](results/foundation-verified-2027-01-02.json) passed the 10,000-client 64-character proof workloads at 1 Hz for 30 seconds, five minutes and 30 minutes per reliable transport. The long workloads were not repeated against the audited rebuild. The current headless suite passed:

| Catalogue | Executions |
| --- | ---: |
| Transport | 426 |
| Reconnection | 168 |
| Rollout | 264 |
| Fault injection | 222 |
| Scheduler | 36 |
| Foundation | 8 extended workloads |
| Runtime/headless | 61 tests |

Foundation extended measurements (one synthetic JVM):

| Workload | Operations | Operations/s |
| --- | ---: | ---: |
| Serialization / Zero round trip | 100,000 | 773,929 |
| Serialization / MessagePack round trip | 100,000 | 556,468 |
| Snapshots / Detached Zero reads | 100,000 | 3,816,459 |
| Snapshots / Immutable generic copy | 100,000 | 1,707,093 |
| Concurrency / Builder borrow and repay | 100,000 | 3,525,347 |
| Concurrency / Worker task execution | 100,000 | 1,389,477 |
| Scheduler / Create and cancel | 1,000 | 104,875 |
| Startup discovery / Class discovery | 1,000 | 1,541 |

Runtime microbenchmark: packet creation 7.180 ns/op (64 bytes/op), FIFO 26.043 ns/op (48 bytes/op), inline dispatch 1.796 ns/op (0 bytes/op). These are synthetic single-fork observations, not production throughput.

## Foundation catalogue

Quick runs the eight Foundation workloads once (10,000 sequential operations, 100 lifecycle/discovery operations). Extended selects 100,000 sequential operations and 1,000 lifecycle/discovery operations, with 1,000 warmup iterations for the four measure-based workloads in both profiles. Pool, worker, scheduler and discovery workloads use their own lifecycle timing. The suite validates Zero and MessagePack round trips, detached Zero reads, immutable generic copies, builder borrow/repay, bounded worker execution, task creation/cancellation and class discovery. Its operation counts and measured times are reported separately from Core regression-test executions. No extra server, database or production-capacity claim.

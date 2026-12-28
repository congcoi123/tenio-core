# TenIO 2.0.0 benchmarks

Reproducible, headless framework workloads. Everything in this directory is
test-only: no benchmark JAR is published. The Maven
runtime module includes these Java test sources, so moving them here does not
remove the regression tests from `mvn test`.

## Requirements and commands

Install a Java 21 JDK and Python 3.10 or later. Set `JAVA_HOME` (or put Java
on PATH). On Unix, Bash and Python 3 are required. No external server,
database, Maven repository or game client is needed for the default run.
The optional runtime mode additionally requires Maven and the project's
normal test dependencies.

Run from the repository root:

| Profile | Windows CMD | Linux/macOS |
| --- | --- | --- |
| Quick (default) | `benchmarks\run.cmd` | `./benchmarks/run.sh` |
| Extended | `benchmarks\run.cmd --runs 10 --scheduler-runs 100 --runtime` | `./benchmarks/run.sh --runs 10 --scheduler-runs 100 --runtime` |

| Option | Default | Meaning |
| --- | --- | --- |
| `--runs N` | 3 | Local rollout repetitions (1–100) |
| `--scheduler-runs N` | 20 | Retry scheduler repetitions (1–100) |
| `--runtime` | off | Also run the Maven headless suites and two runtime harnesses |
| `--maven PATH` | mvn.cmd / mvn | Select the Maven executable |

The quick profile executes 43 × 3 + 4 × 20 + 6 × 100 = **809 scenario
executions**. The extended command above executes 1,430 such scenarios plus
the Maven tests and runtime harnesses. The scenario counts describe the workload;
version-specific acceptance belongs in the corresponding verification receipt. These are check counts, not players or
packets per second. The scenarios finish when their assertions complete;
the quick profile is not a fixed-duration soak test. Larger repetition
counts exercise the same finite workloads more often, rather than increasing
the simultaneous peer limit. Runtime mode runs Maven `clean test` (rebuilds
test outputs), does not install or publish, and requires appropriate
dependency resolution. Keep other builds and traffic off the same fixture.

## Workloads and acceptance criteria

All Java entry points are under [src/test/java](src/test/java), and the main
orchestrator is [run-benchmarks.py](run-benchmarks.py).

### Local rollout (loopback networking)

The existing UDP bind/rebind case also runs the independent NIO receive/dispatch lifecycle: inactive bind, four-channel group, oversize rejection, exact reply, slow-consumer queue saturation, recovery and release.

[StagedRolloutScenarios](src/test/java/com/tenio/core/transport/staging/StagedRolloutScenarios.java)
runs 43 scenarios per repetition, including bounded ordered writers, admission
and retirement, identity replacement, connection cleanup, slow/failing
application setup, drain deadlines, endpoint conflicts, packet boundaries,
recovery and local JVM switchback. Companion scenarios include
[StagedDrainScenarios](src/test/java/com/tenio/core/transport/staging/StagedDrainScenarios.java),
[LocalStagingPilotScenarios](src/test/java/com/tenio/core/transport/staging/LocalStagingPilotScenarios.java),
[LocalPilotProcessScenarios](src/test/java/com/tenio/core/transport/staging/LocalPilotProcessScenarios.java),
[LocalPilotRecoveryScenarios](src/test/java/com/tenio/core/transport/staging/LocalPilotRecoveryScenarios.java)
and [StagedRetirementScenarios](src/test/java/com/tenio/core/transport/staging/StagedRetirementScenarios.java).

| Per repetition | Expected workload/evidence |
| --- | --- |
| Pilot round trips | 4 peers, 96 exchanges, ordered p50 ≤ p95 ≤ maximum |
| Capacity | 8 peers, 513 verified echoes / 8,208 bytes, 1 intended capacity rejection, 9 retirements |
| Configured capacity | 16 peers, 513 verified echoes / 8,208 bytes, 1 intended capacity rejection, 17 retirements |
| Mixed TCP/UDP | 200 TCP and 201 UDP echoes, independently reconciled |
| Recovery | Sequential waves retire and reuse capacity |
| Switchback | Successful replacement/switchback across local JVMs |

Each scenario must complete its assertions; the runner also rejects missing,
duplicate or inconsistent summaries, incorrect echo/rejection/retirement
counts, missing recovery/switchback markers, and inconsistent timing samples.
The intentional capacity rejection is expected behavior, not a dropped
accepted request. See [run-staged-rollout.py](run-staged-rollout.py) for the
evidence parser and separate runner.

### Retry scheduler concurrency

[RetrySchedulerShutdownSmoke](src/test/java/com/tenio/core/transport/channel/RetrySchedulerShutdownSmoke.java)
executes four cases per repetition: bounded signals and shutdown, concurrent
callbacks joining shutdown, a callback joining externally owned shutdown,
and retirement waiting for an active callback. Pass means the assertions
and exactly one completion marker succeed each time. This is a concurrency
and lifecycle check, not a scheduler latency microbenchmark.

### Injected provider boundaries

[StagingProviderBoundaryScenarios](src/test/java/com/tenio/core/transport/staging/StagingProviderBoundaryScenarios.java)
executes six synthetic SPI contracts 100 times: reject missing bidirectional
streams, unexpected bound address, missing drain support, and non-loopback
peers; dispatch and drain through the SPI; and wait for cleanup even after a
failed drain. The required pass marker confirms all 600 checks. This includes
fault injection but does not measure real network throughput.

### Full-runtime headless tests (`--runtime`)

The Maven test classpath runs three current-runtime suites and three historical Zero comparison suites:

| Suite | Coverage |
| --- | --- |
| ConfiguredTransportLauncherTest | Child-JVM TCP, UDP, WebSocket and HTTP, primary/companion NIO, independent Stream, Message and Datagram SPI providers, unified Stream/Message address-policy refusal with capacity reuse, fragmented binary WebSocket messages with interleaved ping/pong and protocol rejection, retired selector rejection, real connections, replacement, retained room membership during cross-transport recovery and configured listener isolation |
| ApplicationLauncherProfilesTest | Standalone launcher profile/component selection |
| ModuleBoundaryTest | Contract/module isolation, classpath boundaries and reliable/datagram dispatch API separation |
| SocketReaderWriterRetryLoopbackIntegrationTest | Reader/writer and retry loopback behavior |
| SocketWriterHandlerLoopbackIntegrationTest | Writer handler loopback behavior |
| ZeroWriterWorkerLoopbackIntegrationTest | Historical, test-only Zero writer loopback comparison (not the packaged engine) |

The runner requires a unique Surefire XML report for every requested suite;
each must execute tests with zero failures, errors or skips. There is no
fixed total test count in this public benchmark: suite membership and
actual executed counts are recorded in the receipt. Standard `mvn test`
continues compiling the benchmark Java sources and executing the JUnit
regression tests. The packaged standalone gate is separate: it uses the
exact seven built JARs and checks their class origins and fourteen standalone
cases using [PackagedStandaloneGate](src/test/java/com/tenio/core/PackagedStandaloneGate.java).
The standard regression suite also tests exact outbound endpoint ownership,
ambiguous-owner rejection, stale generation fencing and capability-based
response selection. The packet queue verifies that identical replacement keys cannot coalesce across STREAM, MESSAGE and DATAGRAM kinds. The packaged gate checks that retired protocol metadata and active Stream class names have no compatibility aliases. These are correctness tests, not extra quick-scenario counts.

Packaged named-startup acceptance also verifies canonical Connection queue labels and the absence of synthetic historical provider scalars. The independent Datagram canary uses a different receive limit from the peer's stream buffer, proving provider-owned sizing.

A multi-Stream child-JVM case verifies two named NIO endpoints, different connection caps, exact responses, second-port collision rollback, owner preservation and fresh rebind; the Stream admission test checks that pre-ready peers never spend a route slot. A scoped Datagram case uses two same-provider Stream listeners with unequal buffers, a companion naming the second, wrong listener and wrong peer rejection, larger valid packets, retirement and fresh login. A shared-companion topology proof exercises three named Streams, two Datagrams and two Messages, with wrong-bound Datagram rejection and exact-port teardown. The named Stream bind-collision scenario verifies existing-owner preservation, rollback of Message/Datagram/HTTP listeners and a successful exact-port rebind using real client traffic. All real launcher fixtures use named transports. HistoricalSelection and HistoricalCapacity preserve the old parser and limits for isolated benchmark comparisons only. The historical Zero implementation is excluded from all production JARs.

The retired Zero native socket adapter and selector registration are retained exclusively in test sources. Its test-only index uses the current connection manager’s physical IDs; both historical and current routes use the same StreamIngress framing. The packaged gate rejects the historical socket context, handler and utility and concrete native I/O references in runtime. This is a correctness comparison, not a paired throughput claim.

A successful runtime benchmark from source is not proof of packaged artifact
origin or external application acceptance.

### External stream-provider acceptance

The launcher suite independently compiles the small [probe provider sources](src/provider-canary/java/example/tenio/canary/)
against only the JDK and transport SPI. It creates a separate JAR with schema
and provider service registrations, then adds it to an otherwise unchanged
launcher classpath. The unknown ID `external-stream-probe` and its own
`receive-chunk` property must be discovered and passed to the provider.
Two real child-JVM starts on the same loopback port perform login, Player
request/reply, orderly shutdown and rebind. Missing JAR, invalid option
and duplicate provider identity must fail before accepting clients.

The seventh packaged standalone check runs this same test against seven
exact reactor JARs; it compares all their SHA-256 values before and after the
external JAR is built and exercised. The fixture is independent, test-only,
and deliberately restricted to single-stream loopback sockets. This proves
provider extensibility for reliable byte streams, not arbitrary future
multiplexed or message-oriented transports.

### External connectionless-provider acceptance

The same SPI-only test JAR also registers external-datagram-probe and its
receive-ceiling setting. The eighth packaged check binds this provider as a
companion to the normal NIO stream, then authenticates a real Player, exchanges
UDP packets, rejects a forged source and retired convey, and stops/rebinds
the identical endpoint. Missing schema, invalid receive bounds and a duplicate
factory must fail without binding either listener. The test freezes the seven
host JAR hashes before/after. This is connectionless companion acceptance,
not proof of native datagrams multiplexed inside a future transport.

### Historical WebSocket bridge baseline

The old runtime-owned Netty bridge and its six implementation types and related
unit/integration fixtures reside under
[benchmark test sources](src/test/java/com/tenio/core/network/netty/). They are
not packaged or selectable by runtime configuration. The two unused service
lifecycle adapters are likewise test-only under
[legacy adapter fixtures](src/test/java/com/tenio/core/transport/legacy/). Ordinary Maven regression
tests retain the historical behavior checks; the current-runtime launcher test
verifies the actual provider implementation using complete and fragmented binary
messages, interleaved ping/pong, empty/text rejection and real recovery. The
artifact gate rejects the retired bridge in production sources and JARs.
The quick suite and catalogued extended runtime benchmark do not add a separate
historical WebSocket throughput claim. The retired WebSocket fixture uses its own test-only native connection lookup and outbound channel resolver. Current runtime tests verify the provider facade, not a native Netty channel API.

### Historical Zero engine baseline (`--runtime`)

Zero was the original selector-driven TenIO socket engine, with separate
acceptor, shared reader and writer workers, queued connection tickets,
partial-write remainder tracking and writable readiness retries. In the
current framework, NIO owns TCP and independent UDP I/O. The 19 retired
Zero source types are retained only under
[`benchmarks/src/test/java/com/tenio/core/network/zero/`](src/test/java/com/tenio/core/network/zero/)
as historical correctness/comparison fixtures. They are **not shipped in
any production JAR**, cannot be selected in XML, and cannot be started
by the runtime. Shared packet policies and application handlers are not
the retired engine. Historical backlog warnings retain the old depth threshold
and 30-second reminder in test-only fixtures; they are not configurable in production.

Run alongside current-runtime checks (Java 21 and Maven required):

- Windows: `benchmarks\run.cmd --runtime`
- Linux/macOS: `./benchmarks/run.sh --runtime`

The ordinary quick suite does not execute Zero. Runtime mode runs these
three disposable loopback suites (nine test methods in this baseline):

| Historical fixture | Workload | Required evidence |
| --- | --- | --- |
| [SocketReaderWriterRetryLoopbackIntegrationTest](src/test/java/com/tenio/core/network/zero/engine/reader/SocketReaderWriterRetryLoopbackIntegrationTest.java) | One reader/writer retry path; 2 MiB payload, requested 1 KiB send buffer, 20-second test deadline | Real writable readiness retries the pending packet and delivers exact bytes. |
| [SocketWriterHandlerLoopbackIntegrationTest](src/test/java/com/tenio/core/network/zero/engine/writer/implement/SocketWriterHandlerLoopbackIntegrationTest.java) | Four cases; 2–4 MiB payloads with small send buffers | Preserve remainder and ordering, count actual writes, no false delivery on remote close, close only after the final fragment. |
| [ZeroWriterWorkerLoopbackIntegrationTest](src/test/java/com/tenio/core/network/zero/engine/implement/ZeroWriterWorkerLoopbackIntegrationTest.java) | Four cases; 4 MiB partial write, one/three-worker and concurrent shutdown cases | Ticket consumption, pending writable retries fenced during shutdown, in-flight callbacks complete before retirement. |

The extended report distinguishes `historicalZeroTests` and
`currentRuntimeTests` in the Runtime/headless catalogue and JSON receipt.
Omitting runtime mode means these counts are unexecuted, not a pass.
`mvn test` also runs the other historical unit/regression fixtures and
the `TcpWriterParityHarnessTest` wire-order comparison. The exact
packaged-standalone gate verifies absence of the retired classes.

These workloads establish historical correctness and reproducibility.
They are **not** an apples-to-apples throughput or latency benchmark.
A future paired Zero/NIO performance run must use identical payloads,
connection counts, admission pacing, warm-up, duration and JVM/OS
settings; report throughput, tail latency, errors, bytes and resource
usage separately rather than comparing unrelated checks.

### Disabled-feature microbenchmark (`--runtime`)

[DisabledFeatureBenchmark](src/test/java/com/tenio/core/benchmark/DisabledFeatureBenchmark.java)
uses one JVM fork with a fixed 256 MiB heap. For each of packet creation,
FIFO enqueue/peek/dequeue, and inline command dispatch, it runs four warm-up
rounds and seven measured rounds of two million operations each. It reports
median nanoseconds per operation and bytes allocated per operation on the
benchmark thread. No command-dispatch or performance-export worker may
exist with those features disabled. The runner requires one valid numeric measurement for each of the three
paths and the disabled-worker completion marker. No absolute ns/op or bytes/op threshold is used by this runner;
compare identical JDK/heap/hardware/workloads across several fresh forks.
Run the extended profile above to reproduce the measurements.

### Headless performance dashboard (`--runtime`)

[PanelSmoke](src/test/java/com/tenio/core/admin/PanelSmoke.java) loads the
performance archive off the event-dispatch thread and renders a diagnostic
PNG without opening a desktop window. The runner requires its completion
message and a nonempty `performance-panel.png`. It verifies rendering and
archive loading, not interactive visual quality or frame rate.

### Additional targeted checks

- `python benchmarks/run-staged-rollout.py --runs 3 --receipt rollout.json`
  runs rollout only; the receipt must be a new path.
- `python benchmarks/run-transport-contracts.py --jars <directory> --runs 3`
  independently compiles and repeats the focused contract cases, using the
  existing JUnit and Mockito test JARs required by that script.
- `python -m unittest discover -s benchmarks/tests` verifies the runner and
  supporting public checks. These are tooling tests, not pressure-test
  measurements.
- The standalone smoke shell script
  [run-retry-scheduler-smoke.sh](run-retry-scheduler-smoke.sh) is available
  separately; the cross-platform main runner already includes its Java cases.

## Metrics, output and troubleshooting

The pretty-printed summary and receipt separate six catalogues by purpose.
Each of the 43 rollout cases emits a named completion marker with exactly one
primary category. The runner requires every known marker once per completed
run and rejects unknown, missing, duplicated or misclassified cases.

| Catalogue | Quick default cases | What it verifies |
| --- | ---: | --- |
| Transport | 27 | 9 × 3: connections, ordering, queue/capacity, TCP and UDP delivery |
| Reconnection | 15 | 5 × 3: Player retention, replacement, stale close/write handling, reuse |
| Rollout | 33 | 11 × 3: starting/stopping, listener configuration, replacement, local JVM switchback |
| Fault injection | 654 | 18 × 3 rollout failure cases plus 6 × 100 injected provider contracts |
| Scheduler | 80 | 4 × 20: bounded retry signals, callback concurrency and retirement |
| Runtime/headless | skipped | Three current-runtime and three historical Zero suites, disabled-path benchmark and dashboard with --runtime |

Total: **809 distinct scenario executions**, not a sum of overlapping
labels. Extended scenario total is 1,430; actual Maven JUnit counts and
microbenchmark metrics are separate. A failed/incomplete workload never
becomes a passing catalogue; unverified categories are printed explicitly.

Example quick output (timing values vary by run):

```text
BENCHMARK CATALOGUE     RESULT          EVIDENCE
Transport               PASSED          27/27 cases
  Pilot RTT: median run p50 ... ms; p95 ... ms; max ... ms
  Mixed transport: 600 TCP / 603 UDP verified echoes across complete runs
  Capacity: 8 peers, 513 echoes, 8208 bytes; 1 intended rejection, 9 retirements (last run)
  Capacity: 16 peers, 513 echoes, 8208 bytes; 1 intended rejection, 17 retirements (last run)
Reconnection            PASSED          15/15 cases
Rollout                 PASSED          33/33 cases
Fault injection         PASSED          654/654 cases
  Injected provider contracts: 600/600
Scheduler               PASSED          80/80 cases
Runtime/headless        SKIPPED         Enable --runtime
Unique quick-scenario executions: 809/809 (runtime tests and microbenchmarks reported separately)
```

The receipt retains raw workload evidence in `checks`, per-run
`caseCounts`, and the six structured `catalogues`, plus
`quickScenarioExecutions` totals. An incomplete rollout group is not
counted as verified even if some individual markers appear in its raw log.

| Metric / evidence | Interpretation |
| --- | --- |
| Pilot RTT p50 / p95 | Median across run-level observed percentiles, converted from ns to ms, not a pooled percentile or server tick time |
| Pilot RTT maximum | Maximum round-trip sample across rollout repetitions, in ms |
| Capacity callback p99 upper / maximum | Histogram upper bound and observed maximum callback time, in ns, per repetition; not RTT |
| Echoes / bytes | Reconciled traffic totals; not a sustained throughput measurement |
| Rejections / retirements | Expected capacity rejection and cleanup accounting; scenario assertions detect unexpected failures |
| ns/op / bytes/op | Median of seven rounds for an isolated operation; not whole-server latency or memory footprint |
| Runtime tests | Executed, failed, errored and skipped counts per requested suite |
| elapsedSeconds | Total wall-clock time of the selected benchmark invocation |
| sourceBefore / sourceAfter | File count and SHA-256 source fingerprint; must match on successful completion |
| productionCapacityVerified | Always false for this single-machine benchmark |

The runner returns exit code 0 only for a complete successful selected run.
A failure returns nonzero and preserves the completed check entries and error
in `receipt.json`. Results are placed under a new, ignored
`benchmarks/target/results/<run-id>/` directory, never overwritten:

- `receipt.json`, `java-version.log`, `compile.log`, `rollout-*.log`,
  `scheduler-*.log`, `provider-boundaries.log`.
- Runtime mode additionally creates `runtime-maven.log`,
  `disabled-feature.log`, `panel.log` and `performance-panel.png` on success.

For failures, inspect the receipt first, then the named raw log. Confirm Java
21, compatible Maven dependencies for runtime mode, and free loopback ports;
do not change capacity or correctness assertions merely to produce a pass.
Compile, process and CI timeouts bound the runs; these are correctness
watchdogs, not performance service-level objectives.

## GitHub Actions

The [Benchmarks workflow](../.github/workflows/benchmarks.yml) is public and
does not depend on private tooling. Pull requests targeting develop or master
and pushes to either branch run the quick profile on Windows and Ubuntu
(15-minute job time limit). Pushes to those branches, including merges, also
run the extended profile on Ubuntu (45-minute limit). No nightly or manual
workflow triggers are configured. Maven verification runs on PRs; the push
Maven workflow verifies and generates coverage, uploading it when the Coveralls
secret is configured. This avoids duplicate full Maven builds.

In GitHub Actions, open a Benchmarks run and download the results artifacts:
`quick-benchmark-ubuntu-latest` / `quick-benchmark-windows-latest`
(14-day retention), or `extended-benchmark-linux` (30 days). Artifact
upload is attempted even when the workload fails. Correctness failures fail
the job; shared-runner latency and throughput observations are informational,
not machine-independent performance limits. Hosted run results are separate
from local results; check the actual workflow run when drawing conclusions.

## Recorded results and limits

- The Windows 2.0.0 quick verification passed all 809 scenarios. The run
  did not request Maven runtime mode.
- The seven-module checkout on 24 December 2026 passed all 809 quick
  scenarios without runtime/headless mode.
- The local run on 23 December 2026 passed 129 rollout checks, 80 scheduler
  checks and 600 injected-provider checks. The host was also running an
  independent checkout test.
- The disabled-feature timing comparison and separate application workload
  are historical. The runner writes current machine-readable receipts under
  `benchmarks/target/results/`.

These are finite, single-machine workloads. The staging echo figures are not
the maximum number of real players a production JVM can handle. The
microbenchmark measures individual operations, not network throughput. The
external application numbers were observed before the module split and must
not be treated as acceptance for the new modular build. Measure realistic
game logic, visibility, persistence, combat, latency, GC and multi-host
deployment separately before making a capacity claim.

## Maintaining the benchmark suite

When adding or changing a benchmark, update this guide with its entry point,
commands, actual workload, metrics, pass/fail criteria, and scope. Store dated
measured results with their machine-readable receipts and retain them locally
where available. Keep the root project README concise. Do not publish a
capacity claim based only on the synthetic workload, a local development
fixture, or evidence from a different artifact.


The packaged acceptance now adds a controlled blocked authentication with a
live-task cap of one (virtual admission, second connection rejected without
queuing, slot reused), plus real Player message proofs for the event-only and
annotated command modes. Both modes must execute two inputs in order exactly
once on the shared virtual execution service; the other route must not run.
Historical processor tests accompany the Zero baseline. Performance claims
still require a comparable measured workload, not thread-count extrapolation.

## Cluster process workload

Run the reactor tests and package first. Execute `python benchmarks/run-cluster.py --java PATH_TO_JAVA`
from the repository root. This launches packaged peers with disposable TLS credentials and reports
preflight, peer messaging, bounded admission, snapshot demand and restart checks.
The final workload sends 24 consecutive requests at capacity one after peer restart,
requiring an exact successful reply for each request. Use `--exchanges 128` for a
longer run (accepted range 24–1024); there are no retries or skipped failures.
The default release gate continues to require exactly 24 exchanges.

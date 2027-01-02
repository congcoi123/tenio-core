# TenIO validation

## Windows source verification

Run the clean Windows JDK 21 release gate against the current sources. The gate checks the full and focused suites, Checkstyle, JavaDocs, module artifacts and licenses, packaged standalone and Cluster acceptance. Benchmark results are separately reported by the [benchmark runner](../benchmarks/README.md).

All four host adapters were built at an earlier framework checkpoint. Spring
Boot passed six tests, Micronaut passed two and Vert.x passed one. Quarkus
coverage was compilation, JavaDocs and packaging. Repeat acceptance using
the exact release artifacts. Publication is separate.

## Build and test

Use Java 21 and Maven. From the root of the repository, run:

```sh
mvn clean verify checkstyle:check
```

This builds the parent and all nine JAR modules, runs the test suite, checks
production and test source style, and produces main, source and JavaDoc JARs.
The production MagicNumber check rejects unexplained numeric policy literals.
Named scalar constants have JavaDocs and shared fixture wait bounds are
named; inline test data and independently specified expected results remain
readable. See the [Java conventions](../CONTRIBUTING.md#java-conventions).

Foundation owns its utility/codec tests and 80% line coverage verification. The runtime module contains the shared integration tests, including compilation
of the published Java examples. No additional local scripts are required for
the Maven build. Normal verification does not sign, install or publish artifacts.

| Area | Coverage |
| --- | --- |
| Modules | Independent compilation of transport and Player-incarnation components; class origins; dependency and physical ownership separation. |
| Networking | TCP, UDP, WebSocket and HTTP startup; packet framing, shared Stream/Message outbound queue limits, policy/expiry/replacement, FIFO completion, final-write and failure retirement, exact outbound ownership, native Stream bridge absence, provider-neutral transport kind and coalescing, named startup isolation, provider-owned option/receive bounds, canonical connection queue settings, multiple named Stream, Message and Datagram listeners and per-listener capacity, shared Stream/Message OR and isolated Datagram ownership, Message-only companion startup, cross-kind replacement and per-connection companion advertisement, pre-ready admission fencing, collision rollback and clean rebind, transport lifecycle and shutdown. |
| Player lifecycle | Authentication, typed admission saturation and warning suppression, replacement, cross-transport recovery, token rotation, bounded replay, stale generation fencing, primary Stream/Message receive timeout and termination. |
| Commands | Event/command routing, rate limits, shared FIFO mailboxes, rejection notifications without disconnect, bounded concurrency and cancellation. |
| Rooms | Membership, discovery, typed replication, audience visibility and revisioned updates. |
| Operations | Configuration overrides, metrics, monitoring, history and bounded performance archive export. |
| Standalone | Separate JVMs launched through the application entry point; mixed transports, recovery and profile selection. |

### Module boundary checks

The current reactor keeps physical provider implementations in their own
leaf packages: SPI contracts in transport-spi, NIO in transport-nio, Netty
in transport-websocket, and the Jetty container in tenio-http. Runtime
composes these providers and owns the application codec and admission.
The source and artifact gates reject misplaced provider classes, duplicate
types, unexpected leaf dependencies, and concrete provider/native network
channel references in shared modules. The Maven module boundary test also
checks production identifiers, diagnostics and JavaDocs for provider-neutral
transport vocabulary, so the public CI enforces the same rule. Benchmarks exercise the current provider APIs and actual outbound rejection warning gates.
The API owns Packet, ConnectionAdmission, ConnectionRefusal and the unified establishment and packet-write events.
The launcher tests cover simultaneous named listeners, disabling a companion, exact capacity,
occupied HTTP and transport ports, fresh-process switchback and authenticated recovery.

## Application integration

Use the [installation guide](../README.md#installation) to build the runtime
in an isolated Maven repository. The embedded adapters are documented in
[integrations](../README.md#framework-integrations). Test the actual server and
client with the application codec, authentication, deployment configuration and
gameplay. Core Player recovery is process-local; it does not restore durable
game state after a process restart.

The optional adapters are separate Maven builds. On Windows, run from the Core
checkout with Java 21 and point both Core and the adapters at the same isolated
Maven repository outside the checkout. The module boundary tests exclude
checkout-local dependencies. The Core installation runs its tests and generates the API and
test JavaDocs. Each adapter compiles and packages against the installed runtime.

```powershell
$verificationRepo = Join-Path ([System.IO.Path]::GetTempPath()) ('tenio-adapters-' + [guid]::NewGuid())
$verificationOptions = @("-Dmaven.repo.local=$verificationRepo", '-Dmaven.javadoc.failOnWarnings=true')
mvn.cmd @verificationOptions install
if ($LASTEXITCODE -ne 0) { throw 'Core verification and installation failed' }
foreach ($adapter in 'spring-boot', 'micronaut', 'quarkus', 'vertx') {
    mvn.cmd @verificationOptions '-Dgpg.skip=true' -f "integrations/$adapter/pom.xml" clean verify
    if ($LASTEXITCODE -ne 0) { throw "Adapter verification failed for $adapter" }
}
```

The Spring Boot, Micronaut and Vert.x suites exercise embedded lifecycle in their
respective hosts. The Quarkus module has no automated runtime suite, so its
verification covers compilation, JavaDocs and packaging.

## Performance

The [benchmark catalog](../benchmarks/README.md#workloads-and-acceptance-criteria)
includes the disabled-feature microbenchmark and the commands for reproducing
it. Its synthetic results describe individual operations.
Measure the actual workload, memory, CPU, garbage collection, queue pressure
and recovery behavior before deploying a game server.

### Primary Stream acceptance
Verify the named `nio-tcp` normal-port launcher, authenticated UDP, WebSocket,
Player recovery and standalone packaging. Repeat with Ashihara's normal TCP
listener, desktop movement, reconnect, border crossing and pressure tests.
The NIO path supports the exclusive default and validated multi-channel topology.

Verify the primary NIO UDP group through the independent NIO module with two independent readers, two channels
per reader, two authenticated peers, forged routing ID rejection, occupied port
rejection and cleanup. The single-channel default must remain exclusive.
Multiple channels do not guarantee balanced receive load on every OS.

### Reconnection walkthroughs

The [reconnection guide](reconnection.md#run-both-real-local-examples) includes two executable
local examples covering application-managed and token-based recovery, using the current
reactor classpath and real loopback Message connections. They assert retained Player identity,
rejection of invalid credentials, active replacement and token rotation/reuse rejection. They
complement, rather than replace, the reactor and packaged standalone verification.

### Independent provider acceptance
The packaged gate runs separate reliable Stream, reliable Message and connectionless
Datagram provider canaries compiled against the SPI only. Verify real authenticated traffic,
unknown provider options, missing and duplicate provider rejection, shutdown
and exact rebind. Keep the eight non-Cluster host artifact hashes unchanged during the
checks. Application acceptance in Ashihara remains separate.

### Connection contract verification

Connection contract verification includes the exact reliable subtype, immutable Datagram peer,
optional association results, refusal, retirement and Stream/Message recovery without wire changes.
See [transport contracts and examples](transports/README.md).

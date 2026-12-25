# Framework validation

## Build and test

Use Java 21 and Maven. From the root of the repository, run:

```sh
mvn clean verify checkstyle:check
```

This builds the parent and all seven JAR modules, runs the test suite, checks
production and test source style, and produces main, source and JavaDoc JARs.
The runtime module contains the shared integration tests, including compilation
of the published Java examples. No additional local scripts are required for
the Maven build. Normal verification does not sign, install or publish artifacts.

| Area | Coverage |
| --- | --- |
| Modules | Independent compilation of transport and session components; class origins; logical/physical API separation. |
| Networking | TCP, UDP, WebSocket and HTTP startup; packet framing, ordering, queue limits, transport lifecycle and shutdown. |
| Sessions | Authentication, replacement, cross-transport recovery, token rotation, bounded replay, stale generation fencing and termination. |
| Commands | Event/command routing, rate limits, FIFO mailboxes, bounded concurrency and cancellation. |
| Rooms | Membership, discovery, typed replication, audience visibility and revisioned updates. |
| Operations | Configuration overrides, metrics, monitoring, history and bounded performance archive export. |
| Standalone | Separate JVMs launched through the application entry point; mixed transports, recovery and profile selection. |

## Application integration

Use the [installation guide](../README.md#installation) to build the runtime
in an isolated Maven repository. The embedded adapters are documented in
[integrations](../README.md#framework-integrations). Test the actual server and
client with the application codec, authentication, deployment configuration and
gameplay. Core session recovery is process-local; it does not restore durable
game state after a process restart.

## Performance

The [disabled-feature benchmark](../benchmarks/results/disabled-results.md) describes a
historical synthetic comparison and provides instructions for running the
benchmark again. It does not establish production throughput or latency.
Measure the actual workload, memory, CPU, garbage collection, queue pressure
and recovery behavior before deploying a game server.

### Primary TCP transition
Verify the named `nio-tcp` normal-port launcher, authenticated UDP, WebSocket,
session recovery and standalone packaging. Repeat with Ashihara's normal TCP
listener, desktop movement, reconnect, border crossing and pressure tests.
The former Zero engine is retained only in benchmark source. The current NIO
path supports the exclusive default and validated multi-channel topology.

Verify the primary NIO UDP group through the independent NIO module with two independent readers, two channels
per reader, two authenticated peers, forged convey rejection, occupied port
rejection and cleanup. The single-channel default must remain exclusive.
Multiple channels do not guarantee balanced receive load on every OS.

### Independent provider acceptance
The packaged gate runs separate reliable-stream and connectionless provider
canaries compiled against the SPI only. Verify real authenticated traffic,
unknown provider options, missing and duplicate provider rejection, shutdown
and exact rebind. Keep the seven host artifact hashes unchanged during both
checks. Application acceptance in Ashihara remains separate.

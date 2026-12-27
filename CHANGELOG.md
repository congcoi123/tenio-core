# CHANGELOG

## Unreleased (2.0.0)

- Name Player execution lanes and recovery after the authenticated participant. Name physical close events, Datagram results, and operator inspection after the Connection. Keep the existing identity and ownership behavior.

### Architecture and API
- Give default and custom rooms ownership of membership, roles and slots. Remove the membership injection API. Preserve Player registration and recovery state across room operations.
- Add the optional Cluster module with authenticated peer requests and demand-driven snapshots.
- Require named game listeners. Retire raw socket XML, manual pilot startup, fixed protocol slots and the global UDP port. Migrate launcher coverage to named topologies.
- Verify the HTTP bind at the configured server address before readiness. Enforce player capacity atomically and protect current owners from stale removal.
- Consolidate the public authenticated lifecycle into Player. Preserve the exact incarnation and physical binding generation for recovery and stale-work fencing.
- Replace protocol-named UDP response methods with `DeliveryRoute` (reliable, prefer Datagram, Datagram only), independent of queued-message delivery options. Document object lifecycles and continuity in the dedicated lifecycle guide.
- Resolve reliable and datagram delivery through exact physical endpoint ownership. Retain endpoint framing, queue and write completion semantics; reject ambiguous ownership and skip unavailable paths without retry.
- Unify Stream and Message address-policy rejections in `EventConnectionRefused`, exposing immutable ConnectionRefusal metadata before player admission. Keep the datagram companion-access validation contract separate.
- Remove native Netty channel ownership from runtime connection management and retire the WebSocket-specific refusal event. Reliable Message connections use the provider facade, including address admission, physical close and refusal reporting. Keep historical native fixtures test-only.
- Retire the runtime-owned WebSocket bridge. All Message listeners use the validated provider lifecycle and physical response route. Preserve the old bridge only in historical test sources; verify fragmentation, interleaved ping/pong, empty/text rejection and artifact absence.
- Discover reliable Message providers through the transport SPI; move named WebSocket TLS, frame reassembly and control frames into its provider. Process complete application messages and route final responses through the current physical connection. Add independent Message-provider and named cross-transport recovery acceptance.
- Discover reliable single-stream listener factories via the transport SPI, retain provider settings through bootstrap and register actual provider identity on physical connections. Run an isolated external-provider JAR acceptance test.
- Retire the fixed processor admission worker pool, generic request queues and priority policy from production. Bound live authentication virtual tasks; keep historical helper tests in benchmarks.
- Remove Connection-owned decoded request queues and permanent consumers; share bounded Player command/event execution and expose rejected admission metrics. Preserve ordered application input, exact owner checks and outbound delivery buffers.
- Move the remaining generic Zero-named ingress/Datagram packages to neutral runtime packages; move public refusal and packet-write event contracts to API without a provider facade dependency.
- Support multiple named Message and Datagram listeners and explicit OR Stream dependencies with one companion per Stream. Use the strictest provider-owned receive bound across eligible peers, exact physical owner routing and gated topology activation. Simplify the recommended names to game, motion and web.
- Scope a Datagram companion to its exact named Stream listener, including same-provider multi-Stream configurations. Fence wrong-scope, stale and wrong-peer associations; advertise the available companion through `ServerApi.getDatagramPort(Connection)` rather than a global UDP port. Add a transport relationship guide and packaged acceptance.
- Support multiple named Stream listeners, including repeated instances of the same provider on distinct ports. Retain independent admission caps and exact outbound owners, gate application admission until all Stream binds succeed, and remove the named Stream socket identity slot.
- Replace fixed transport metadata with provider-neutral TransportKind. Rename the active stream endpoint, framing adapter and datagram association contracts; preserve packet bytes, named provider IDs and historical test coverage. Verify exact datagram retirement.
- Retire native stream socket and selector ownership from the runtime, keeping StreamIngress application framing and historical Zero native fixtures in benchmark test sources. Verify no concrete provider or native socket references in the packaged runtime.
- Discover connectionless listener factories through SPI; carry validated options to the provider and route authenticated datagrams without exposing native socket handles to Core. Test an independently compiled companion provider.
- Moved named transport defaults, option validation and UDP companion rules into discoverable transport-module schemas. Reject missing or duplicate schemas and enabled transports without a runtime binding.
- Documented and separately reported the benchmark-only historical Zero baseline.
- Removed the Zero TCP/UDP engine from production artifacts; retained its isolated benchmark-only comparison fixtures. All normal and local test listeners use NIO; retired selector strings and fallback routes are rejected.
- Named XML uses the built-in NIO TCP, NIO UDP and WebSocket provider IDs plus HTTP; additional compatible transport providers can be discovered through SPI.
- Moved primary TCP and replacement UDP listener ownership, selector lifecycle and bounded receive dispatch into the NIO transport module. Removed the duplicate Zero UDP-only branch; runtime retains authentication, packet policy and command queues.
- Bounded independent UDP reader and channel configuration for the NIO TCP provider.
- Added named `nio-tcp` as the candidate default TCP provider, including bounded connections and authenticated UDP.
- Grouped SPI, NIO and WebSocket under the `tenio-transport` Maven parent.
- Expanded the API and services modules with transport-independent annotations, entity values, room discovery and replicated-state contracts; moved command dispatch, replication, discovery and operational history implementations into services.
- Restricted association publication and transport-accounting mutations to service/runtime ownership capabilities; public Player and Connection retain read access and explicit close.
- Replaced the Netty umbrella dependency with required WebSocket libraries and rejected deferred QUIC, HTTP/3 and WebTransport dependencies in packaged acceptance.
- Extracted Player, Room, Channel and Connection contracts into API; moved default player/room implementations into services. Native I/O state stays in runtime.
- Extracted ServerApi, response contracts, room settings/default policies, recovery contracts and provider-neutral callbacks into API; moved the default recovery authority into services. Preserve existing handshake, token and generation fencing.
- Reorganized the framework into the `tenio-core` Maven parent and seven JAR modules. Applications depend on `tenio-runtime`; the parent is not an executable artifact.
- Extracted the Netty WebSocket listener and physical connection adapter, and Jetty HTTP listener, into separate modules; existing runtime application integration remains.
- Added cross-platform benchmark CI and full first-party MIT source headers.
- Separated Player-addressed `Response` and physical `ConnectionResponse` addressing. Stale input and delayed output cannot act on a replacement connection.
- Separated Player lifecycle services, transport contracts and NIO provider into dedicated modules; stream protocol and staging orchestration are runtime packages.
- Retained the connection-replacing event for physical final-response delivery, separate from successful connection resumption.

### Networking and lifecycle
- Added named XML transport providers and a separate HTTP service section. Validates endpoint names, provider options, independent UDP topology and port conflicts; reports explicit defaults and scoped overrides.
- Unified connection-owned queue setting names across XML, runtime and configuration logging; removed old session-prefixed queue keys and obsolete allow-change-session option.
- Eliminated synthetic provider-global worker, buffer and TLS settings from named startup; each datagram provider schema resolves its own receive limit, with retired scalar keys rejected during validation.
- Preserved standalone application startup with TCP, UDP, WebSocket and HTTP; retained host lifecycle adapters for Spring Boot, Micronaut, Quarkus and Vert.x.
- Added bounded stream ingress, ordered writes, explicit cancellation and drain deadlines, admission limits and transport diagnostics.
- Improved connection replacement, recovery fencing, shutdown ordering and cleanup after disconnect.
- Fenced recovery completion/abort with Player incarnation and recovery-generation tokens; added stale-claim regression coverage.
- Kept QUIC, WebTransport and KCP outside this release.

### Build and documentation
- Restricted CI to pull requests targeting and pushes to develop/master. Maven verification runs on PRs and Maven verification plus coverage on pushes. Extended benchmarks run on pushes; no scheduled or manual workflow triggers.
- Updated module guides, JavaDocs, license notices, examples and architecture illustration.
- Added regression coverage for modular classpaths, transport recovery, connection lifecycle and standalone startup.
- Consolidated reproducible headless benchmarks in a dedicated directory with CMD and shell launchers, readable summaries and structured receipts.

## 0.0.1 2021-10-13 Feature release
**Initial release**
- NIO mechanism  
- Server configuration  
- Events handling  
- Player and Room management  
- Session management  
- TCP, UDP and WebSocket support  
- Server monitoring  
- Schedule management  

## 0.2.0 2022-04-20 Feature release
- Fulfilled java-docs for all classes
- Optimization
- Refactoring the project's structure
- Bugs fixed  

## 0.3.0 2022-10-13 Feature release
- Supported multiple UDP channels
- Allowed fetching available UDP channel by using round-robin mechanism
- Refactoring: renamed package "extension" to "handler"
- Allowed declaring the server address in configuration file
- Supported KCP transportation
- Bugs fixed

## 0.3.1 2022-10-21 Feature release
- Multiple data serialization methods supported (MsgPack)
- Added new events to handle connection refused cases
- WebSocket handling issues fixed
- Allowed showing server's uptime 
- Refactoring the project's structure
- Bugs fixed  

## 0.4.0 2022-11-20 Feature release
- Adapted annotations' management from the [tenio-common](https://github.com/congcoi123/tenio-common) module
- Introduces more annotations
- Supports self-defined commands
- Refactoring the project's structure
- Bugs fixed  

## 0.5.0 2023-08-30 Feature release
- Upgraded to JDK 17
- Upgraded dependencies 
- Allowed checking logging configuration before writing logs 
- configuration.xml file changed
- Introduced new annotations: @RestController and @RestMapping to work with Restful, @ClientCommand
- Added a new configuration value that allows limiting the player's IDLE time in case of non-deported state enabled
- Methods changed/updated/enhanced in classes ServerApi, Injector, ServerEvent
- Annotations enhanced: @Bean, @AutowiredQualifier
- Set names for all necessary threads
- Resolved the deadlock issue while writing packets
- Player and Room are now opened for custom classes
- Removed redundant constant, enum values
- Fixed test cases' issues
- Bugs fixed 

## 0.5.1 2023-09-03 Feature release
- Fixed bugs that stops the main thread 
- It allows removing optional schedule tasks (CcuReportTask, DeadlockScanTask, SystemMonitoringTask, TrafficCounterTask)

## 0.6.0 2024-10-09 Feature release
- Upgraded dependencies
- Fixed issues related to the "100% CPU"
- Reworked on Restful

## 0.6.1 2025-01-15 Bugfix release
- Upgraded dependencies
- Fixed several issues related to concurrency

## 0.6.2 2025-05-11 Feature release
- Fixed several issues related to concurrency
- Allowed dynamically declaring behaviors for packets processing with annotations

## 0.6.3 2025-06-01 Feature release
- Fixed several bugs
- Stopped supporting multiple UDP ports, instead it is using datagram channel cache to enhance performance
- New feature and events added: Channel which allows broadcasting to subscribed players

## 0.6.4 2025-07-01 Bugfix release
- Fixed several issues related to performance
- Temporarily disabled the Request Priority Mechanism, it could be enabled by checking this constant value AbstractController#REQUEST_PRIORITY_ENABLED

## 0.6.5 2025-08-01 Bugfix release
- Upgraded dependencies
- Fixed several performance issues related to Injector (Removed unused Reflections API)
- Fixed several performance issues related to Acceptor and Reader Engines

## 0.6.6 2025-09-01 Feature release
- Upgraded dependencies
- Provided several thread-safe methods to work with lists (compute methods)
- Removed unnecessary wrapper methods
- Reworked on writer, reader and acceptor handlers
- Supported Request Policy interface

## 0.6.7 2025-09-02 Feature release
- Fixed several bugs
- Supported Datagram Packet Policy interface
- Reworked on Binary Packet Encoder / Decoder
- Full support Codec for all Transportations

## 0.6.8 2026-03-10 Bugfix release
- Upgraded dependencies
- Fixed several bugs

## 0.6.9 2026-03-23 Bugfix release
- Supported injecting multiple interfaces into one class
- Renamed all events' main method
- Updated License

## 0.6.10 2026-03-26 Bugfix release
- Supported default embedded configurations
- Refactored inbound/outbound packages

## 0.6.11 2026-04-03 Feature release
- Upgraded dependencies
- Stopped supporting KCP transportation

## 0.6.12 2026-04-04 Feature release
- Upgraded dependencies
- Simplified setting of the configuration file

## 0.7.0 2026-04-12 Feature release
- Supports Java 21 Features
- Virtual Threads are being used in Session Inbound Process Queue and Schedulers
- It should close sessions whenever exceptions occurred
- Renamed Controller to Processor

## 0.7.1 2026-04-19 Bugfix release
- It should force to close sessions and disconnect players in some scenarios

## 0.7.2 2026-04-25 Feature release
- Fixed issues which caused the Game Server takes time to shut down

## 0.7.3 2026-05-29 Feature release
- Fixed several issues in ServerApi
- Improved the performance by offloading tasks from IO bound workers
- Used EnumMap in EventHandler to increase lookup speed
- Supported multi UDP channels
- Renamed and added new APIs

## 1.0.0 2026-11-11 Feature release
- Added startup profiles for bootstrap classes, components, factories, handlers, commands, REST mappings and field injection.
- Improved dependency injection: circular dependency handling, collision diagnostics, and instance-owned Injector and Bootstrapper state.
- Added `EventConnectionWillBeClosed` and `EventPlayerConnectionReplacing` lifecycle events.
- Made player/session replacement and outbound responses consistent with the current connection; prevented stale session requests from affecting replacement connections.
- Corrected player retention, logout, idle-time calculation, and orphan-session cleanup.
- Added response APIs and support for creating rooms with externally supplied IDs.
- Added configurable TCP main-connection keepalive scanning based on the last successful read.
- Improved subscribed-event checks, monitoring, concurrent collection access, and reader/writer lifecycle behavior.
- Updated dependencies and expanded regression tests for profiles, dependency injection, sessions, connection replacement, and cleanup.
- Corrected TCP framing to decode the fully accumulated body and treat 16-bit frame lengths as unsigned. Added regression coverage for fragmented/coalesced frames and large normal-sized frames.
- Isolated launcher-profile test logging so diagnostic assertions are independent of suite logging configuration.
- Added opt-in per-command token buckets with player/session isolation and rejection counters.
- Added read-only session, room, traffic, and outbound-pressure inspection with optional per-queue metrics.
- Added a local desktop admin window and built-in system commands gated by the monitor profile.
- Pinned admin commands and added inspection usage to help. Formatted uptime and statistics totals.
- Added readable operational history, disk archives for deployments without the monitor window, and arrow-key command recall.
- Accepted an explicitly empty XML profile for deployments using unrestricted components.
- Removed the unused JLine dependencies and the unfilled security policy template.

## 1.1.0 2026-11-25 Feature release
- Added automatic client command routing and ordered, bounded command execution.
- Added authenticated session recovery with rotating tokens and snapshot/replay support.
- Added public room discovery and typed player/room state replication.
- Added delivery modes for queued-message replacement, expiry and best-effort overflow.
- Centralize 90% UDP admission and silent drops in the default policy; use enum results for outbound rejections, retaining counters and TCP/WebSocket warnings.
- Added performance history with rotating archives and desktop charts.
- Improved WebSocket handshakes, fragmentation, control frames and listener lifecycle.
- Improved startup diagnostics and network shutdown; fixed TCP reader stalls and room discovery issues.
- Preserved legacy retention for unenrolled players, rejected commands without required context, and closed connections when final writes fail.
- Rate-limited slow/full queue warnings while preserving drop counters and unexpected error logs.
- Removed writeInDelay, ResponseGuarantee and delivery priorities; updated documentation and regression tests.

## 1.2.0 2026-12-02 Feature release
- Added an optional Spring Boot starter that starts and stops TenIO with the application context and registers Spring-managed handlers.
- Added Spring-aware wrappers for TenIO class registration annotations, including event handlers, client commands and extension points.
- Added the optional Micronaut integration for embedded lifecycle and Micronaut-managed TenIO handlers.
- Added optional Quarkus and Vert.x adapters for embedding TenIO with host-managed startup and shutdown.

## 1.2.1 2026-12-03 Patch release
- Fail Spring Boot startup when a class uses a Core registration annotation without a matching Spring bean.

## 1.3.0 2026-12-04 Feature release
- Support startup overrides for XML properties, workers, sockets, and application extension values. Overrides can add missing entries and take effect before profile selection.
- Forward host configuration overrides through the Spring Boot, Micronaut, Quarkus, and Vert.x integrations.
- Label overridden fields in the human-readable startup configuration log.

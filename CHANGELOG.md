# Changelog

## 2.0.0

Local source version. Publication is pending.

- Consolidate the shared Java foundation into the Core reactor as tenio-foundation; retain public packages and wire formats, migrate the Common correctness/coverage/benchmark suites, and reject mixed legacy Common classpaths.

- Derive named reliable listener capacity from configured Player capacity plus effective admission headroom, with validated explicit overrides.
- Validate canonical direct Message provider settings before bind and match direct NIO buffer hints to the named schema. Charge admitted commands by validated decoded serialized bytes, preserving transformation ceilings and secondary dispatch limits.
- Reserve aggregate outbound charge before a policy decision, restore replacements on refusal and release provisional charge on failure; preserve silent Datagram drops. Settle just-written NIO completion stages if callback launch fails without repeating the write.
- Compute exact rational benchmark tick offsets, check fresh sequenced runtime samples and actual automatic capacity, and protect bounded host RAM/port headroom and strict post-exit refusal. Preserve distinct prior-candidate receipts.

- Multiplex accepted NIO Stream sockets on one selector per listener rather than capturing
  a JVM carrier per idle connection. Preserve per-connection callback ordering, bounded writes,
  deadline-driven retirement, and verify admission beyond the carrier limit.
- Derive bounded shared application execution, admission and administrative defaults from effective
  JVM CPU/heap limits and intended Player/Room capacity; keep advanced overrides validated.
- Bound total outbound queued workload across connections with atomic charge and retirement accounting.
  Keep per-connection limits, final-response behavior and provider-owned buffer bounds. Normal XML
  omits internal tuning properties. Live benchmarks exercise automatic capacity and verify shared
  outbound cleanup.

- Use one normalized provider metadata snapshot per endpoint during configuration.
- Remove obsolete Jetty methods outside the HTTP provider contract.
- Start Stream retirement before waiting for individual endpoints and share the network shutdown
  wait budget across Stream and Message application drains.

- Remove unused runtime utility, exception and lifecycle types, obsolete packet writer adapters,
  and the non-discovered metadata-only NIO acceptor. Exercise the actual Stream provider
  and current runtime paths in the listener lifecycle and benchmark suites.

- Consolidate the provider registry and physical client facade, centralize typed transport discovery,
  and remove the unused physical connection registry and duplicate Message ingress channel.
  The named listener discovery registrations and wire protocol remain unchanged.
- Allow schemas to omit a companion-provider requirement; validate and read the declared
  requirement once during indexing.

- Consolidate the internal Jetty HTTP server wrapper into the HTTP service implementation;
  preserve named provider discovery, exact endpoint ownership and startup rollback.
- Place JSON response types in `com.tenio.core.http.response`; update imports of
  `ApiResponse` and `NoContent` to the provider-independent package.

- Bound inbound Stream frame bodies before allocating assembly buffers and release completed or
  abandoned assembly. The default is 1 MiB. Applications that send larger encoded bodies must set
  `max-stream-frame-bytes` explicitly in the shared network settings.
- Bound physical WebSocket children per listener and apply absolute upgrade and first-message
  deadlines before Core connection admission.
- Fence failed recovery waits and continue mandatory connection and server cleanup after a failed step.
- Reject writes when required packet encryption fails. Bound inbound transformation results and
  support a strict option for codecs that enforce their output limit while transforming.
- Bound reliable queued bytes, local writes and terminal responses. Admission also accounts for
  command payload bytes and bounds background administration.
- Move Message decoding and lifecycle callbacks off the provider I/O loop. Prune idle recovery
  replay during maintenance and schedule recovery independently of application jobs.

- Share per-connection outbound admission and serialized dispatch across Stream and Message,
  including authenticated Datagram companions. Preserve in-flight writes and admitted final
  replies during connection replacement.

- Centralize production logging through TenIO Common with call-site level guards, remove raw platform
  loggers and direct stack-trace output, and initialize instance fields in constructors.
  Enforce both conventions in the Maven source architecture tests.

- Continue physical connection retirement when a connection-close or
  Player-disconnect observer raises a runtime exception.
- Run permanent Player retirement callbacks outside the identity guard.
  Fence idle and token expiry against concurrent recovery, and require the
  exact subscribed Player when unsubscribing from channels.

- Document and name framework policy constants, configuration keys and benchmark timing controls;
  enforce production magic-number checks without changing configured defaults or protocol values.

- Remove redundant enum string overrides; the declared constant names and associated values remain unchanged.

- Document application-managed reconnection and token-based recovery with end-to-end diagrams,
  configuration and verified local examples.
- Stop issuing Datagram routing IDs after the last nonnegative integer.
  New associations then report `ROUTING_ID_EXHAUSTED`. Existing routes and
  the reliable connection retain their normal lifecycle.

- Serialize player lifecycle mutations by stable identity rather than public object monitors;
  fence cleanup with exact-instance registration removal and reject stale login publication.

- Consolidate the internal Player incarnation and connection lifecycle implementations;
  eliminate unused incarnation metadata, test-only implicit registry operations and
  redundant ingress abstractions. Reuse immutable physical-owner tokens on lookups.
  Public application and provider contracts remain unchanged.

- Consolidate implementation-only classes for internal managers, server orchestration,
  binary codecs, connection state and write queues. Replace redundant construction wrappers
  with constructors. Publish the application policy contracts in the API JAR and preserve
  Player/Room extension contracts and transport-specific public capabilities.

- Reserve Default-prefixed application implementation classes for Services. Move reusable
  address, Datagram envelope, outbound admission, room strategies and bounded queue implementations
  into Services. Runtime owns composition, exact active ownership and physical dispatch.

### Breaking changes

- Room settings omit unspecified strategies; Runtime installs a fresh Services default at room
  registration. The default Datagram envelope constants are defined on DefaultDatagramPacketPolicy.
  RuntimeServerApi, RuntimeResponse, ClientConnection and TransportProviderRegistry use
  responsibility-based names. CoreConfiguration directly supports the built-in configuration.
  Recompile applications/providers using removed concrete names. The network protocol is unchanged.

- Concrete Channel and Packet values replace their former interface/implementation pairs.
  Custom Datagram policies return a named DecodedDatagram result; custom outbound queue
  policies receive a read-only QueueView. ClusterClient directly declares peer requests.
  Recompile consumers using removed implementation names or construction wrappers.
  Transport packet fields and framing remain unchanged.

- Split physical route contracts into a metadata-only Connection, ReliableConnection
  with StreamConnection and MessageConnection subtypes, and a distinct authenticated
  DatagramConnection. Player and control reply/recovery contracts use ReliableConnection;
  Datagram access results carry the exact DatagramConnection on success or null on refusal, without a public sentinel.
  Use routing ID terminology and keep the integer u/d protocol fields unchanged.
  Datagram peer, sender and owner are captured together, preserving wire IDs,
  listener scoping, capacity, recovery and exact identity fencing.

- Use `tenio-runtime` as the application dependency. `tenio-core` and
  `tenio-transport` are Maven parents. API contracts, default services,
  transport providers and HTTP ship in separate JARs.
- Use `Player` for the authenticated lifecycle and `Connection` for a physical
  binding. Ordered command execution uses `ExecutionMode.PLAYER`. Recovery retains
  the Player incarnation and fences work from previous bindings.
- Rooms own membership, role snapshots and slots. Remove membership-store
  injection. Room operations preserve the registered Player's login and recovery state.
- Unify room role-switch capacity failures as `TARGET_ROLE_FULL`, with
  `PLAYER_NOT_IN_ROOM` and `TARGET_SLOT_UNAVAILABLE` distinguishing absent membership
  and explicit participant slot failure.
- Declare game listeners by name and provider. Remove raw socket XML, pilot startup,
  fixed protocol slots, retired queue settings and the global UDP port.
- Use `TransportKind`, `DeliveryRoute`, `EventConnectionEstablishedResult` and
  `ServerApi.getDatagramPort(ReliableConnection)` for capability-based metadata,
  delivery, refusal and companion discovery.
- Unify connection admission and all refusal outcomes in
  `EventConnectionEstablishedResult.onConnectionEstablishedResult(ConnectionAdmission<D>)`.
- Report new Player capacity as `REACHED_MAX_PLAYERS`; keep address-limit refusals
  separate and pre-registration. Preserve the final reliable refusal response before closure
  when requested by the registered Player-capacity or concurrent-admission event handler.
  Expected address-policy rejections are typed results rather than exceptions;
  `isRefused()` also identifies server Player capacity rejection.
- Remove the empty `Manager` marker interface. Individual manager contracts and
  shared runtime manager behavior remain unchanged.
- Move command mailbox capacity from `@ClientCommand` to the server's shared
  Player and Room execution configuration. Full application mailboxes reject the
  new request without disconnecting the authenticated connection.
- Report live admission-capacity exhaustion through existing connection and Datagram result
  events, with bounded warning fallback only when no corresponding observer is registered.
- Generalize primary connection receive timeout to Stream and Message; rename
  the two timing settings, keep the default disabled and exclude Datagram activity.
- Retire the obsolete slow outbound backlog warning setting and runtime state. Actual
  capacity and policy rejection warnings and counters remain.
- Expose optional `EventPlayerRequestRejected` for mailbox and rate-limit refusals,
  with command code when available, fenced replies and DEBUG fallback only when no
  observer is registered.

### Networking and execution

- Core startup diagnostics show known settings and override labels. Event diagnostics
  omit payloads and room passwords.
- Shared overrides keep their validated values through startup, and clearing Core
  configuration removes its prepared listener and Cluster settings.
- A failing command reporter cannot replay the failed work ahead of its FIFO successor.
- Channel membership is read-only through snapshots. Subscriptions are bound to
  the current Player and registered Channel, and cleanup continues after observer failures.
- Room retirement checks the exact registered instance. The idle scanner checks
  eligibility again when it reserves removal, and repeating a role change keeps the same slot.
- Write observers cannot mutate queued packet bytes. Failed optional compression
  preserves the original payload, including successful encryption applied before compression.
- WebSocket listener shutdown uses a single wait budget for its children and worker groups.
  Cluster setup failure releases owned permits and pending request accounting.

- Resolve command execution metadata at registration and expose read-only handler registries.
  Reuse provisioned outbound listener snapshots, authenticated Cluster peer indexes, strategy
  constructors and bound scheduled callbacks instead of repeating setup work in runtime paths.
  Continue checking live connection ownership, admission, authorization and lifecycle state.

- Place all developer-facing registration annotations in API; remove the
  unused Asynchronous event marker.
- Discover HTTP service factories and host the server, configuration and REST
  utilities in tenio-http. Runtime coordinates only the selected HTTP lifecycle,
  retires a partially initialized provider, and finishes network cleanup if HTTP retirement fails.
- Consolidate packet framing and outbound dispatch under their active runtime
  packages. Remove the retired Zero socket engine, legacy Netty bridge,
  selector retries, processor queues and pilot fixture implementations.
- Use provider-neutral Stream, Message and Datagram terminology throughout
  API, services, runtime and SPI; rename the default Datagram envelope constants
  without changing their serialized keys. Guard neutral modules against concrete
  provider vocabulary and native network channel dependencies.
- Describe current functionality in READMEs and document the full inbound,
  execution and outbound flow in [Transport data flow](docs/transports/data-flow.md).
- Support Datagram companions for either Stream or Message listeners, including shared OR eligibility, exact outbound ownership, and fresh authentication after replacement.
- Support independent named Stream, Message and Datagram listeners. A Datagram
  companion can accept explicit Stream listeners with OR eligibility. Enforce
  provider-owned receive bounds, exact endpoint ownership and startup rollback.
- Discover provider factories and schemas through SPI. NIO owns TCP and UDP;
  Netty owns WebSocket framing, and Jetty owns HTTP. Benchmarks exercise only current framework code. QUIC, WebTransport and KCP are planned for 2.1.0.
- Bound virtual authentication admission and share ordered Player and Room
  execution across commands and events. Preserve transport framing, outbound
  backpressure, stale-generation fencing and shutdown guarantees.
- Add optional `tenio-cluster` for authenticated peer requests and demand-driven
  snapshots. Activation requires enabled configuration, a provider and one
  registered request handler. Reserve inbound TLS capacity before accepting the next
  socket so rapid sequential exchanges cannot race with prior socket retirement.

### Build and verification

- Align Core, its four host adapters and the Ashihara consumer on 2.0.0.
  Keep published 1.x examples on their existing release line.
- Document the [module layout](README.md#module-architecture),
  [named XML configuration](docs/configuration-overrides.md) and
  [lifecycle contracts](docs/lifecycle/README.md).
- Verify packaged standalone startup, independent providers, recovery and
  Cluster. See the [validation guide](docs/validation.md) and
  [benchmark catalog](benchmarks/README.md) for scope and commands.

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

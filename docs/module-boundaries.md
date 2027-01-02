# Module ownership and naming

TenIO separates the application's contracts, reusable framework services, runtime orchestration, and physical providers. Decide ownership by responsibility and dependencies, not by whether a class is public or only has one implementation.

## Placement decision

| Module | Owns | Must not own |
| --- | --- | --- |
| tenio-foundation | Shared Java data and codec contracts, configuration, logging, object pools, task and worker utilities | Any game server, transport provider, Runtime ownership or server API dependency |
| tenio-api | Public application contracts, annotations, events, typed connection handles, small concrete data/configuration values, result enums, required public exceptions | Built-in policy implementations, mutable framework registries, native I/O, server wiring |
| tenio-services | Concrete implementations of application contracts, reusable in-process state/algorithms, bounded admission/command execution, Player/Room implementations, recovery and replay, replication/discovery, operational history, default security/queue/envelope/room policies and bounded packet queue | Bootstrap, Server singleton, provider instances, listener/channel lifecycles, transport SPI or native I/O, application event dispatch |
| tenio-runtime | Composition root (bootstrap and configuration), registered Player/Room/connection ownership and event delivery, command handler registration, response/physical endpoint routing, framing and codecs, provider-independent ingress/egress, live shutdown/retirement | A second implementation of a standalone service, provider-specific I/O, API contracts needed by applications |
| tenio-transport-spi | JDK-only provider, endpoint, connection, channel, capability and binding contracts, generic provider-side helpers | Game policy, Player/Room ownership, runtime or native provider dependencies |
| tenio-transport-nio | Native NIO implementation of Stream and Datagram providers | Game or application admission, runtime orchestration |
| tenio-transport-websocket | WebSocket provider-specific I/O and options | Game or application admission, runtime orchestration |
| tenio-http | Optional HTTP service contract/provider, servlet/container lifecycle, HTTP-specific configuration and utilities | Game entity ownership or the general runtime composition root |
| tenio-cluster | Optional authenticated peer provider, request/snapshot execution and connection lifecycle | Game-state replication policy, mandatory runtime dependency |
| Host integrations | Lifecycle adapters for the chosen application host | Duplicate server runtime or service implementations |
| benchmarks | Current framework workloads and real headless acceptance | Production classes or retired-engine compatibility copies |

The root tenio-core and tenio-transport are Maven parents, not implementation JARs. Application deployment normally depends on tenio-runtime; optional Cluster may be added explicitly.

## Naming and dependency rules

- A top-level **Default...** production class denotes the framework-supplied implementation of an application-facing contract, and belongs exclusively to **tenio-services**. It is not a requirement for every Services class: bounded state/algorithms such as OutboundQueue, CommandDispatcher and PlayerIncarnationRegistry have descriptive names.
- Runtime's application-facing adapters use names such as RuntimeServerApi and RuntimeResponse; the SPI uses the concrete ClientConnection facade and TransportProviderRegistry; provider implementations extend the physical transport contracts. Subsystems without an alternative implementation use concrete descriptive class names, not an artificial Impl suffix. CoreConfiguration supplies its own no-op extension hook; a custom configuration can still extend it.
- API and Services have no dependency on Runtime or transport SPI/provider JARs. Both depend only on the JDK, TenIO Foundation and (for Services) API. SPI is JDK-only. Providers depend on SPI; HTTP and Cluster depend on API. Runtime is the composition layer and depends on API, Services, provider contracts and bundled provider modules. No cycles. Keep the existing Maven graph; add a module only for a meaningful independent dependency/deployment boundary.
- A service can receive API values and explicit settings and can be verified without a Server singleton, bootstrap, real listener, native channel, or runtime event bus. It owns its bounded state, invariants, pure algorithms, policies and any reusable background worker. Runtime selects/configures an implementation, starts and stops it, and connects results to exact registered entities, provider callbacks and application events.
- Avoid reverse dependencies disguised by an interface placed in API solely for an internal implementation. If a class requires the live runtime or network lifecycle, leave it in Runtime. Extract a reusable operation only when there is a real testable boundary, not just to move a name.
- Preserve exact public contract packages and wire values unless a coordinated migration actually requires a change. Do not retain obsolete aliases. Keep provider vocabulary in provider-specific modules and explicit configuration/acceptance examples.
- All reused application data/policies and their default implementations must remain thread-safe under the documented concurrency contract. No per-request metadata rediscovery or additional unnecessary locking.

## How a default is replaced

The Default prefix identifies the framework-supplied implementation; it is not itself a bean-discovery instruction. Each extension point has one documented selection mechanism.

| Application customization | Selection mechanism |
| --- | --- |
| ConnectionFilter, DatagramPacketPolicy, OutboundQueuePolicy | Register one active `@Component` or `@Bean` implementing the public API interface. Runtime finds the implementation by its contract and otherwise constructs the default Services implementation. |
| ClientCommandPolicy, BinaryPacketCompressor, BinaryPacketEncryptor, RecoveryPolicy | Register the corresponding contract as an active bean. When absent, the associated optional command mode, codec or recovery feature is not enabled. RecoveryPolicy configures the runtime-managed DefaultRecoveryManager; the manager itself is not a bean override. |
| DefaultPlayer, DefaultRoom | Create application subclasses or supported custom implementations per entity and use the public login/addRoom operations. They are not shared singleton components. |
| RoomCredentialValidatedStrategy, RoomPlayerSlotGeneratedStrategy | Set the desired strategy class on InitialRoomSetting.Builder; Runtime provides the Services defaults only when the setting omits a selection. |
| DefaultRoomDirectory, DefaultStateReplication, DefaultReplicatedState | Created and owned by the framework when the corresponding public service is explicitly enabled. These are not automatically replaceable by registering arbitrary beans. |
| TransportProvider, ClusterProvider, HTTP service provider | Provider discovery through the appropriate service-provider contract and configuration; not through the Default prefix. |

Only documented server-level policy interfaces participate in application component discovery. Do not silently add an interception point or shared singleton for entity-local state just because a class is named Default. Custom policies should honor the documented concurrency, admission, and ownership contracts.

## Borderline examples

| Responsibility | Why it belongs there |
| --- | --- |
| DefaultPlayer, DefaultRoom, DefaultRecoveryManager | Services owns state, algorithms and invariants. Runtime publishes/removes exact entity instances and delivers lifecycle events. |
| DefaultConnectionFilter | Services atomically counts/reserves/releases addresses; Runtime decides when a physical connection has reached admission or must be retired and emits refusal results. |
| DefaultDatagramPacketPolicy | Services parses the default application envelope and its two stable keys (u and d). Runtime validates the exact sender, listener, association and owner before dispatch. |
| DefaultOutboundQueuePolicy, OutboundQueue | Services enforces bounded packet/byte admission, queue ordering, replacement and expiry. Runtime holds each queue on ManagedConnection and uses ReliableOutboundRoute for both reliable transport kinds and their Datagram companions. The route controls claims, local completion, final writes and retirement; providers supply physical framing and delivery. |
| DefaultRoomCredentialValidatedStrategy, DefaultRoomPlayerSlotGeneratedStrategy | Services supplies the defaults. InitialRoomSetting is a declarative API value; absent selections are null. Runtime RoomManager resolves a fresh service default for each registered room and passes it to the Room implementation. Explicit application strategies are preserved. |
| BoundedAdmission, CommandDispatcher | Services owns bounded execution capacity and ordering; Runtime schedules connection/player lifecycle and invokes registered application callbacks. |
| PlayerManager, RoomManager, ChannelManager, PlayerLifecycleManager | Runtime owns publication, registered identity, coordination and event sequencing; individual entities and their reusable state live in Services. |
| RuntimeServerApi, RuntimeResponse | Runtime adapters delegate to live registries and exact endpoint ownership. They implement the public API/Response contracts but cannot run independently of Runtime. |
| BinaryPacketEncoder/Decoder, PacketHeader, StreamIngress/MessageIngress/DatagramIngress | Runtime owns the provider-neutral wire encoding/framing and dispatch pipeline. Default application envelope policies live in Services, not wire framing. |
| ManagedConnection, DatagramAssociationScope, DatagramChannelManager | Runtime owns exact physical bindings, peer routing IDs, availability and retirement. SPI and native providers own physical I/O. |
| OperationalHistory, PerformanceHistory, CronSchedule | Services owns reusable history/scheduling state; Runtime owns the jobs, system samples, administration and their startup/shutdown. |

Instance state is initialized in the terminal constructor after superclass initialization; static
shared values and resources requiring explicit lifecycle startup retain their own ownership.
Logging classes use TenIO Foundation AbstractLogger/SystemLogger and matching level guards before
constructing diagnostics. For enum or serialized value types, use composition instead of adding
public logger methods. Provider-only modules must remain independent: propagate errors through
the provider contracts instead of adding a framework logging dependency just to emit diagnostics.
The normal Maven SourceConventionTest enforces these conventions.

Use the narrowest real boundary that satisfies these rules. If a candidate would require Services to import Runtime, either its responsibility is runtime orchestration or the smaller reusable policy/data operation should be extracted first.

## Enforced verification

The reactor artifact verifier rejects a production Default-prefixed class outside Services, misplaced application policy implementations and upward API/Services imports. Its source ownership checks and exact JAR checks reject duplicate or retired implementation classes and preserve the declared dependencies. ModuleBoundaryTest also rejects Default-prefixed production sources outside Services in ordinary Maven/CI tests, compiles API against Foundation alone and Services against API/Foundation alone, verifies representative type origins, and compiles an external API-only application policy. Real configured listener fixtures prove custom ConnectionFilter, Player and Room implementations and default room strategy installation. Public verification commands are in [validation](validation.md).


## Foundation

Foundation owns reusable Java data/codec, configuration, logging, pool, task, worker and utility
classes in com.tenio.common. It has no server-module dependencies. API, Services, HTTP and Runtime
may directly use it; standalone Engine needs neither Foundation nor Common. Provider SPI and physical transport providers
remain independent. Application lifecycle, listener options and wire framing remain in Runtime or
providers. The artifact checker verifies class ownership and rejects the retired Common artifact.

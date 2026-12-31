<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Core</h1>

<p align="center">
  Networking, connections, rooms, and operations for multiplayer game servers.
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio"><img src="https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat&logo=openjdk&logoColor=white" alt="Java 21 or newer"></a>
  <img src="https://img.shields.io/badge/Source-2.0.0-orange?style=flat" alt="TenIO source">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg?style=flat" alt="MIT license"></a>
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio-core/actions/workflows/maven.yml"><img src="https://github.com/congcoi123/tenio-core/actions/workflows/maven.yml/badge.svg" alt="Maven build"></a>
  <a href="https://coveralls.io/github/congcoi123/tenio-core?branch=master"><img src="https://coveralls.io/repos/github/congcoi123/tenio-core/badge.svg?branch=master" alt="Test coverage"></a>
  <a href="https://github.com/congcoi123/tenio-core/commits/master"><img src="https://img.shields.io/github/last-commit/congcoi123/tenio-core?style=flat" alt="Latest commit"></a>
  <a href="https://github.com/congcoi123/tenio-core/issues"><img src="https://img.shields.io/github/issues/congcoi123/tenio-core?style=flat" alt="Open issues"></a>
  <a href="CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-welcome-brightgreen.svg?style=flat" alt="Contributions welcome"></a>
  <a href="https://discord.gg/ybkNU87Psy"><img src="https://img.shields.io/discord/1146091189456613407?style=flat&logo=discord&logoColor=white&label=Discord" alt="Join the TenIO community"></a>
</p>

<p align="center">
  <a href="#installation">Installation</a> ·
  <a href="https://github.com/congcoi123/tenio">TenIO</a> ·
  <a href="https://github.com/congcoi123/tenio-core#readme">Core guide</a> ·
  <a href="#configuration-overrides">Configuration overrides</a> ·
  <a href="#standalone-and-framework-integrations">Framework integrations</a> ·
  <a href="#java-client-sdk">Java Client SDK</a>
</p>

TenIO Core is an open-source Java networking runtime for real-time multiplayer games, with integrations for Spring Boot, Micronaut, Quarkus, and Vert.x.

Run it as a standalone game server or embed it in an existing Java application. TenIO provides Stream, Message and Datagram transports, an optional HTTP service, authenticated players, rooms, command routing, and scheduling.

## Module architecture

![TenIO Maven reactor structure: parent and runtime modules](assets/tenio-core-module-architecture.jpg)

The repository has a Maven parent (`tenio-core`), a nested transport parent (`tenio-transport`) and eight
JAR modules. The application dependency for standalone and embedded use is `tenio-runtime`.
See the [module ownership and naming guide](docs/module-boundaries.md) for precise placement rules.
Java package names stay under `com.tenio.core`.

Built-in provider implementations support TCP, UDP and WebSocket. Named XML uses `nio-tcp`,
`nio-udp` and `netty-websocket`; HTTP is a separate service. NIO is the built-in TCP/UDP engine. Transport modules register their own configuration schemas; a compatible
single-stream, reliable Message, or compatible Datagram provider can be installed as a separate SPI JAR. Multiple independently named Stream listeners may share a provider on distinct ports, with independent admission and exact outbound ownership; multiple named Message and Datagram listeners have exact owners, and a Datagram companion may explicitly admit named Stream or Message listeners (OR eligibility). See the [transport relationship guide](docs/transports/README.md). Message listeners use the same provider
lifecycle and response route; WebSocket negotiation and framing stay in its module. Optional [TenIO Cluster](docs/cluster.md) adds authenticated server-to-server
requests and demand-driven snapshots. Add `tenio-cluster` to peer applications
and enable it with valid configuration and a registered request handler. The [Cluster guide](docs/cluster.md)
explains reciprocal peer configuration, mutual TLS, asynchronous requests, snapshots, failure handling and the dedicated
Cluster Messaging example in the companion examples repository.

| Module | Responsibility |
| --- | --- |
| [tenio-api](tenio-api/README.md) | Server operations, Player, Room, Channel, Connection, responses, events, registration annotations and service contracts |
| [tenio-services](tenio-services/README.md) | Default application policy/entity implementations, admission, command execution, recovery, outbound queue, discovery, replication and history |
| [tenio-transport](tenio-transport/README.md) | Parent POM organizing transport modules (not a JAR) |
| [tenio-transport-spi](tenio-transport/tenio-transport-spi/README.md) | Provider, channel and capability contracts |
| [tenio-transport-nio](tenio-transport/tenio-transport-nio/README.md) | NIO TCP provider and independent bounded UDP listener |
| [tenio-transport-websocket](tenio-transport/tenio-transport-websocket/README.md) | Netty listener and SPI-backed physical WebSocket connections |
| [tenio-http](tenio-http/README.md) | HTTP service discovery and lifecycle contract, Jetty container, REST utilities and built-in endpoints |
| [tenio-cluster](tenio-cluster/README.md) | Optional authenticated server peer messaging |
| [tenio-runtime](tenio-runtime/README.md) | Bootstrap, configuration, live ownership, event routing, provider-neutral framing/endpoint lifecycle and central integration tests |

Runtime owns the application handshake, packet codec, admission, component discovery and provider lifecycle coordination.
Named Stream, Message and Datagram listener factories are resolved through SPI
service discovery; the providers own physical I/O. Response dispatch selects
reliable or datagram delivery by the exact physical endpoint owner rather
than provider-specific protocol labels. No retry follows a rejected or uncertain send. Datagram authentication and routing
remain runtime responsibilities. See the [provider configuration manual](docs/configuration-overrides.md).
Reliable stream framing and endpoint orchestration are runtime packages. See the [complete inbound and outbound data flow](docs/transports/data-flow.md).
The public `TransportKind` describes communication boundaries, not concrete providers:

| Kind | Semantics | Example |
| --- | --- | --- |
| `STREAM` | Continuous, ordered reliable bytes; Core reconstructs complete packets | TCP |
| `MESSAGE` | Discrete reliable messages; providers preserve/reassemble message boundaries | WebSocket |
| `DATAGRAM` | Discrete unreliable packets; loss, duplication and reordering are possible | UDP |

`Connection` exposes only common route identity, kind, peer address and activation.
`Player.getConnection()` returns an optional `ReliableConnection` (a
`StreamConnection` or `MessageConnection`). Its independently authenticated
`DatagramConnection` is optional and cannot own another Player. Use
`getDatagramConnection()` and the companion's `isAvailable()` for observation;
select `DeliveryRoute` for actual delivery. See the [connection contracts and
configuration examples](docs/transports/README.md#2-player-and-physical-connection).
Declare each endpoint by name and provider ID. Named configuration validates each provider and its options before listener startup. A shared Datagram companion authenticates each eligible physical reliable connection separately.
Player, Room, Channel and Connection contracts are in API. Decoder state, queues, admission transitions and traffic accounting are runtime internals. Native sockets and selector keys live in their transport providers, not runtime. StreamIngress handles ordered-byte framing.
Player incarnation and connection association publication is framework-owned rather than
part of the application-facing contracts. Use `api().login(...)` and `api().logout(...)`;
custom players should extend `DefaultPlayer` or implement the service ownership
capability with equivalent atomic behavior. Default player and room implementations
and recovery authority are in services. ServerApi, room settings and their default
policies, responses, provider-neutral events and recovery contracts are in API.
Application-facing events, including `EventConnectionEstablishedResult` and
`EventWriteMessageToConnection`, use API contracts without exposing provider
handles. `@EventHandler` and `@Setting` are application registration annotations
in API. The runtime discovers and invokes the registered components.
Room discovery uses the public summary contract. Each room owns its membership, roles and slots.
Register a custom room through `ServerApi.addRoom`; its membership remains under its control.
The server player registry owns login and recovery state.

Build and test all modules from the repository root with Java 21 and Maven.
See the [benchmarks](benchmarks/README.md), [installation](#installation) and [validation](docs/validation.md)
guides.

## Framework features

| Area | Support |
| --- | --- |
| Networking | Stream, Message, Datagram and optional HTTP service; connections, connection filters and bounded queues. |
| Components and events | Profile-selected dependency injection, event handlers and annotation-driven scheduling. |
| [Client commands](#client-commands) | Automatic routing, named commands, per-player rate limits and bounded execution modes. |
| [Players and recovery](#players-and-recovery) | Token rotation, connection replacement, snapshots and bounded replay. |
| [Rooms and shared state](#rooms-and-shared-state) | Public discovery, subscriptions, typed state, visibility and revisioned deltas. |
| [Response delivery](#response-delivery) | Important, replaceable and expiring best-effort queued updates. |
| [Monitoring](#built-in-profiles) | Metrics, a local desktop console, operational history and performance archives/charts. |

## All supported events
```txt
EventAccessDatagramChannelRequestValidation
EventAccessDatagramChannelRequestValidationResult
EventBroadcastToChannel
EventChannelCreated
EventChannelWillBeRemoved
EventClusterLifecycle
EventClusterRequest
EventConnectionEstablishedResult
EventConnectionWillBeClosed
EventDisconnectPlayer
EventFetchedBandwidthInfo
EventFetchedCcuInfo
EventPlayerAfterLeftRoom
EventPlayerBeforeLeaveRoom
EventPlayerConnectionReplacing
EventPlayerConnectionResumed
EventPlayerConnectionRetry
EventPlayerJoinedRoomResult
EventPlayerLogin
EventPlayerRequestRejected
EventPlayerSubscribedChannel
EventPlayerUnsubscribedChannel
EventReceivedMessageFromPlayer
EventRoomCreatedResult
EventRoomWillBeRemoved
EventSendMessageToPlayer
EventServerInitialization
EventServerTeardown
EventSwitchParticipantToSpectatorResult
EventSwitchSpectatorToParticipantResult
EventSystemMonitoring
EventWriteMessageToConnection
```

`EventConnectionEstablishedResult` reports acceptance and refusal in one event.
Use `admission.isRefused()` for all rejection reasons, including server Player
capacity, and `admission.result()` for the specific reason. A registered Connection
on a capacity refusal is available for a final reply, not login. The global live
admission limit reports `REACHED_MAX_CONCURRENT_ADMISSIONS` in the existing
connection or Datagram validation result event; a Datagram refusal has no
resolved Player. No extra request queue or duplicate rejection log is created. See the
[connection lifecycle guide](docs/lifecycle/README.md).

Room role switches share `SwitchedPlayerRoleInRoomResult`. The two role-switch
result events identify the direction; `TARGET_ROLE_FULL` indicates capacity
exhaustion and `TARGET_SLOT_UNAVAILABLE` indicates a failed explicit participant
slot selection. See [room role switching](docs/framework-services.md#room-role-switching).

## Extension points and default rules

Register one application implementation with `@Component` (or `@Bean`) inside the bootstrap scan
path to override a server extension point. Each policy contract is public in `tenio-api`; its
active profile must match. Room strategies are
selected explicitly on `InitialRoomSetting.Builder` and are created per room instead of injected.

| Interface | Built-in behavior when no override is supplied | How to change it |
| --- | --- | --- |
| `ConnectionFilter` | `DefaultConnectionFilter` rejects banned IPs and connections above `max-connections-per-ip`. The configured limit is applied at startup. | Register a filter bean implementing the complete admission/counting/ban contract. |
| `OutboundQueuePolicy` | `DefaultOutboundQueuePolicy` silently rejects Datagram packets at 90% packet occupancy or a hard capacity bound. Reliable Stream packets remain eligible until full, with visible capacity rejections. Delivery modes do not override admission, reorder queued packets or promise delivery. Message-channel writes and their Datagram companion sends use direct provider delivery rather than the Stream queue. | Register a policy bean to change admission rules; hard packet/byte bounds still apply. |
| `DatagramPacketPolicy` | `DefaultDatagramPacketPolicy`: `ZeroMap`/`MsgPackMap` use integer `u` (routing ID) and nested `d` (payload). `ZeroArray` takes its last integer as routing ID and removes that element from the payload. Missing/unsupported content is not routed as a player command. | Register a policy bean matching your client's Datagram envelope. Return `DatagramPacketPolicy.DecodedDatagram`; the runtime verifies the association. |
| `BinaryPacketCompressor` | No application compressor is installed. | Register a compressor bean and implement the matching client codec. |
| `BinaryPacketEncryptor` | No application encryptor is installed. | Register an encryptor bean and implement the matching client codec. |
| `ClientCommandPolicy` | **Event mode**: decoded gameplay messages emit `RECEIVED_MESSAGE_FROM_PLAYER`. Command annotations alone do not change the wire protocol. | Register a policy bean and at least one `@ClientCommand` to select **command mode**. All gameplay messages must resolve to a registered command; there is no event fallback. |
| `RecoveryPolicy` | Recovery is disabled; no recovery registry or expiry job is created. | Register a policy bean; enroll players, privately deliver tokens and define handshake/snapshot responses. Defaults: 30-second grace, 4,096 players, 256 KiB/256 replay events per player, two-minute replay age, `SNAPSHOT` strategy. Override its default methods before startup. `recover()` captures then calls `resumed()` synchronously; override it to share your gameplay mutation lock. |
| `RoomCredentialValidatedStrategy` | `DefaultRoomCredentialValidatedStrategy` imposes no additional name/password validation. Normal room admission checks still apply. | `setRoomCredentialValidatedStrategy(MyStrategy.class)` on the room builder. |
| `RoomPlayerSlotGeneratedStrategy` | `DefaultRoomPlayerSlotGeneratedStrategy` returns slot `0`; taking/freeing slots is a no-op. It does not allocate unique participant slots. | `setRoomPlayerSlotGeneratedStrategy(MyStrategy.class)` for games requiring distinct slots. |

Startup INFO logs list the selected implementation class for each server-level extension point
under `SERVER EXTENSION POINTS`, including built-in defaults and inactive services. The log also
explains how to register a profile-matched `@Component` or `@Bean` override. Room strategies remain
per-room settings and are not selected from server extension beans.

A separate `SERVER EXTENSION POINT WARNINGS` list is logged at WARN when a Datagram listener is configured
but still uses `DefaultDatagramPacketPolicy`, or when client commands are registered without a
`ClientCommandPolicy`. Review the described default behavior or provide an application implementation.
No warning list is emitted when neither condition applies.

All application policy interfaces and their required value types are available from the API JAR.
For example, implement `ConnectionFilter` as a profile-matched component to customize address admission;
implement `DatagramPacketPolicy` to return the parsed `DecodedDatagram(routingId, payload)`, and
implement `OutboundQueuePolicy` to inspect queue occupancy through its read-only `QueueView`.
These policies must remain thread-safe. They do not replace the runtime's authentication, exact owner
validation, or hard capacity limits.

The next table describes Java interface fallback methods for custom implementations. Concrete
TenIO implementations can override them; an unavailable diagnostic is not the same as zero.

| Interface | Default methods and behavior | When an override is needed |
| --- | --- | --- |
| `ServerApi` | Short create/join/change/channel overloads delegate with no owner/password/properties, `Room.DEFAULT_SLOT`, and participant role. Delayed kick/ban, role switches, public/private messaging throw `UnsupportedOperationException` unless implemented. Recovery/discovery/replication getters return `null`; capability enable methods throw if unsupported. | A custom API must implement the operations/capabilities it exposes. `RuntimeServerApi` provides the supported built-in operations; check for unavailable services before use. |
| `Server` | The source-aware `start` overload delegates to the older start signature. Filter, inspection, recovery, performance and replication getters return `null`; enabling replication throws unless supported. | A custom server must honor configuration sources and implement the services it exposes. `Server` implements the built-in services. |
| `RoomState` | `isIdle()` returns `false`. | Override for states that should qualify as idle. |
| `Room` | Short `addPlayer` overloads delegate without a password, with the default slot and participant role; short spectator promotion uses the default slot. `clear()` throws unless implemented. | Override only to customize those defaults; implement cleanup for a custom room. |
| `RoomManager` | Ownerless creation delegates with `null` owner. `clear()` and discovery enablement throw unless supported; `getDirectory()` returns `null`. `refreshDiscovery(room)` refreshes an existing directory, otherwise does nothing. | Custom managers must implement discovery/cleanup. Publish rooms explicitly; direct room mutations require refresh. |
| `ChannelManager` | `createChannel(id)` delegates with `null` properties. | Supply properties through the full overload. |
| `ReliableConnection` | `close()` uses `EXCEPTION` for connection and player reasons. The reliable connection owns no application request queue. Outbound warning and queue handling remain runtime internals. | Use explicit close reasons; custom connections implement diagnostics and warning suppression if offered. `ManagedConnection` supports monitor-gated diagnostics and per-connection warning suppression. |
| `ConnectionManager` | `getOperationalHistory()` returns `null`. | Custom managers return their configured recorder; callers handle absence. |
| `Response` | Delivery methods have no fallback implementation. `RuntimeResponse` starts with no delivery options and basic FIFO behavior. | Custom responses implement `delivery(...)` and `getDeliveryOptions()`; queue policy controls admission independently of mode. |
| `Packet` | Delivery methods have no fallback implementation. `Packet` starts with no options and deadline `0` (none). | Custom packets implement the delivery metadata contract. |
| `OutboundQueue` | The short monitoring overload enables diagnostics plus optional history. `statistics()` reports current depth, `-1` for unavailable capacity/high-water/drop counters, and `0` pressure age. Delivery counters default to `-1`. `put` reports admission as an enum; `putWithDelivery` delegates to it and preserves its result. | `OutboundQueue` supplies diagnostics and delivery semantics. Custom queues must implement admission results and override delivery methods to provide replacement/expiry; the fallback preserves their admission result. |

## Client commands

### Automatic routing

Choose a message handling mode once at startup. Core caches whether commands and a policy are
present; every associated-player message pays one boolean check before the selected path.
The receive path does not rescan annotations or query the registry when command mode is disabled.
Startup INFO logs show `CLIENT MESSAGE ROUTING` as `EVENT` or `COMMAND`. Registering both kinds
of handlers produces an explicit warning that command mode takes precedence. Commands without a
policy remain in event mode and are logged as manual dispatch only. A policy without commands is
not invoked and is also reported. Restart after changing profiles, policies or registrations.

```java
@Component
public final class GameCommands implements ClientCommandPolicy {
  @Override
  public CommandRequest applyPolicy(DataCollection message) {
    if (!(message instanceof ZeroMap request) || !request.containsKey("op")) {
      return null; // Rejected in command mode, never sent to the player-message event.
    }
    return new CommandRequest(request.getShort("op"), request);
  }
}
```

Clients use the same application envelope, for example
`map.putShort("op", (short) 42).putBoolean("ready", true)`. Handshake/login messages still use
connection events. After login, Stream, Message and Datagram use the same command policy; Datagram input first
passes through `DatagramPacketPolicy`. Missing/malformed/unknown commands and full execution
mailboxes are rejected without event fallback. Valid commands use `ClientCommandManager.invoke`,
including rate limits and execution mode. Policy implementations must be thread-safe. Core
reserves neither `op` nor `42`; applications choose those values. In command mode, use an echo
command if needed, rather than also registering `EventReceivedMessageFromPlayer`.

### Execution modes

TenIO resolves `@ClientCommand` metadata during registration and reuses the configured execution mode
on every request. Command registry views are read-only; register handlers through the manager.
Rate limits apply before handler dispatch; bounded mailboxes control outstanding work.

| Execution mode | Behavior |
| --- | --- |
| `INLINE` | Default synchronous handler execution on the caller; network inputs are already serialized by the Player lane. |
| `PLAYER` | Commands for one authenticated Player share a FIFO mailbox. |
| `ROOM` | Commands for one room share a FIFO mailbox across players and handlers. |
| `CONCURRENT` | Independent virtual-thread execution within the shared admission bound. |

```java
@ClientCommand(value = 42, name = "ready", execution = ExecutionMode.ROOM,
    requestsPerSecond = 2, burst = 4)
```

Configure mailbox capacities once under `Server/Configuration/Properties`:

```xml
<Property name="max-pending-player-commands">100</Property>
<Property name="max-pending-room-commands">64</Property>
```

| Setting | Meaning in this example | Default |
| --- | --- | --- |
| `max-pending-player-commands = 100` | Up to 100 outstanding invocations per Player lane, including the running one. | 100 |
| `max-pending-room-commands = 64` | Up to 64 outstanding invocations in the shared room lane (1 running + 63 waiting). | 64 |
| `requestsPerSecond = 2` | Each authenticated player earns two command tokens per second for code 42, or one every 500 ms. This controls sustained request frequency. | 0 (unlimited by this rule) |
| `burst = 4` | A full token bucket allows four rapid requests from the same player for code 42, even within one second. A fifth immediate request is rejected. | 0 (use the rate when enabled) |

For a ready button in a multiplayer lobby, the first four rapid clicks from Alice
may pass the rate limiter; after consuming all four tokens, Alice can send one
more after 500 ms. Bob has his own rate bucket, but they share the room mailbox.
If the room already has 64 outstanding invocations, an additional ROOM invocation
with this capacity is rejected even when its sender has a token.

The rate limiter does not guarantee execution, and a mailbox is not a request-per-second
limit. The same configured capacity applies to all commands sharing a Player or Room lane;
Configure mailbox capacity in the server XML. `INLINE` network input uses the
Player lane; `CONCURRENT` has no separate ordered mailbox. Global dispatcher limits still apply.
If a mailbox is full, TenIO rejects only the new request. For network input it catches the
rejection and counts the drop, without closing the connection or retrying the request.

Import `ExecutionMode` from `com.tenio.core.command.client`. See the working
[ReadyCommand example](docs/examples/ReadyCommand.java) and the
[framework services guide](./docs/framework-services.md#command-execution) for
a token timeline, mailbox saturation examples, tuning advice and test commands.

### Rate limits and command names

`requestsPerSecond` and `burst` default to zero when omitted. A zero `requestsPerSecond`
disables this command's rate limit, even if `burst` is set. A positive rate enables
an independent token bucket per authenticated player identity and command code.
A zero `burst` uses the rate as the bucket capacity. Negative rates or bursts and
non-positive mailbox capacities are invalid.

```java
@ClientCommand(value = 43, name = "join-room", description = "Joins a room using an invite code",
    requestsPerSecond = 2, burst = 4)
```

The optional `name` and `description` appear in the startup command list. The
`limits` view shows the code and name. Omit the name to display the handler class name.

Dispatch via `ClientCommandManager.invoke` for deliberate server-side command invocation
so the limit applies before the handler executes; automatic network routing performs
the authenticated equivalent. A rate-rejected invocation skips the handler; the
framework does not automatically send a retry response. Use `limits` in the monitor
to see per-code accepted/rejected rate counters, not handler completion counts.
Authenticated inbound admission and outbound queue protections still apply.

For custom request routing, register a rule with `manager.getLimits().configure(code, rate, burst)`
during startup and call `allow(code, playerIdentity)` or `allowConnection(code, connectionId)` before dispatch.
Register pre-login rules before the network starts so the server can release connection-scoped buckets
when connections close. Avoid checking the same token bucket twice if the command
will also go through the manager's normal rate-checking path.

## Players and recovery

### Player and connection model

`Player` is the authenticated application participant and the only public
authenticated lifecycle object. It retains an internal incarnation identifier
across recovery and a replaceable, optional physical `ReliableConnection`.
A new login after permanent removal receives a new incarnation.

Use `response().setRecipientPlayer(player)` for application messages, and
`connectionResponse()` for a particular physical connection. Delayed responses
are generation-fenced; they cannot follow a replacement connection or a new
login with the same identity. See the [object lifecycle guide](docs/lifecycle/README.md)
for individual diagrams, state transitions and cleanup guarantees.

### Reconnection and recovery

TenIO supports application-managed reconnection (retained Player plus authenticated retry and
resumed events) and token-based authenticated recovery. Both preserve the original Player when
eligible and replace its physical Connection. See the [reconnection guide](docs/reconnection.md)
for both configurations, sequence diagrams, client messages, examples and failure handling.

Token-based recovery supports authoritative snapshots, bounded event replay,
or a snapshot followed by replay. A successful recovery attaches a new reliable Stream or Message connection,
rotates the token and fences the replaced connection before gameplay resumes.

Register a `RecoveryPolicy` bean to define the application's recovery handshake and snapshot.
After authenticated login, enroll the player and send the token privately over an encrypted connection:

```java
String token = api().getRecoveryManager().issue(player);
```

Only players enrolled through `issue(player)` follow recovery grace periods and replay rules,
independently of `keep-player-on-disconnection`. Unenrolled players retain that configuration's
existing login/retry behavior even when a recovery policy is installed. Explicit logout, kick, ban
and idle expiry permanently end enrolled recovery.

The policy controls grace periods and replay bounds. Capture and delivery must use the same
mutation context as gameplay. Without a registered policy, the existing login/retry flow applies.
See **Authenticated recovery** in the [framework services guide](./docs/framework-services.md) for strategies,
token lifetime, ordering and failure handling.

### Bounded virtual admission and application execution

The limits count different resources: `max-connections` is a provider listener's
physical capacity, `max-connections-per-ip` bounds admitted reliable Connections per
IP across listeners, `max-concurrent-admissions` bounds live authentication tasks, and
`max-number-players` bounds registered Players (including retained Players and bots).
None is a command mailbox or request-rate limit. See
[admission resource ownership](docs/configuration-overrides.md#which-resources-count-toward-each-limit).

Authentication, recovery and Datagram companion access use one on-demand virtual
thread per admitted task, with no pending request queue. max-concurrent-admissions
(default 256) bounds live tasks, including blocked callbacks. Excess initial
reliable admissions close the unassociated connection; excess Datagram admissions
are counted as drops. The registered refusal callback can send a best-effort final
reliable reply with `ConnectionResponse.writeThenClose()`. The `REACHED_MAX_PLAYERS`
result instead refers to registered Player capacity (`max-number-players`); the
`REACHED_MAX_CONNECTION_PER_IP` and `ADDRESS_BANNED` results occur before Connection
registration and expose only server-side peer metadata, never a reply route.
See [connection admission refusals](docs/framework-services.md#connection-admission-refusals).
Use bounded application I/O timeouts and cooperate with interruption.

Decoded authenticated inputs use a shared bounded command execution service, not
a physical Connection-owned inbox or permanent per-connection consumer thread.
The Player incarnation lane serializes event-mode and inline/Player-mode handling;
Room and independent concurrent commands retain the appropriate ordering policies.
`max-pending-player-commands` (default 100) and `max-pending-room-commands`
(default 64) are positive limits on outstanding work per Player and Room lane.
Total queued-plus-running and active lane quotas remain bounded. Stale work after
replacement must not execute. Full application execution mailboxes reject only the
new request using `RejectedExecutionException`; network routing catches the exception,
counts the drop across Stream, Message and Datagram, and preserves the connection.
An optional `EventPlayerRequestRejected` handler receives mailbox or rate-limit rejections
and can send an application-specific response; the expected-rejection DEBUG fallback
runs only when no handler is registered. Admitted messages retain FIFO order. Authentication
admission and transport failure follow their own capacity and connection policies.
EventReceivedMessageFromPlayer handles event-mode input;
registered automatic command mode does not dispatch the same input again as an event.

### Outbound rejection warnings

Actual outbound capacity or policy rejection warnings are rate-limited per
connection; capacity and policy rejection counters remain separate, and warning
state is allocated lazily. Physical protocol framing and bounded write
buffers protect stream integrity and memory independently of command mailboxes.
Inspect command outstanding/rejection metrics for incoming execution pressure.

The optional primary connection receive timeout detects silent Stream and
Message primaries without depending on a particular transport provider. Both
timing settings default to zero (disabled). Datagram traffic and outbound
messages do not renew it; Player reconnection grace is separate. See the
[configuration manual](docs/configuration-overrides.md#primary-connection-receive-timeout).

## Rooms and shared state

### Public room discovery

Publish bounded, searchable room summaries, query by group and public attributes, and subscribe
to directory changes. Room properties and passwords are never copied into summaries automatically.

```java
var directory = api().enableRoomDiscovery(Set.of("rank"), 10_000, 1_000);
directory.publish(room, "pong", "duel", "waiting", Map.of("rank", 3));
var page = directory.query(RoomDirectory.Query.group("pong"));
```

Create the directory during server initialization and publish the rooms intended for discovery.
Subscriptions use revisioned snapshots and deltas; a reset requires a fresh query. See
**Public room discovery** in the [framework services guide](./docs/framework-services.md) for pagination and cleanup.

### Typed replicated state

Player and room state can use schemas, visibility scopes, atomic revisions, snapshots and bounded
delta subscriptions. Define which fields are server-authoritative or owner-writable, and derive
visibility from authenticated identity and current room membership.

```java
var replication = api().enableStateReplication(10_000, 64 * 1024, 64);
var state = replication.createPlayer(player.getIdentity(), Map.of(
    "ready", new ReplicatedState.Definition(ReplicatedState.Type.BOOLEAN,
        ReplicatedState.Visibility.OWNER, true, 1)));
state.updateServer(Map.of("ready", false), -1);
```

Initialize the registry once at startup. Applications encode snapshots/deltas and send them through
their client protocol; ordinary entity property maps remain local. See
**Typed replicated state** in the [framework services guide](./docs/framework-services.md) for authorization,
revision conflicts, visibility and resynchronization.

## Response delivery

Use `Response.route(DeliveryRoute)` to select a delivery capability independently
of queue behavior. The default `RELIABLE` uses the current reliable path;
`PREFER_DATAGRAM` chooses an available authenticated Datagram path or falls back
before dispatch; `DATAGRAM_ONLY` skips recipients lacking an available Datagram
path. Failed or ambiguous sends do not retry on a different path. Explicit final
connection replies remain reliable and reject Datagram-only selection.

Use `Response.delivery(...)` to select how queued updates handle replacement, expiry and overflow.
Responses without delivery options retain their configured queue policy and FIFO behavior.

| Delivery mode | Behavior |
| --- | --- |
| `DeliveryOptions.important()` | Preserve FIFO order without expiry or replacement; signal capacity rejection. Queue admission policy still applies. |
| `DeliveryOptions.replaceable(key, lifetime)` | Replace an eligible unclaimed queued update with the same key and transport; optionally expire stale updates. |
| `DeliveryOptions.bestEffort(lifetime)` | Optionally expire stale updates; discard when capacity admission fails. Policy rejection remains separate from a full-capacity drop. |

```java
response().setContent(position).setRecipientPlayer(player)
    .route(DeliveryRoute.PREFER_DATAGRAM)
    .delivery(DeliveryOptions.replaceable("position:" + entityId, Duration.ofMillis(150)))
    .write();
```

`DeliveryOptions` contains only mode, replacement key and queued lifetime. Modes describe what
happens to queued messages; `OutboundQueuePolicy` independently decides whether to admit a packet.
The first packet with delivery options activates a default 1 MiB queued-payload byte bound.
The byte bound is currently runtime-owned, not a public Connection setter or
named XML option. The packet-count bounds are configurable in named XML. TTL begins when packet delivery options are
assigned during writing, including serialization/encoding time. Configuring `Response.delivery(...)`
earlier does not start that deadline. `ConnectionResponse.writeThenClose()` closes reliable Stream/Message recipients even if
its final packet is rejected or writing fails.

| Transport | Default admission rule |
| --- | --- |
| Datagram | Reject newly offered packets when current queue occupancy is at least 90%. |
| Stream | Remain eligible until the queue is full. |
| Message | Direct reliable Message writes use provider writability/backpressure checks. If a Message packet is explicitly passed through the queue policy, it remains eligible until full. |

No mode bypasses the Datagram cutoff or hard packet/byte bounds. Even `important()` Datagram packets can be
rejected by the admission policy. Send critical events over the appropriate reliable transport;
`important()` does not make Datagram delivery reliable. To change congestion admission, register an application
`OutboundQueuePolicy` implementation with `@Component` or `@Bean` in the bootstrap scan path and
an active profile. A custom policy can inspect the transport and delivery mode when needed.

The cutoff is evaluated against current occupancy before the policy admits a packet. For an
eligible replacement, the previous unclaimed packet is temporarily removed before policy
validation; a non-growing update can therefore reuse its slot without consuming reserved headroom.
If policy validation rejects it, the previous packet and its accounting are restored.

`OutboundQueuePolicy.applyPolicy(queue, packet, capacityExceeded)` receives a read-only `QueueView` and returns a `Decision` enum.
The queue supplies `capacityExceeded` after accounting for packet count, serialized bytes and any
eligible replacement. All Datagram-specific admission and silence rules live in
`DefaultOutboundQueuePolicy`; the queue applies decisions uniformly to every transport.

| Policy decision | Behavior |
| --- | --- |
| `ACCEPT` | Enqueue if hard bounds permit it; otherwise return a visible capacity rejection. |
| `REJECT` | Return a visible rejection, counted as capacity when a hard bound is exceeded, otherwise as policy. |
| `REJECT_SILENTLY` | Return the same rejection category without a rejection warning; counters remain active. |

Custom policies may return `ACCEPT` to allow Datagram packets above 90%, or choose visible/silent rejection for
any transport. No decision can bypass hard bounds. Decisions and admission results are enum
constants, so normal acceptance and rejection require no result allocation or congestion exception.

`put(packet)` returns the outcome for the writer to process. `putWithDelivery(packet)` delegates
to it and preserves the result. Both basic and enhanced delivery use the same admission path.

| Admission result | Writer behavior |
| --- | --- |
| `ENQUEUED` | Schedule the connection for writing. |
| `EXPIRED` | Skip the stale packet; expiry diagnostics apply. |
| `DROPPED` / `SILENTLY_DROPPED` | Count a capacity drop; warn only for `DROPPED`. |
| `POLICY_REJECTED` / `SILENTLY_POLICY_REJECTED` | Count a policy drop; warn only for `POLICY_REJECTED`. |

Expected policy and hard-capacity rejections never throw, for any transport or delivery mode.
The default policy silently rejects Datagram packets at 90% occupancy or a hard packet/byte bound; Stream capacity
rejections remain visible. Connection/network counters stay active; per-queue diagnostics remain
monitor-gated. Unexpected failures retain their existing error logging. Responses without options
retain basic FIFO behavior with no expiry or replacement and allocate neither delivery options
nor enhanced queue bookkeeping.

Construct delivery options with `new DeliveryOptions(mode, key, lifetime)`
or the supplied factories. Use an `OutboundQueuePolicy` for custom admission rules.

These modes govern queued-message behavior, not end-to-end acknowledgement or durable storage. Writer-claimed
packets cannot be replaced. The current direct reliable Message-channel output bypasses these queue semantics.
See **Queued delivery** in the [framework services guide](./docs/framework-services.md) for limits and transport support.

## Configuration overrides

Named provider options are resolved by their own schemas; runtime does not recreate provider-global worker, buffer or TLS settings. Shared connection queues have canonical connection-prefixed keys. See the [configuration manual](docs/configuration-overrides.md).


Pass program arguments as `--key=value` when launching TenIO. An override replaces the XML value for that run. It can also set a known shared property or application extension. Declare named transport and service endpoints in XML before overriding their settings. Keep the optional XML path as the first argument or pass `--config=path/to/server.xml`. With no path, TenIO uses its bundled configuration.

```text
--server-name="My Game" --server-address=127.0.0.1 --transport.game.port=8039 --profile=default,metrics
```

Forward `main(String[] args)` to `ApplicationLauncher.run(MyServer.class, args)`. In IntelliJ, put the options under **Program arguments**. See the [complete XML configuration manual](docs/configuration-overrides.md) for every property, valid ranges, defaults, provider options, TLS, tuning, deployment recipes, validation diagnostics, and embedded integrations.

## Built-in profiles

Set `profile` under the server's top-level `<Properties>`. Profile names are case-sensitive,
comma-separated, and selected at startup.

```xml
<Property name="profile">default,metrics,monitor,history</Property>
```

| Profile | Usage |
| --- | --- |
| `default` | Conventional baseline label used by the bundled configuration and examples. Selects application code explicitly annotated with this name. Unrestricted components and baseline server maintenance run under any profile. |
| `metrics` | Runs scheduled samples of connected players, traffic, and JVM metrics, plus a JVM deadlock scan. |
| `monitor` | Registers built-in system commands and opens the local admin window on a graphical desktop. A headless JVM skips the window. |
| `history` | Records connection disconnects, reconnect outcomes, and outbound queue pressure transitions for investigation. |
| `performance` | Five-second persistent performance samples; combine with `monitor` for historical charts. See [performance history](#performance-history). |

Application-defined profiles can be combined with these names. Annotation profile lists match any
of their listed names. An empty XML profile value selects unrestricted components. The XML profile
property must be present. Restart TenIO after changing it.

### TenIO profiles and host-managed beans

TenIO filters components before registering them. A component whose TenIO profile is inactive does
not receive TenIO events or commands, run TenIO scheduled methods, or participate in TenIO dependency
injection. For standalone components that TenIO owns, filtering also happens before construction.

In an embedded application, the host may already have created a component before TenIO applies its
profiles. Host-managed code can still inject and call that bean. Use a host condition when a feature
must also prevent bean creation or initialization side effects.

| Host | How to control bean creation |
| --- | --- |
| Spring Boot | Add Spring's `@Profile` alongside the TenIO registration annotation. |
| Micronaut | Add a Micronaut `@Requires` condition to the singleton. |
| Quarkus | Apply your CDI availability rules and supply only the selected instances through the `TenioComponents` producer. |
| Vert.x | Select the components in application code before constructing them and passing them to `TenioVerticle`. |

For a Spring-managed metrics handler, use both annotations if enabling the feature should control
both bean creation and TenIO registration.

```java
import com.tenio.spring.boot.annotation.EventHandler;
import org.springframework.context.annotation.Profile;

@Profile("metrics")
@EventHandler(profile = "metrics")
public final class MetricsHandler {
    // Implement the TenIO event interfaces this handler consumes.
}
```

Activate `metrics` in Spring and in the TenIO XML when using both annotations. The two profile
settings are independent.

### Metrics events

Built-in metrics jobs wait 60 seconds before the first run and use a 60-second interval.
Implement one or more of these interfaces from `com.tenio.core.handler.event` in an
`@EventHandler` to receive the snapshots.

| Server event | Handler interface | Data |
| --- | --- | --- |
| `FETCHED_CCU_INFO` | `EventFetchedCcuInfo` | Connected player count |
| `FETCHED_BANDWIDTH_INFO` | `EventFetchedBandwidthInfo` | Cumulative bytes, packets, and drops for reads and writes, including outbound policy and full-queue drops |
| `SYSTEM_MONITORING` | `EventSystemMonitoring` | CPU usage, memory figures, and platform thread count |

The deadlock scan reports through the server log.

```java
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.handler.event.EventFetchedCcuInfo;

@EventHandler(profile = "metrics")
public final class PlayerCountHandler implements EventFetchedCcuInfo {
  @Override
  public void onFetchedCcuInfo(int numberPlayers) {
    System.getLogger(PlayerCountHandler.class.getName())
        .log(System.Logger.Level.INFO, "Connected players " + numberPlayers);
  }
}
```

### Performance history

The `performance` profile samples JVM health, traffic rates, player/room/connection counts and command
execution into bounded rotating TSV archives under `logs/performance/`. The cadence belongs to
`PerformanceJob` and is independent of the `metrics` and `history` profiles.

Combine `performance` with `monitor` for a native Performance tab and use `performance 5` to load
the last five minutes. Archive queries run off the Swing event thread. Without `performance`,
the sampler and archive writer are not created. See
**Performance archives and native charts** in the [framework services guide](./docs/framework-services.md)
for retention, sampling fields and chart behavior.

### Monitor window and system commands

Start TenIO with `monitor` on a machine with a graphical desktop. The **Statistics** tab shows
live uptime, players, rooms, connections, and traffic. The **Players** tab plots the last 60 samples.
Enter a command in the field at the bottom and press Enter. Up recalls older commands and Down
moves forward or restores the text you were typing. `clear` clears the output and closing the window
leaves the server running.

![TenIO admin console showing server statistics and command output 1](assets/tenio-core-admin-console-1.jpg)
![TenIO admin console showing server statistics and command output 2](assets/tenio-core-admin-console-2.jpg)
![TenIO admin console showing server statistics and command output 3](assets/tenio-core-admin-console-3.jpg)

| Command | Usage |
| --- | --- |
| `help [all]` | Show inspection commands and preview up to 50 registered system commands. Add `all` for the full table. |
| `stats` | Refresh the Statistics tab. |
| `performance [minutes]` | Show retained performance samples. Requires `performance`; defaults to the last 60 minutes. |
| `connection <id>`, `room <id> [all]` | Inspect one physical Connection or Room. Connection details include inbound full rejections and outbound queue drops by reason. |
| `network pressure [all]` | Show queues at least 80% full and totals for both directions. Add `all` for the full table. |
| `limits [all]` | Show accepted and rejected requests for rate-limited client commands. |
| `history [id] [all]` | Show recent operational events, optionally for a single physical connection ID. Requires `history`. |
| `clear` | Clear the monitor's console output. |
| `info player [all]`, `info room [all]` | Preview ten players or rooms, or open the full table. |
| `unban <ip-address>` | Remove an address from the active connection ban list. |
| `server stop`, `server restart` | Shut down gracefully. Restart requires `-Dtenio.supervisedRestart=true` and a supervisor configured to relaunch on exit status 75. |

To add a system command, place a public handler in a scanned package. Extend
`AbstractSystemCommandHandler` and annotate it with `@SystemCommand`. The label is the first word
of the command, and the remaining words are passed to `execute`. Use `CommandUtility` to send text
back to the window. The system command manager is available in every profile. Set
`profile = CoreConstant.MONITOR_PROFILE` to create an application command only when `monitor`
is active. A command with no profile is created whenever its package is scanned.

```java
import com.tenio.core.bootstrap.annotation.SystemCommand;
import com.tenio.core.command.system.AbstractSystemCommandHandler;
import com.tenio.core.configuration.constant.CoreConstant;
import com.tenio.core.utility.CommandUtility;
import java.util.List;

@SystemCommand(label = "ping", profile = CoreConstant.MONITOR_PROFILE,
    description = "Check that the console is responding")
public final class PingCommand extends AbstractSystemCommandHandler {
  @Override
  public void execute(List<String> arguments) {
    CommandUtility.INSTANCE.showConsoleMessage("pong");
  }
}
```

Use `all` to open a scrollable snapshot for a long list. The default console output shows up
to 50 pressure rows, rate-limit counters, history events, or room members and reports when more
are available. Try `network pressure all`, `limits all`, `history 7 all`, or `room 42 all`.

### Operational history

`history` helps answer when a connection closed, the recorded reason, whether a reconnect succeeded,
and when its outbound queue crossed or recovered from the 80% pressure threshold.

| Startup configuration | Storage and access |
| --- | --- |
| `monitor,history` with a graphical desktop | The newest 1,024 events are kept in memory. Enter `history` or `history 7` to preview up to 50 matching events, or add `all` for the full table, with timestamps in the window's local time zone. |
| `history` without the window | TenIO writes a new `logs/history/tenio-history-*.tsv` file each run. The file contains UTC timestamps, instance and connection IDs, transport, event, and reason. It remains available after shutdown. |

File mode uses a bounded asynchronous write queue and no in-memory event archive. The server drains
pending writes during graceful shutdown and logs export failures. Keep or rotate the files according
to your deployment's retention policy.

## WebSocket transport

Declare a WebSocket port and choose the bind address in XML:

```xml
<Properties>
  <Property name="server-address">127.0.0.1</Property>
</Properties>
<Network>
  <Transports>
    <Transport name="websocket" provider="netty-websocket" port="8033">
      <Property name="ssl">false</Property>
    </Transport>
  </Transports>
</Network>
```

These sections belong inside the existing `Server` element. `server-address` applies to
TCP, UDP, WebSocket and HTTP listeners. Use `0.0.0.0` when remote clients must connect over IPv4.
Any HTTP upgrade path is accepted, so clients may use `ws://localhost:8033/websocket`.
The WebSocket listener is started only when its port is configured.

| Behavior | Default |
| --- | --- |
| Payload | One unprefixed TenIO binary packet per complete WebSocket message; ZeroMap or MessagePack according to the TenIO header. Text messages close with status 1003. |
| Fragmentation | Binary continuation frames are aggregated before decoding; each frame is limited to 64 KiB and a complete message to 1 MiB. |
| HTTP handshake | 16 KiB maximum HTTP body and a 10-second read timeout until upgrade succeeds. Invalid upgrades are rejected and closed. |
| Control frames | Ping receives a pong with the same payload; close receives a close reply. These frames do not create Player records. |
| Extensions | WebSocket compression extensions are not negotiated. TenIO packet compression is separate and must match the application codec. |
| Application lifecycle | The first binary packet requests a connection; subsequent packets use the normal authenticated Player processing. Ping frames do not replace an application heartbeat for idle-player checks. |
| Delivery options | Direct WebSocket writes do not use the Stream outbound queue's replacement or expiry semantics. |

For WSS, set the WebSocket provider's `ssl` property to `true`, point `-Dkeystore.file.path` to a JKS
keystore containing the server certificate and private key, and supply its password through
`TENIO_KEYSTORE_PASSWORD` (or `-Dkeystore.file.password`). The certificate must match the
hostname used by clients and be trusted by them. Missing or invalid TLS configuration fails
startup. Do not use test keys or disable certificate verification in deployed clients.
Application login and authorization remain required; an HTTP upgrade is not a player login.

## Java Client SDK

Use the official [TenIO Java Client SDK](https://github.com/congcoi123/tenio-java-client-sdk) to connect Java applications to TenIO servers. SDK **1.0.0** supports Java **7+**, manually registered event listeners, TCP/TLS, WebSocket, UDP and Zero/MessagePack payloads. It integrates with console applications, Swing, LibGDX and other Java frameworks. The server requires Java 21 or later.

Add the SDK dependency to your **client application's** `pom.xml`:

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-client</artifactId>
    <version>1.0.0</version>
</dependency>
```

Maven downloads it from [Maven Central](https://central.sonatype.com/artifact/io.github.congcoi123/tenio-client/1.0.0); no custom repository or local SDK build is required. The client does not need Core or Engine as runtime dependencies. Use matching client and server packet framing and application message contracts.

See the [SDK README](https://github.com/congcoi123/tenio-java-client-sdk#readme) for connection setup, listener registration and event pumping.

## Standalone and Framework integrations

### Standalone Java application

The standalone entry point is `ApplicationLauncher.run(MyServer.class, args)`.
The runtime module supplies framework networking and bootstrap; no Spring Boot,
Micronaut, Quarkus or Vert.x framework is required. The executable application
owns its main class. Preserve the application classpath (including
runtime module dependencies); do not try to execute the parent POM or a thin
runtime JAR as a self-contained executable.

```java
package com.example.game;

import com.tenio.core.ApplicationLauncher;
import com.tenio.core.bootstrap.annotation.Bootstrap;

@Bootstrap
public final class MyServer {
    public static void main(String[] args) {
        ApplicationLauncher.run(MyServer.class, args);
    }
}
```

The process-level launcher tests exercise this contract in separate JVMs.
For the complete public build, run `mvn clean verify checkstyle:check` from the
repository root.

Run TenIO inside the application framework you already use. The adapters connect the host's startup and shutdown lifecycle to TenIO. The adapters use the matching `tenio-runtime` version. The tables list the framework versions configured by the adapter POMs. See [validation](docs/validation.md#application-integration) for the scope of each build.

### Framework integrations

### Spring Boot

`tenio-spring-boot-starter` starts TenIO with the Spring application context. Its composed annotations let Spring discover TenIO handlers and inject services into their constructors. Import the class-level wrappers from `com.tenio.spring.boot.annotation`. Startup validation reports directly annotated Core components that lack a Spring bean.

| TenIO Spring Boot Starter | TenIO Core dependency | Spring Boot | JDK |
| ------------------------- | --------------------- | -------------------- | ------------ |
| `2.0.0`          | `2.0.0`      | `4.2.0`              | `21`         |

[Integration manual](integrations/spring-boot/README.md)

### Micronaut

`tenio-micronaut` starts TenIO with the Micronaut application context and registers Micronaut-managed handlers.

| TenIO Micronaut Adapter | TenIO Core dependency | Micronaut | JDK |
| ----------------------- | --------------------- | ------------------ | ------------ |
| `2.0.0`        | `2.0.0`      | `4.9.4`            | `21`         |

[Integration manual](integrations/micronaut/README.md)

### Quarkus

`tenio-quarkus` starts TenIO in a Quarkus JVM application and registers handlers created by CDI.

| TenIO Quarkus Adapter | TenIO Core dependency | Quarkus    | JDK |
| --------------------- | --------------------- | ------------------- | ------------ |
| `2.0.0`      | `2.0.0`      | `3.33.5` (JVM mode) | `21`         |

[Integration manual](integrations/quarkus/README.md)

### Vert.x

`tenio-vertx` runs TenIO as a verticle and starts and stops it on Vert.x worker threads.

| TenIO Vert.x Adapter | TenIO Core dependency | Vert.x | JDK |
| -------------------- | --------------------- | --------------- | ------------ |
| `2.0.0`     | `2.0.0`      | `5.0.12`        | `21`         |

[Integration manual](integrations/vertx/README.md)

## Guides and examples

- [Transport data flow](docs/transports/data-flow.md): inbound framing, admission, command execution and outbound delivery.
- [Framework services guide](./docs/framework-services.md): command execution, recovery,
  response delivery, performance history, room discovery and replicated state.
- [Server initialization example](./docs/examples/ApplicationFeatures.java): room discovery and replicated state setup.
- [Room command example](./docs/examples/ReadyCommand.java): ordered room mutation and state snapshots.
- [Reconnection guide and runnable examples](docs/reconnection.md): application-managed retry, token-based recovery, configuration and lifecycle diagrams.
- [Recovery policy example](./docs/examples/SnapshotRecovery.java): application handshake and recovery delivery.
- [Validation](./docs/validation.md): regression coverage, integration checks and benchmark scope.
- [Benchmarks and headless workloads](benchmarks/README.md): reproducible pressure tests,
  workload commands, and measured results.

## Requirements
Java 21+

## Dependencies
- HTTP [Jetty](https://eclipse.dev/jetty)
- Websocket [Netty](https://netty.io)



## License
TenIO is available under the [MIT License](./LICENSE).

## Contributing
See the [checklist](./CHECKLIST.md) and [contribution guide](./CONTRIBUTING.md).

## Installation
### Build from source

`tenio-core` is the root Maven parent. Applications depend on `tenio-runtime`
2.0.0 and add `tenio-cluster` 2.0.0 when private peer messaging is needed.
The reactor builds eight JARs, including Cluster. Build matching source
artifacts in an isolated Maven repository and use that repository for consumers.

For an isolated build from the repository root:

```cmd
set "TENIO_M2=%TEMP%\tenio-build-%RANDOM%-%RANDOM%"
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" install
```

If TenIO Common 1.1.0 is not already resolvable, install its pinned checkout
into that same isolated Maven repository first.

The source-built dependency, using that cache for the consumer, is:

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-runtime</artifactId>
    <version>2.0.0</version>
</dependency>
```

GitHub
```sh
$ git clone https://github.com/congcoi123/tenio-core.git
```

> Happy coding !

# TenIO object lifecycle

This guide describes the framework's ownership and cleanup contracts. Application
state (gameplay, persistence and authentication credentials) remains the
application's responsibility.

## Ownership overview

```mermaid
flowchart TD
    S[Server] --> L[Named transport listeners]
    L --> C[Physical Connections]
    S --> P[Registered Players]
    P --> I[Internal Player incarnation]
    I -. current binding: 0 or 1 .-> C
    C -. optional authenticated Datagram path .-> D[Datagram sender/address]
    S --> R[Registered Rooms]
    R --> M[Room-owned membership, roles and slots]
    S --> H[Channels]
    M -. retains the original Player reference .-> P
    P -. zero or more subscriptions .-> H
    S --> F[Framework services]
```

- A Player is the public authenticated participant. Identity is application-defined;
  an incarnation identifies one admitted lifetime. Player owns the admitted lifecycle. The opaque `Player.getIncarnationId()` is optional before login
  and after permanent close; it is not an authentication token or a durable cross-process ID.
- A Connection is physical and replaceable. It may have no Player before authentication.
- Each room stores its members, roles and slots. The server configures and registers custom rooms through the Room contract. Channels reference Players for subscriptions.
- The server Player registry owns login and recovery configuration. Room joins, role changes and leaves preserve authentication and the current physical association.
- Internal binding generation is separate from identity and incarnation. Both are
  needed to fence old commands, responses and close callbacks.

## Lifecycle synchronization

Player publication, connection association and retirement use a shared internal
identity-scoped guard. Different Player instances with the same identity share
that guard; an application locking a Player object does not hold the framework
guard. Unrelated identities have independent locks, and a lock entry is removed
when the last holder or waiter releases it. Registry removal checks the exact
registered instance atomically, so stale cleanup cannot remove a later login.
The identity guard is acquired before the registry or connection association
lock. Physical close is performed outside the lifecycle transaction when it may
invoke cleanup callbacks.

Application state is separate: use a dedicated state lock or ordered application
mutation context for snapshots, mutations and broadcasts. Do not rely on an
application-held Player or Room monitor to synchronize framework operations.

## Server and provider lifecycle

```mermaid
stateDiagram-v2
    [*] --> Configuration
    Configuration --> Failed: invalid or unavailable provider
    Configuration --> BoundInactive: validated configuration and bind
    BoundInactive --> Running: handlers and services ready; activate
    BoundInactive --> Failed: startup failure; release partial resources
    Running --> Stopping: shutdown requested
    Stopping --> Stopped: stop dispatch and retire resources
    Failed --> [*]
    Stopped --> [*]
```

Validate named listener configuration, provider availability, addresses and
options before activation. Named startup uses only its resolved plans, and a
Stream bind failure aborts startup and releases the other owned endpoints
without disturbing the current port owner. HTTP verifies its configured
address and port before readiness. A provider whose HTTP initialization fails
is retired before reporting the original failure. A failure during normal HTTP
retirement is logged and cleanup continues for the remaining endpoints.
Providers own physical I/O. Stream, Message and
Datagram capabilities are not additional authenticated Players. A provider can
bind inactive and activate only when framework setup permits it. Core
TenIO supports independently named Stream, Message and Datagram listener
instances and one HTTP service. Each reliable listener has an exact provider
owner and distinct reliable port. Datagram listeners have their own distinct
bound endpoint and a validated OR set of eligible named Streams. The topology
gate opens only after all requested binds succeed; rollback withdraws companion
availability and closes partial listeners. The current Player owns at most one
primary reliable Connection and optional authenticated companion.

```mermaid
flowchart TD
    Plans[Validate named Stream plans] --> Bind[Bind each Stream provider instance]
    Bind --> All{All Stream binds succeeded?}
    All -->|Yes| Publish[Publish exact endpoint owners]
    Publish --> Admit[Open shared Stream admission gate]
    All -->|No| Rollback[Close partial Stream endpoints]
    Rollback --> Abort[Abort startup and stop other services]
    Admit --> Close[Close gate and retire each endpoint on shutdown]
```

The Stream provider may physically accept a socket during bind; the closed
topology gate rejects that peer before a runtime Connection or application
route is created. Message admission joins the shared topology gate; Datagram scopes are bound, then activated and withdrawn during rollback. The gate does not imply a cross-provider distributed transaction.


Named configuration carries provider worker, buffer and TLS options directly in each validated listener plan. Datagram receive sizing belongs to the provider schema; application admission and outbound delivery use separate shared configuration keys. Player registration checks capacity under the same lock as publication. Retained players continue to occupy their registration until removal.

On shutdown, stop dispatch, emit server teardown, close admission with a bounded wait, stop maintenance and recovery
services, close network listeners and physical resources,
then close remaining incarnation records and clear those closed references from the final Player snapshot. Standalone operation does not require
TenIO Cluster. Cluster is optional and requires explicit configuration and
the corresponding event implementation.

## Application execution lifecycle

See the [transport data flow](../transports/data-flow.md) for the complete input and response pipeline.

    Decoded input
      |-- Initial login / companion auth -> bounded virtual admission -> lifecycle / recovery
      |       (Capacity exceeded -> refuse only new reliable Connection or Datagram access)
      +-- Authenticated -> shared Player incarnation lane -> exact generation check
                  |-- Event mode -> EventReceivedMessageFromPlayer
                  +-- Command mode -> annotated handler
                  (Mailbox exceeded -> reject only new request; EventPlayerRequestRejected)

Connection has no decoded request queue or permanent application consumer.
The common execution service preserves Player ordering, with Room or concurrent
lanes for opted-in commands, and refuses admission when bounds are reached.
A stale generation cannot retarget its work to the replacement. Event mode and
automatic commands are alternative routes: do not invoke both for one input.

## Admission resource lifetimes

The admission gates limit different resources and are not interchangeable:

```mermaid
flowchart TD
    A[Incoming physical connection] --> B{Provider listener capacity}
    B -->|Full| X[Provider refusal]
    B -->|Available| C{IP policy and concurrent connections}
    C -->|Refused| Y[Peer metadata event and immediate close]
    C -->|Allowed| D[Registered Connection, no Player yet]
    D -->|Initial decoded request| E{Shared live admission task capacity}
    E -->|Full| Z[Refusal event, optional final reply then close]
    E -->|Accepted| F[Login or recovery on virtual thread]
    F -->|New Player| G{Registered Player capacity}
    G -->|Full| Z
    G -->|Actual registration succeeds| H[Registered Player with current Connection]
    F -->|Validated recovery| H
    I[Datagram companion access request] --> E2{Same shared live admission capacity}
    E2 -->|Full| J[Drop before validation, Datagram refusal event]
    E2 -->|Accepted| K[Validate and associate companion]
```

- Provider physical capacity belongs to one named listener and lasts until route retirement.
- Per-IP Connections are counted by the default filter from pre-registration address reservation
  until retirement or registration rollback. They include connections not yet authenticated.
- One shared live task slot is held from admission through completion of initial login, recovery
  or Datagram authentication, even while the callback waits on I/O. It is not held for the
  connection's or Player's lifetime and is not used by established application commands.
- Registered Player capacity lasts until that Player is removed. Retained detached Players and
  connectionless bots also count. Recovery of an existing Player does not create another registry
  entry. A successful admission callback does not reserve a Player slot.
- After registered refusal, a synchronous final reliable response via `writeThenClose()`
  transfers closure to the writer; otherwise the runtime closes the connection after the callback.
  Address refusals and unvalidated Datagram access have no application response path.

See the [configuration manual](../configuration-overrides.md#which-resources-count-toward-each-limit)
and [refusal event guide](../framework-services.md#connection-admission-refusals).

## Connection lifecycle

The runtime registers the exact provider facade after successful address admission. The StreamIngress component receives ordered bytes for the current Connection and retains only framing and application admission logic. The physical socket, selector key and native retirement belong to the transport provider, not the runtime Connection or connection manager.


```mermaid
stateDiagram-v2
    [*] --> INITIALIZED
    INITIALIZED --> ACTIVATED
    INITIALIZED --> TERMINATED: rejected or failed admission
    ACTIVATED --> TERMINATED: closed or primary receive timeout
    TERMINATED --> [*]
```

The runtime Connection state is INITIALIZED, ACTIVATED or TERMINATED. The
provider-side physical facade independently tracks OPEN, CLOSING and CLOSED.
Admission is distinct from authentication; a provider’s Message-channel negotiation precedes the
first complete binary message that initiates framework admission. An address
policy refusal emits `EventConnectionEstablishedResult` with a typed
`ConnectionAdmission` and immutable refused-peer metadata, but without a live
Connection or initial application message. The same `isRefused()` predicate identifies
all refusals. Admission outcomes for a registered connection carry the Connection and
the initial request; server Player capacity or live admission concurrency refusal allows
a final reply before closing only the new Connection. Datagram admission saturation
reports the existing validation result with no resolved Player and an empty typed companion;
it does not close an existing reliable Connection.
The event is not an upgrade veto
or a universal counter for login rejection, malformed frames, or provider
capacity failures. Successful recovery remains a separate Player lifecycle event.

When configured, the primary receive timeout checks authenticated Stream and
Message Connections. Reliable application input renews that Connection's deadline;
Datagram and outbound activity do not. Expiration closes the exact stale Connection,
not a replacement bound to the same Player. The normal connection-close and
Player recovery policy handles the result. See the [configuration manual](../configuration-overrides.md#primary-connection-receive-timeout).

```mermaid
stateDiagram-v2
    [*] --> NONE
    NONE --> DOING: authentication initiated
    DOING --> DONE: binding published
    NONE --> CLOSING: close
    DOING --> CLOSING: close or rejection
    DONE --> CLOSING: close or replacement
    CLOSING --> [*]
```

The Player's primary route is a `ReliableConnection` (Stream or Message).
`getDatagramConnection()` is empty before companion authentication; a present
`DatagramConnection` owns its immutable sender/peer association.
Its `isAvailable()` is advisory and distinct from presence. The common
`Connection` interface has no Player lifecycle or routing identifier.
See the [contract hierarchy](../transports/README.md#2-player-and-physical-connection).

```mermaid
stateDiagram-v2
    [*] --> Absent
    Absent --> Attached: successful validated association
    Attached --> Unavailable: sender unavailable for same owner
    Unavailable --> Attached: sender available and same active owner
    Attached --> Retired: reliable owner closes or is replaced
    Unavailable --> Retired: reliable owner closes or is replaced
    Retired --> [*]
```

A retained reference to a retired Datagram connection cannot reactivate it.
A new reliable connection has no companion until it authenticates a fresh
association. Retirement removes only the exact associated identifier; it
does not remove a replacement's association or close the shared listener.

Connection association status is separate from physical state. The current
binding token is exact to the connection and incarnation. A stale close must
not unregister a newer binding or remove its Player. Datagram companion access
is authenticated separately and does not create another Player. The provider
owns physical close; queues, address accounting and runtime connection indexes
are released by their corresponding runtime cleanup paths.

## Player and authenticated incarnation

```mermaid
stateDiagram-v2
    [*] --> Unpublished
    Unpublished --> Active: approved login and publication
    Unpublished --> Removed: failed publication
    Active --> Detached: eligible connection loss
    Detached --> Recovering: validated recovery claim
    Recovering --> Active: successful rebind
    Active --> Active: authorized replacement
    Recovering --> Detached: claim aborted while retained
    Detached --> Removing: grace expires or logout
    Active --> Removing: permanent logout, kick, ban, idle cleanup
    Recovering --> Removing: terminal recovery failure or logout
    Removing --> Removed: cleanup and unregister
    Removed --> [*]
```

The states above describe Player behavior, not an enum that replaces the
application-defined PlayerState. The internal incarnation has only ACTIVE, RECOVERING and CLOSED states; a detached
incarnation may remain ACTIVE. It is created only after approved login, so there is
no separate pre-authentication incarnation or public closing state.
A server-side login creates a registered Player and incarnation without a physical
owner. It does not start a reconnect timer merely because there is no connection.

Login publishes incarnation and binding before EventPlayerLogin. Publication
failure must not retain an incomplete incarnation or accidentally remove a
different Player with the same identity. Application properties belong to
Player; the internal incarnation is not a second public entity. It contains only
its opaque identifier, immutable Player identity and lifecycle state. The registry
publishes a single immutable physical binding per ownership generation, which can
be reused for reads and exact-generation validation without creating a new binding.

Permanent logout revokes recovery, detaches the captured owner, removes room and
channel membership, replication and discovery records, emits disconnection as
appropriate, closes the exact incarnation, and removes/cleans Player. Cleanup
must not affect newer ownership. A fresh login may have the same canonical
identity, but it does not inherit the previous incarnation or old queued work.

## Recovery lifecycle

See the [reconnection and recovery guide](../reconnection.md) for the application-managed
and token-based handshake sequence diagrams, XML, event responsibilities and runnable examples.
The state machine below describes token enrollment and expiry.

```mermaid
stateDiagram-v2
    [*] --> Enrolled: issue after login
    Enrolled --> Window: eligible disconnect
    Window --> Claimed: validate token and cursor
    Claimed --> Enrolled: attach, restore state, rotate token
    Claimed --> Revoked: terminal failure
    Window --> Expired: grace deadline
    Enrolled --> Revoked: logout or shutdown
    Window --> Revoked: explicit permanent removal
    Expired --> [*]
    Revoked --> [*]
```

Only Players enrolled by RecoveryManager.issue use the policy grace period
(default 30 seconds). Unenrolled Players use keep-player-on-disconnection
(default false). If retained, max-player-idle-time defaults to 180 seconds;
zero disables that idle timeout. Cleanup is periodic and may occur after the
exact deadline. Idle maintenance can end a recovery window earlier; configure
its timeout accordingly. An invalid or expired presented token must not silently
become ordinary login. Explicit logout, kick, ban and shutdown do not start a
recovery window.

| Scenario | Player | Incarnation | Binding | Command lane |
| --- | --- | --- | --- | --- |
| New authenticated login | New | New | New if networked | New |
| Server-side login | New | New | None | New |
| Eligible disconnect | Retained | Same | Detached | Same |
| Successful recovery / switch | Same | Same | New generation | Same |
| Permanent logout | Removed | Closed | Detached | Retired work fenced |
| Fresh login, same identity | New | New | New if networked | New |

## Room and membership lifecycle

```mermaid
stateDiagram-v2
    [*] --> Configuring: reserve ID and capacity
    Configuring --> [*]: configuration failed; release reservation
    Configuring --> Registered: publish configured room
    Registered --> Occupied: join participant or spectator
    Occupied --> Occupied: join, leave, switch roles
    Occupied --> Registered: last player leaves
    Registered --> Removing: explicit removal or eligible empty cleanup
    Occupied --> Removing: explicit removal
    Removing --> Removed: leave remaining members; release discovery and replication
    Removed --> [*]
```

Room state is application-defined. A Player belongs to at most one Room;
join validates membership, capacity, credentials and role. Leave clears
membership and participant slot, and clears the owner if the owner leaves.
Membership snapshots publish the member and role lists together. Old snapshots
retain their list contents while each Player remains a live reference.
Role switches preserve membership and check the target role capacity before an
explicit participant slot. Both directions share `TARGET_ROLE_FULL`; an invalid
or occupied explicit participant slot produces `TARGET_SLOT_UNAVAILABLE` instead.
See [room role switching](../framework-services.md#room-role-switching).
RoomRemoveMode.WHEN_EMPTY permits periodic removal only when the room is empty
and its non-null state reports idle. NEVER_REMOVE disables automatic removal
but does not veto explicit removal. Removing a Room does not log out Players.
Eligible disconnection retains memberships until permanent removal.

## Channel and subscription lifecycle

```mermaid
stateDiagram-v2
    [*] --> Registered: unique channel ID
    Registered --> Registered: subscribe, broadcast, unsubscribe
    Registered --> Removing: removeChannel
    Removing --> Removed: unregister and clear subscribers
    Removed --> [*]
```

A Player may subscribe to many Channels. Membership snapshots are immutable. Repeated subscription of the current member does not emit another event. A retained Channel handle cannot change the membership of a newly registered Channel. Channel creation emits the created
event; removal unregisters the Channel, emits its removal event, and removes
subscribers. Eligible recovery retains subscriptions. Permanent Player removal
unsubscribes from all Channels. Channel removal does not destroy Players.

## Response and command ownership

```mermaid
sequenceDiagram
    participant App
    participant P as Player incarnation
    participant C1 as Original Connection
    participant C2 as Replacement Connection
    App->>P: Address Player and capture binding generation
    C1-->>P: Disconnect
    C2->>P: Valid recovery; bind new generation
    App->>P: Dispatch previously addressed response
    P-->>App: Stale generation; do not retarget
    App->>P: Address fresh application response
    P->>C2: Dispatch to captured current generation
```

Use ordinary Player-addressed Response for authenticated application messages.
Use ConnectionResponse for pre-authentication, recovery handshake, replacement
notification and final physical replies. The two target modes must not mix.
Old synchronous command/event callbacks keep their admitted generation even
when they construct a response after replacement. Independently scheduled work
does not inherit that scope; it must capture a response before crossing the
async boundary, or intentionally address a fresh current Player. Detached
responses do not automatically become replayable network messages; use recovery
policy explicitly. Server-side notification without a Connection is not a send.

DeliveryRoute chooses RELIABLE (default), PREFER_DATAGRAM, or DATAGRAM_ONLY,
independently of DeliveryOptions' queue mode, replacement key and expiry.
Reliable allows current Stream or Message. Datagram preference falls back only
before dispatch if no eligible path is available; Datagram only skips absent
paths. Final ConnectionResponse writes use reliable delivery and reject
Datagram-only selection. Local write completion is not remote processing or
durable acknowledgement. A failed or uncertain send must not duplicate work
by switching paths.

### Outbound path ownership

```mermaid
flowchart TD
    A[Captured current physical Connection] --> B{DeliveryRoute}
    B -->|Reliable| R[Reliable path]
    B -->|Prefer Datagram| C{Datagram available?}
    C -->|No| R
    C -->|Yes| D[Datagram path]
    B -->|Datagram only| E{Datagram available?}
    E -->|No| X[Skip]
    E -->|Yes| D
    R --> O{Exact endpoint owner}
    D --> O
    O -->|None| X
    O -->|Multiple| F[Reject ambiguous ownership]
    O -->|One| W[Endpoint packet framing and dispatch]
    W -->|Rejected or uncertain| N[No alternate-path retry]
    W -->|Final reliable write| Z[Retire exact Connection]
```

ReliableConnection reports reliable-route capability; the optional DatagramConnection reports its own availability.
A Datagram association alone does not establish an available sender: the peer
address and bound, nonblocking sender must still exist. Response preparation
chooses the path once for the captured binding. The router has no protocol-name
switch, and the owning endpoint rechecks exact physical identity before the
offer. Each reliable connection has its own queue, shared by its reliable and authenticated
Datagram output. Both endpoints use the same serialized route dispatcher. Stream writes ordered
framed bytes; Message writes complete payloads. The dispatcher waits for local completion before
claiming the next packet. Replacement discards pending updates and preserves the in-flight
write and any admitted final reply. Losing the selected path after
preparation is not a reason to redirect or retry. Multiple same-capability named
listeners are supported; native multiplexing remains a separate provider capability.

## Maintainers

Update this guide and its diagrams in the same change as any ownership,
admission, cleanup, state transition or response-routing change. The source of
truth is the current Player/Connection contracts, PlayerOwnership,
PlayerLifecycleManager, PlayerIncarnationRegistry, ConnectionBinding,
RuntimeServerApi, ConnectionLifecycle, DefaultPlayer, DefaultRoom, ChannelManager,
recovery policy/manager, and the provider lifecycle contracts. Preserve runtime
race tests, same-identity fresh-login fencing, stale command/reply checks,
server-side login and cross-transport packaged acceptance. Keep proposed
features separate from implemented guarantees.

## Optional peer service

Cluster selects the active responder and validates provider settings before binding.
Core publishes readiness after application startup and closes the peer service during
startup rollback or shutdown. See the [Cluster guide](../cluster.md).

> Happy coding !

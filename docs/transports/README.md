# Stream, Message and Datagram relationships in TenIO

This guide describes the delivery model of TenIO. It complements
the [lifecycle guide](../lifecycle/README.md), the [XML configuration manual](../configuration-overrides.md),
[framework services](../framework-services.md) and the [complete data flow](data-flow.md).

## 1. Delivery semantics, not protocol names

| Kind | Transport boundary | Delivery semantics | Built-in provider | Intended use |
| --- | --- | --- | --- | --- |
| Stream | Continuous byte sequence | Reliable, ordered within that stream while usable; no inherent application packet boundaries | NIO TCP (`nio-tcp`) | Authentication, ordered commands, inventory, chat, durable state |
| Message | Complete transport message | Current Message providers require a reliable message channel; boundaries are preserved | Netty WebSocket (`netty-websocket`) | Browser login, reliable game messages |
| Datagram | One complete packet | Unreliable: may be lost, duplicated or reordered; bounded local send only | NIO UDP (`nio-udp`) | Position snapshots, transient observations and replaceable state |

For Stream, runtime framing reconstructs application packets even when a read
contains only a prefix, or several packets. Message providers reassemble their
transport fragments and pass a complete payload to runtime. Datagram providers
deliver a full packet or report a drop; truncated input is never decoded as a
complete request. Transport completion is not remote application acknowledgement.
Do not assume ordering across different physical connections or delivery paths.

The provider ID identifies an implementation; `TransportKind` describes its
delivery boundary; the listener name identifies one configured instance of a
provider. Two listeners may share both the provider ID and the kind without
sharing a port, admission capacity or physical connection owner.

```mermaid
flowchart LR
    Game["game :8032<br/>Stream listener"] --> TCP["nio-tcp provider factory"]
    TCP --> Stream["STREAM: ordered bytes"]
    Web["web :8033<br/>Message listener"] --> WS["netty-websocket"]
    WS --> Message["MESSAGE: complete messages"]
    Motion["motion :20004<br/>Datagram listener"] --> UDP["nio-udp"]
    UDP --> Datagram["DATAGRAM: complete unreliable packets"]
    Motion -. "OR: depends-on = game,web" .-> Game
    Motion -. "OR" .-> Web
```

This is the recommended named topology: one game Stream, one motion Datagram
companion and one web Message listener. A separate spectator listener is optional;
spectator permissions belong to the application, not the listener. Multiple named
Stream, Message and Datagram listeners can share implementation IDs, with separate
physical owners. HTTP remains an optional separate service, not a Player route.

## 2. Player and physical Connection

A registered authenticated Player owns one current incarnation. Its current
reliable Connection is replaceable; a bot or eligible temporarily disconnected
Player has no physical Connection. A physical Connection can exist before login.
Only successful authentication creates or associates the Player. Each current
reliable Connection is Stream **or** Message, not a simultaneous collection of
provider-specific slots.

```mermaid
flowchart TD
    Player["Player: identity + incarnation + game state"] -->|zero or one current| Conn["Reliable Connection"]
    Conn -->|one kind| Stream["Stream: one ordered byte stream"]
    Conn -->|or| Message["Message: complete reliable messages"]
    Stream -->|optional, separately authenticated| Dgram["Datagram route"]
    Dgram --> Scope["Exact configured companion listener scope"]
    Message -->|optional, separately authenticated| Dgram
```

The arrows to Stream and Message are alternatives. A named Datagram listener is
not an independently authenticated Player and does not replace the reliable
Connection. It supplies an optional return route attached to one exact
authenticated physical incarnation. A named dependency authorizes the *listener
relationship*, not the individual client's peer address.

```mermaid
classDiagram
    Connection <|-- ReliableConnection
    ReliableConnection <|-- StreamConnection
    ReliableConnection <|-- MessageConnection
    Connection <|-- DatagramConnection
    Player "1" --> "0..1" ReliableConnection : current
    ReliableConnection "1" --> "0..1" DatagramConnection : authenticated companion
    class Connection {
      +getId() long
      +getTransportKind() TransportKind
      +getRemoteAddress() SocketAddress
      +isActivated() boolean
    }
    class ReliableConnection {
      +getDatagramConnection() Optional
      +close()
    }
    class DatagramConnection {
      +getRoutingId() int
      +getReliableConnection() ReliableConnection
      +isAvailable() boolean
    }
```

| Contract | Responsibility |
| --- | --- |
| `Connection` | Common physical route metadata only; no Player authentication, protocol-specific state or closing behavior. |
| `ReliableConnection` | Primary authentication, lifetime, reliable receives, close and final reliable replies. Returns an optional authenticated companion. |
| `StreamConnection` | Reliable continuous ordered bytes; runtime framing reconstructs complete packets. |
| `MessageConnection` | Discrete reliable messages, preserving provider message boundaries. |
| `DatagramConnection` | Immutable authenticated peer and routing identifier; borrows the shared listener, has independent route availability and an exact reliable owner. |

A Datagram route has its own locally unique ID (`getId()`), distinct from its on-wire
routing identifier (`getRoutingId()`). The existing integer `u` field in packets is unchanged. It is not independently registered as a Player-admission
connection, and does not add a Player, reset reliable idle time, or close the
shared listener. Traffic accounting continues to aggregate by the owning
reliable connection. A temporarily unavailable sender does not remove a
valid association, and retirement fences the exact companion.
The runtime allocates each nonnegative routing ID at most once. When the
space is exhausted, new requests receive `ROUTING_ID_EXHAUSTED` with no
companion. Existing verified routes remain available.


## 3. Configuration pairing

Recommended XML inside a `Server schemaVersion="2"` element:

```xml
<Network>
  <Transports>
    <Transport name="game" provider="nio-tcp" port="8032"/>
    <Transport name="motion" provider="nio-udp" port="20004" depends-on="game,web"/>
    <Transport name="web" provider="netty-websocket" port="8033"/>
  </Transports>
</Network>
```

Players admitted by game or web can authenticate a motion association. Native
clients may open the additional Datagram socket; Web browsers cannot open raw UDP
sockets and use their reliable Message route alone. The server verifies that the observed
Datagram and reliable peer addresses match; deployments using a reliable proxy must
preserve compatible peer identity or omit the companion. All authenticated
Players still have at most one current primary reliable Connection.

For an optional second Stream listener named game2, use the same provider on a
different port and declare `depends-on="game,game2,web"` on motion:

```mermaid
flowchart LR
    G1["game :8032"] -. "OR" .-> M["motion :20004"]
    G2["game2 :8035"] -. "OR" .-> M
    W["web :8033"] -. "OR" .-> M
    G3["other :8036"] -. "depends-on" .-> O["other-motion :20005"]
```

The comma-separated list gives **OR** eligibility: authentication through either
game, game2 or web qualifies for motion, not all of them. Every listed dependency must exist,
be enabled and be compatible before binding. Duplicate names and assigning one
reliable listener to two companions are rejected. Each Datagram listener retains its own
bound identity; an association forged against a different listener is rejected,
even from the same peer address with a known routing ID. Reconnecting on another
eligible reliable listener requires authenticating the new association; the old connection
generation remains invalid. A second association cannot replace an existing routing ID on the same physical connection.
Unscoped senders and retired scopes cannot attach. Removal checks the exact physical owner before updating the registry.

The shared Datagram's effective receive limit is the strictest limit returned
by the provider schema for all eligible peers. For example, 1024 and 4096 byte
NIO Stream reader buffers select a 1024 byte shared Datagram ceiling. A separate
companion for only the second Stream selects 4096. The NIO UDP max-payload-bytes option bounds either reliable kind. Independent providers own
their receive-limit rule; runtime does not interpret NIO-specific options.
Reliable listeners and HTTP require distinct ports. A Datagram can use the
same numerical port as a reliable listener but not another enabled Datagram.
See the [configuration manual](../configuration-overrides.md).

## 4. Admission, association and cleanup

```mermaid
sequenceDiagram
    participant Client as Client
    participant Stream as Named reliable listener
    participant Core as Runtime / Player lifecycle
    participant DG as Datagram companion
    Client->>Stream: Establish reliable physical connection
    Stream->>Core: Register exact Connection with named listener scope
    Client->>Core: Login or eligible recovery on reliable route
    Core-->>Client: Login response and optional companion advertisement
    Client->>DG: Datagram access request
    DG->>Core: Complete packet, exact listener scope and observed peer
    Core->>Core: Validate application credentials, current owner, scope and peer
    alt Authorized and compatible
        Core-->>Client: Association result and routing ID over reliable route
        Client->>DG: Datagram with routing ID
        DG->>Core: Verify scope, current association and observed peer before dispatch
    else Wrong scope, stale owner or invalid credentials
        Core-->>Client: Reject association as appropriate
    end
    Client->>Stream: Disconnect or replace reliable route
    Stream->>Core: Retire exact physical Connection and associated routing ID
    Core->>Core: Keep eligible Player incarnation or remove it per lifecycle policy
```

At login, use `ServerApi.getDatagramPort(connection)` to obtain the optional
currently available companion port for that exact active, registered Connection.
The application may include that port in its own reliable login response.
The port lookup does not create an association,
authorize a remote address or imply successful delivery. The subsequent
application Datagram access-validation event must authenticate the peer, and
runtime validates that its current reliable Connection belongs to the exact
paired listener scope. The scope object is unique to the actual bound server
lifecycle: recreating a listener with the same name or port does not resurrect
an earlier association.

`ReliableConnection.getDatagramConnection()` returns an empty Optional
before successful access validation. From the Player use
`player.getConnection().flatMap(ReliableConnection::getDatagramConnection)`.
If present, the companion's
`isAvailable()` reports whether a send may be attempted. Both are distinct
from the configured dependency and advertised port. A known routing ID without the
expected scope and remote endpoint is insufficient. Retirement removes the exact
physical association; a replacement Connection is authenticated separately.
Reconnection can retain the Player but cannot silently reuse the old physical
Datagram association. Connectionless packets do not extend the optional primary
Stream or Message receive timeout; only reliable application input renews it.

### Example: send the assigned identifier after successful validation

Implement `EventAccessDatagramChannelRequestValidation<D>` to authenticate an
access request against application credentials and return the exact registered
Player. Do not trust a Player name alone. On success, the corresponding result
contains the exact companion. In an application handler extending
`AbstractHandler`:

```java
@Override
public void onAccessDatagramChannelRequestValidationResult(
        Player player, DatagramConnection datagram, AccessDatagramChannelResult result) {
    if (result != AccessDatagramChannelResult.SUCCESS) {
        return; // No companion; the application may log or report the permitted failure.
    }
    if (datagram == null || !datagram.isAvailable()) {
        return;
    }
    ReliableConnection owner = datagram.getReliableConnection();
    connectionResponse()
            .setContent(DataUtility.newZeroMap().putInteger("routing", datagram.getRoutingId()))
            .setRecipientConnection(owner)
            .write();
}
```

Use your application's negotiated data format and own handshake fields; the
field `routing` above is the example application's envelope, not a Core-defined
login response. A refusal supplies `null` for the companion, not an unassigned ID.
A saturated pre-validation request has no authenticated Player or return
route. Send success only to the exact owning reliable connection, never to
a later replacement fetched from the Player. Both native Stream and Message
clients can use the configured companion.

## 5. Selecting delivery

Choose the delivery route by application requirements, never by provider ID:

| DeliveryRoute | Behavior | Example |
| --- | --- | --- |
| RELIABLE (default) | Current reliable Connection | Login, item transaction, authoritative command |
| PREFER_DATAGRAM | Select a usable authenticated Datagram route if present; otherwise choose reliable before dispatch | Replaceable movement snapshot |
| DATAGRAM_ONLY | Skip the recipient when no usable Datagram route is present | High-rate cosmetic observations |

Queue replaceability, expiry and overflow are separate delivery options. A
failed or uncertain send is not replayed through another route. Control replies
and final connection replies use the exact reliable Connection rather than
retargeting a replacement Player connection. The application remains
responsible for semantic acknowledgements or resynchronization where needed.

## 6. Provider boundaries

The active Stream, Message and Datagram providers expose their distinct framing
and lifecycle capabilities through the transport SPI. Multiple independently
named endpoint instances are supported. HTTP is a separate optional servlet
service. TenIO Cluster is optional server-to-server communication and is not
a Player delivery route.

See the [complete inbound and outbound data flow](data-flow.md) for routing and
backpressure at each boundary.

> Happy coding !

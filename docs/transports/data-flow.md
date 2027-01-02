# TenIO data flow

TenIO separates physical I/O, packet decoding, authentication, application
execution and outbound delivery. The same application API serves named
reliable Stream and Message connections and their eligible Datagram routes.
This guide complements [transport relationships](README.md),
[object lifecycles](../lifecycle/README.md) and [framework services](../framework-services.md).

## End-to-end flow

```mermaid
flowchart TD
    subgraph IO["Physical I/O — transport provider modules"]
        StreamIO["Stream provider<br/>ordered stream bytes"]
        MessageIO["Message provider<br/>complete reliable message"]
        DatagramIO["Datagram provider<br/>complete datagram"]
    end
    subgraph Runtime["tenio-runtime — packet and connection lifecycle"]
        S["StreamEndpoint → bounded SerialPacketIngress<br/>StreamIngress / BinaryPacketFramer"]
        M["MessageEndpoint → MessageIngress<br/>decode complete payload"]
        D["DatagramIngress<br/>decode / packet policy / exact listener and peer"]
        Gate{"Authentication or<br/>current Player input?"}
        Auth["ConnectionLifecycle<br/>login / recovery / companion validation"]
        Current["Current ReliableConnection + Player<br/>binding generation check"]
        Dispatch["ClientCommandManager<br/>choose event or command route"]
    end
    subgraph Services["tenio-services — bounded execution"]
        Admission["BoundedAdmission<br/>one virtual thread per accepted task"]
        Lane["CommandDispatcher<br/>Player / Room lane or independent concurrent task"]
    end
    subgraph Application["Application — tenio-api"]
        Login["Login / recovery / access handler"]
        Handler["EventReceivedMessageFromPlayer<br/>OR registered ClientCommand handler"]
        Response["Application response"]
    end
    StreamIO --> S --> Gate
    MessageIO --> M --> Gate
    DatagramIO --> D --> Gate
    Gate -->|initial request or new association| Auth --> Admission --> Login
    Gate -->|authenticated input| Current --> Dispatch --> Lane --> Handler
    Login --> Response
    Handler --> Response
    Response --> Outbound["OutboundRouter<br/>select exact current or addressed endpoint"]
    Outbound --> Queue["ReliableOutboundRoute<br/>one bounded queue + dispatcher per reliable Connection"]
    Queue -->|reliable framed packet| StreamIO
    Queue -->|complete reliable message| MessageIO
    Queue -->|authenticated companion packet| DatagramIO
```

HTTP and Cluster are separate services, not Player delivery paths. An HTTP
request enters the optional servlet container and invokes a mapped servlet;
its response goes back to the HTTP caller. Cluster peer messaging uses its
own authenticated peer lifecycle and request limits.

## Inbound boundaries

| Path | Provider responsibility | Runtime responsibility |
| --- | --- | --- |
| Stream | Accept connections; handle ordered byte I/O and partial writes. | Register the exact physical connection, preserve ordered chunks, reconstruct packet length/header/body, decode and validate the application message. |
| Message | Negotiate the reliable message channel and reassemble fragments. | Decode the complete application message, reserve initial admission or route existing Player input. |
| Datagram | Receive a complete packet; reject truncated or over-capacity input. | Parse routing ID, apply packet policy, validate the exact named listener, observed peer and current association; authenticate a new companion only through the access-validation path. |

A Stream read can contain part of one packet, multiple packets, or a full packet
plus a prefix. `BinaryPacketFramer` keeps incremental state on the exact
physical Connection. Message and Datagram payloads have boundaries supplied
by their providers; neither is an independent ordered byte stream.

Provider implementations own their threading, partial physical writes,
receive/dispatch bounds and physical message lifecycle. Runtime and API never
require a native channel or selection key from an application. See the [transport
provider modules](../../tenio-transport/README.md) for implementation details.

## Admission and application execution

```mermaid
flowchart TD
    Peer["Reliable physical peer"] --> Address{"Address and listener admission"}
    Address -->|refused| Refusal["Connection admission result<br/>close new peer only"]
    Address -->|accepted| Conn["Register exact physical Connection<br/>no Player yet"]
    Conn --> First["First decoded reliable application request"]
    First --> Permit{"BoundedAdmission permit"}
    Permit -->|saturated| Refusal
    Permit -->|accepted| V["Virtual authentication task"]
    V --> Login{"Application login or authenticated recovery"}
    Login -->|rejected| Refusal
    Login -->|success| Binding["Publish Player incarnation and current binding"]
    Binding --> Input["Decoded authenticated input"]
    Input --> Fence{"Exact current binding / generation?"}
    Fence -->|stale| Drop["Ignore stale work"]
    Fence -->|current| Mode{"Registered event or command route"}
    Mode -->|event / Player / inline| P["Player lane"]
    Mode -->|Room| R["Room lane"]
    Mode -->|Concurrent| C["Independent bounded task"]
    P --> Limit{"Capacity and applicable rate policy"}
    R --> Limit
    C --> Limit
    Limit -->|rejected| Reject["Reject new request<br/>EventPlayerRequestRejected when registered"]
    Limit -->|accepted| Execute["Invoke the selected application handler"]
```

The diagram is a logical ordering model: rate checks and exact generation
checks also run at the appropriate dispatch/execution boundaries. Physical
connection admission does not automatically authenticate a Player. The
application decides login and recovery; a successful recovery retains the
eligible Player incarnation and replaces its physical binding.

The admission service has no pending authentication queue. Saturation is
reported through the existing typed connection or Datagram access result. The
command executor bounds queued-plus-running work at global and lane scope.
A full application mailbox rejects only the new request; admitted work is not
discarded merely to accept a later command. Application event delivery and
automatic commands are alternative routes and cannot execute the same input
twice. The Player and Room modes provide ordering within the selected lane;
independent concurrent tasks are not ordered by the Player mailbox.

## Outbound delivery

```mermaid
flowchart TD
    A["Application handler"] --> B{"Response target"}
    B -->|Player response| P["Resolve current eligible Player route<br/>with incarnation / binding fence"]
    B -->|Connection response| C["Address exact physical Connection<br/>including final control response"]
    P --> Route{"DeliveryRoute before dispatch"}
    C --> Route
    Route -->|reliable| K["Exact reliable endpoint"]
    K --> Q["Connection-owned outbound queue<br/>capacity / policy / replace / expiry"]
    Route -->|Datagram available| Owner["Exact current reliable owner"]
    Owner --> Q
    Route -->|Datagram-only unavailable| Skip["Skip recipient"]
    Route -->|prefer Datagram, unavailable| K
    Q --> Claim["OutboundQueueDispatcher<br/>claim one packet"]
    Claim --> Type{"Packet delivery kind"}
    Type -->|reliable Stream| Frame["StreamPacketEncoder<br/>length-prefixed wire packet"]
    Frame --> Write["Ordered provider write<br/>retain partial buffer"]
    Type -->|reliable Message| M["Provider complete-message write"]
    Type -->|Datagram| D["Encode complete packet<br/>verify exact DatagramConnection / peer"]
    D --> U["Provider DatagramSender"]
    Write --> Done["Local completion / accounting"]
    U --> Done
    M --> Done
    Write -->|terminal failure| Close["Retire exact failed connection"]
    M -->|terminal failure| Close
    D -->|unavailable or send failure| Drops["Count local drop<br/>keep reliable connection"]
```

- `RELIABLE` selects the current reliable route.
- `PREFER_DATAGRAM` selects a usable authenticated companion or the reliable
  route before dispatch. `DATAGRAM_ONLY` skips recipients without a usable
  Datagram route.
- Stream and Message connections use identical per-connection queue capacity, policy,
  replacement and expiry. A writer-claimed packet cannot be replaced.
  Each route permits one in-flight write and advances on local provider completion.
- Reliable write completion is local transport completion, not a remote
  application acknowledgement. A failed or uncertain send is not replayed
  through another path. A final reliable packet addresses the exact physical
  connection and closes it through its owning endpoint.
- Both reliable owners queue Datagram-only responses for their authenticated companion sender.
  A failed Datagram attempt is counted locally and never reroutes or closes the reliable connection.
- DatagramConnection instances are scoped to one current physical ReliableConnection, eligible
  named reliable listener and immutable validated peer. A replacement binding invalidates
  the old association; the new one must authenticate separately.

## Capacity and failure boundaries

| Boundary | Pressure or failure policy |
| --- | --- |
| Listener / address admission | Refuse only the new physical peer; preserve existing Players and report the typed admission outcome. |
| Authentication concurrency | Refuse a new admission without queuing it; release the permit when the admitted task exits. |
| Stream frame assembly | Validate the encoded body length before allocating a buffer. Release completed and abandoned frames on the serial ingress path. |
| Stream byte handoff | Bound outstanding chunks and bytes. If an ordered Stream cannot retain all bytes, retire it rather than silently skip a prefix and corrupt framing. |
| Datagram I/O | Bound receive/dispatch and payload size; drop excess or malformed packets. |
| Application mailbox / rate policy | Reject the new request, preserve the reliable Connection, expose the optional rejection event and counters. |
| Outbound queue / provider writes | Enforce per-connection capacity and route policy; record rejection/drop. Reliable partial-write failure is terminal; Datagram drop does not close the reliable connection. |
| Recovery / shutdown | Fence stale bindings, stop admissions, drain or retire exact endpoints, clean ownership and release provider resources. Stream and Message application drain waits share one network deadline. |

Observe application rejection and network pressure separately. Transport
backpressure buffers bytes or packets needed for I/O; command mailboxes buffer
application work requiring bounded execution and ordering. The transport SPI
does not determine application command ordering.

For reproducible real-lifecycle and comparison workloads, see
[benchmarks](../../benchmarks/README.md). Their local completion, ordering,
capacity, reconnection and cleanup checks do not establish remote processing
or production player capacity.

> Happy coding !

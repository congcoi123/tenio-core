# TenIO Core XML configuration reference

This manual describes the named-provider configuration for TenIO.
It applies to standalone applications and embedded runtimes. Start with
[configuration.example.xml](../configuration.example.xml), or copy the
[bundled single-Stream configuration](../tenio-runtime/src/main/resources/configuration.tenio.xml).
The example deliberately enables more features than the bundled default. Do not
copy it into production without reviewing listener exposure and resource limits.

## Contents

- [Loading and validation](#loading-and-validation)
- [Complete XML example](#complete-xml-example)
- [Server identity and profiles](#server-identity-and-profiles)
- [Transport declarations](#transport-declarations)
- [TCP](#tcp-nio-tcp)
- [UDP](#udp-nio-udp)
- [WebSocket](#websocket-netty-websocket)
- [HTTP services](#http-services-jetty-http)
- [Shared network properties](#shared-network-properties)
- [Automatic resource protection](#automatic-resource-protection)
- [Authentication and execution limits](#authentication-and-execution-limits)
- [Connection queues](#connection-queues)
- [Players, rooms and disconnection](#players-rooms-and-disconnection)
- [Primary connection receive timeout](#primary-connection-receive-timeout)
- [Application extensions](#application-extensions)
- [Program arguments and embedded configuration](#program-arguments-and-embedded-configuration)
- [Configuration recipes](#configuration-recipes)
- [Diagnostics and troubleshooting](#diagnostics-and-troubleshooting)
- [Deployment checklist](#deployment-checklist)

## Loading and validation

The root is `<Server schemaVersion="2">`. Its sections are:

| XML section | Purpose | Required? |
| --- | --- | --- |
| `Properties` | Server identity, version, common bind and startup profiles | No; defaults supplied |
| `Network/Transports` | Named Stream, Message and Datagram listeners | Yes; may be empty for HTTP-only/no game listeners |
| `Network/Properties` | Shared connection admission and packet settings | No |
| `Services` | Named HTTP services | No |
| `Configuration/Properties` | Connection queues, player/room limits, idle and primary receive timeout | No |
| `Extension/Properties` | Application-specific settings | No |

Names and XML element names are case-sensitive. Use the exact property keys in
this manual. Integers must fit in a signed 32-bit Java integer; booleans in
framework settings must be lowercase `true` or `false`. A missing optional
property is not the same as an invalid one. Missing options receive their
documented defaults; an explicitly invalid option is rejected.

Configuration precedence is:

1. Select the external XML or the bundled `configuration.tenio.xml`.
2. Apply supplied shared and scoped overrides in memory.
3. Fill missing values using named-schema defaults and validate the resulting
   configuration, including endpoint dependencies and port conflicts.
4. Select profiles and create the runtime configuration before startup.
5. The runtime verifies application dependencies and opens the configured
   listeners. An XML file can be valid while a port is already in use or a
   TLS keystore is missing.

An explicit `--config=path` that does not exist is rejected. The older
positional/embedded path API can fall back to the bundled file if the external
file does not exist; its startup diagnostic says so. Prefer an explicit checked
path for deployment. Start with a fresh configuration instance when loading a
different file. These are startup settings, not a live configuration reload API.

## Complete XML example

This is a normal deployment example, intentionally loopback for TCP/UDP/WebSocket with HTTP disabled.
Provider tuning and shared resource limits are omitted so TenIO applies bounded defaults. The tables
below document advanced overrides and their validation; they are not required XML boilerplate.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<Server schemaVersion="2">
    <Properties>
        <Property name="profile">default,metrics</Property>
        <Property name="server-name">My Game</Property>
        <Property name="server-id">my-game</Property>
        <Property name="server-address">127.0.0.1</Property>
        <Property name="version-code">1</Property>
        <Property name="version-name">1.0</Property>
    </Properties>
    <Network>
        <Transports>
            <Transport name="game-tcp" provider="nio-tcp" port="8032"/>
            <Transport name="game-udp" provider="nio-udp" port="20004"
                       depends-on="game-tcp" enabled="false"/>
            <Transport name="browser" provider="netty-websocket" port="8033">
                <Property name="ssl">false</Property>
            </Transport>
        </Transports>
        <Properties>
            <!-- Address admission: positive maximum of simultaneous admitted reliable Connections from one IP.
                 Shared across reliable listeners; counts unauthenticated Connections until retirement.
                 Refused before registration (REACHED_MAX_CONNECTION_PER_IP); no application reply.
                 Not a Player limit or request rate limit. Legitimate clients may share an IP through NAT. -->
            <Property name="max-connections-per-ip">10</Property>
            <Property name="packet-compression-threshold-bytes">10240</Property>
        </Properties>
    </Network>
    <Services>
        <Service name="rest" provider="jetty-http" port="9999" enabled="false"/>
    </Services>
    <Configuration>

        <Properties>
            <Property name="max-pending-player-commands">100</Property>
            <Property name="max-pending-room-commands">64</Property>
            <!-- Outbound packet count per reliable Connection, including its Datagram companion
                 and in-flight head. 0 removes the packet-count bound. -->
            <Property name="max-connection-response-queue-size">100</Property>

            <Property name="keep-player-on-disconnection">false</Property>
            <!-- Player admission: positive maximum of registered Players (connected, retained detached
                 Players and connectionless bots). Released only when a Player is removed, not on detach.
                 New Player admission at capacity reports REACHED_MAX_PLAYERS with a registered Connection
                 for an optional final reply. Registration also checks the limit atomically; SUCCESS at
                 connection admission does not reserve a Player slot. Not a physical connection limit. -->
            <Property name="max-number-players">1000</Property>
            <Property name="max-number-rooms">1000</Property>
            <Property name="max-player-idle-time">180</Property>
            <Property name="primary-connection-receive-scan-interval-seconds">0</Property>
            <Property name="primary-connection-receive-timeout-seconds">0</Property>
        </Properties>
    </Configuration>
    <Extension>
        <Properties>
            <Property name="custom-value-1">String</Property>
            <Property name="custom-value-2">1</Property>
            <Property name="custom-value-3">1.5</Property>
            <Property name="custom-value-4">True</Property>
        </Properties>
    </Extension>
</Server>
```

This is a configuration example, not a complete game application. Enabling
features that require application handlers, certificates or servlet mappings
requires providing those dependencies.

## Server identity and profiles

Path: `Server/Properties/Property`.

| Name | Default if omitted | Type / accepted range | Meaning |
| --- | --- | --- | --- |
| `profile` | `default,metrics` | Comma-separated case-sensitive labels, or empty | Select annotated components, handlers and jobs at startup. |
| `server-name` | `Game Server` | Nonblank text | Human-readable server name used for identification and logs. |
| `server-id` | `game-server` | Nonblank text | Application instance/module identity. Use distinct IDs for distinct instances. |
| `server-address` | `127.0.0.1` | Nonblank address without whitespace | Shared bind address for game listeners and HTTP. The OS must allow the bind. |
| `version-code` | `1` | Integer >= 0 | Comparable application version code; not the framework Maven version. |
| `version-name` | `1.0` | Nonblank text | Human-readable application version. |

The **bundled XML explicitly sets** `server-address=0.0.0.0`, preserving
the historical default. A custom schema-2 XML omitting the address resolves
to loopback. `127.0.0.1` allows local IPv4 clients; `0.0.0.0` listens on
all IPv4 interfaces. Neither value is an advertised public endpoint. A reverse
proxy, firewall, NAT or application routing layer may publish a different address.

| Built-in profile | Effect |
| --- | --- |
| `default` | Conventional application baseline; selects matching annotated components. |
| `metrics` | Periodic connected-player, traffic, JVM metrics and deadlock scans. |
| `monitor` | Built-in system commands and local graphical monitor when not headless. |
| `history` | History of disconnects, reconnect outcomes and outbound queue pressure. |
| `performance` | Persistent five-second performance samples; combine with monitor for charts. |

Unrestricted components and baseline maintenance run regardless of profile.
An empty value selects unrestricted components only. Custom labels are valid
for matching application components; use exact names and do not assume there is
a built-in service for every label. See [Built-in profiles](../README.md#built-in-profiles)
for profile behavior and storage details.

## Transport declarations

Path: `Server/Network/Transports/Transport`.

| Attribute | Required | Valid value / default |
| --- | --- | --- |
| `name` | Yes | Globally unique endpoint identifier, starts with a letter or digit; subsequent letters, digits, hyphens and underscores allowed. |
| `provider` | Yes | ID of an installed provider, such as `nio-tcp`, `nio-udp` or `netty-websocket`. |
| `port` | Yes | Fixed integer 1–65535, including on disabled declarations; select an available unprivileged port when possible. |
| `enabled` | No | `true` (default) or `false`. A disabled declaration does not bind or accept clients. Its explicit settings are still validated. |
| `depends-on` | For enabled Datagram | Comma-separated names of enabled compatible Stream or Message listeners. Every named peer must validate; one reliable listener may belong to only one Datagram companion. |
| `bind-address` | No | If supplied, must equal the effective `server-address`; independent per-listener binds are not supported. |

No game transport is implicitly created in a custom file. The bundled
configuration declares one Stream listener. Names are user-defined, not protocol names:
`game-tcp` and `tcp` are both valid, but the override must use the exact
declared name. Names must be unique across transports and services, even when
disabled. Multiple named Stream listeners can use the same compatible provider
on distinct ports in one JVM. Each has its own validated options, admission
capacity and exact physical route. The server-wide connection-per-IP limit
still applies across all listeners. Multiple named Message and Datagram listeners
are supported; HTTP remains one separate service. An enabled Datagram companion
must explicitly list compatible Stream or Message listener names through `depends-on`.
A comma-separated list gives OR eligibility, with every dependency validated.
Each reliable listener can name at most one Datagram companion.
All reliable listeners and
HTTP require distinct ports. A Datagram port may use the same number as a
Stream port because it uses a separate socket type.

### Multiple Stream listener example

For two independent TCP endpoints sharing one Datagram companion:

```xml
<Transports>
    <Transport name="game" provider="nio-tcp" port="8032">
        <Property name="reader-buffer-size">1024</Property>
    </Transport>
    <Transport name="game2" provider="nio-tcp" port="8035">
        <Property name="reader-buffer-size">4096</Property>
    </Transport>
    <Transport name="motion" provider="nio-udp" port="20004" depends-on="game,game2"/>
    <Transport name="web" provider="netty-websocket" port="8033"/>
</Transports>
```

For example, `--transport.game2.property.max-connections=32` changes only
the game2 admission cap. The motion receive limit is the strictest result from
the provider schema for both eligible peers (1024 bytes in this example).
A Player authenticating via either game or game2 can separately authenticate
motion. An additional Datagram or Message listener has its own unique name and
port; each reliable listener can be assigned only one Datagram companion. Disabled,
missing, incompatible or duplicate dependencies fail validation before startup.
See the [transport relationship guide](transports/README.md).

### Provider schema discovery

The NIO and WebSocket modules register `TransportConfigurationSchema` service
implementations. Their options, defaults and companion constraints are
validated before opening listeners. A missing or duplicate schema fails with
the configuration manual. An enabled schema without a compatible factory or runtime lifecycle
binding is rejected, rather than silently selecting another transport.
Named listener provider IDs are distinct from the application TransportKind (Stream, Message, Datagram). Named startup consumes its exact prepared provider plan and does not synthesize or accept a raw `tcp-transport-selection` setting. The provider summary reports normalized max-connections and other options. Provider-specific options are carried only in the validated plan; no socket or WebSocket worker, buffer or TLS settings are generated in the shared runtime configuration. Scope-specific overrides are listed explicitly by their named endpoint keys. Stream, Message and Datagram plans are indexed by their exact configured names; no synthetic transport socket slots are produced. HTTP has a separate validated service configuration.

A compatible `DrainableStreamTransportProvider` registered in a separate
JAR can supply one or several separately named reliable Stream listeners
using its own provider ID and options. Each physical connection still carries
one reliable bidirectional byte stream. Native datagrams and multiple
independent streams on a single physical connection are not accepted by
this adapter. The generic `max-connections`
admission limit defaults to the configured Player limit plus effective concurrent admission headroom, capped at 65,535. It is owned by runtime, not passed to the Stream socket factory. Message providers that expose the same option use the same automatic recommendation, subject to their own schema. Explicit overrides win; a narrower custom provider retains its validated default and logs the unsupported recommendation. Each listener has its own cap, not an aggregate across listeners.
A connectionless provider registers DatagramListenerProvider with the same
identifier as its datagram schema. The validated plan carries the provider
options, common bind address, exact port and receive limit; the provider validates
before startup and must report the actual bound address. The current runtime
supports multiple enabled connectionless companions. Each companion lists one
or more enabled compatible Stream or Message listeners with OR eligibility; each reliable
listener belongs to at most one companion. Additional unpaired reliable listeners
can remain active. Association must match the runtime listener identity, not merely
its name, port or provider ID.
The built-in NIO UDP companion accepts either reliable kind. Its `max-payload-bytes`
option defaults to 65507 bytes and bounds complete Datagram payloads. An NIO Stream's
`reader-buffer-size` can impose a smaller receive ceiling; a shared listener uses the
strictest eligible peer's ceiling. A Message-only companion uses the explicit Datagram limit. Other datagram providers must implement their own `datagramReceiveLimit` rule and may declare their own option and companion rules. Runtime never interprets the companion's provider-specific buffer name. Disabled external schemas
may be validated without starting a listener.
A reliable message provider registers `MessageListenerProvider` with its named
schema ID. The runtime validates and binds each active reliable message listener
through that factory, without selecting a protocol by name. The provider owns
TLS, negotiation, message fragmentation and physical closure; runtime admission,
application decoding and routing receive complete message payloads. The built-in
WebSocket wire format and configuration are unchanged: complete nonempty binary
messages are passed to Core, empty binary messages close with status 1002 and text
with status 1003. Ping/pong and fragmentation are handled in the provider. There is
no runtime-owned WebSocket fallback. External providers can
declare their own options and complete-message wire envelope.
HTTP remains a separate service. Provider options are public non-secret
settings; credentials belong in the application's secure configuration.

### TCP (nio-tcp)

Reliable ordered byte stream for native clients. TenIO framing turns the stream
into packets; a socket read does not necessarily correspond to one packet.

| Provider property | Default | Range / unit | Purpose |
| --- | --- | --- | --- |
| `max-connections` | 2048 | 1–65535 physical connections | Bounds concurrent provider routes; independent of player and per-IP limits. |
| `acceptor-buffer-size` | 32768 | 1–1048576 bytes | OS listener receive-buffer request. |
| `reader-buffer-size` | 32768 | 1–1048576 bytes | OS connected-socket receive-buffer request; with UDP, at most 65507. |
| `writer-buffer-size` | 32768 | 1–1048576 bytes | OS connected-socket send-buffer request. |

Each named NIO TCP listener has one acceptor and one shared socket selector owner.
Idle connections do not occupy virtual-thread carriers. Ordered per-connection callbacks
run on demand away from the selector; bounded application and socket queues still apply.
The old reader/writer worker properties do not apply. Actual socket buffer
sizes may differ from OS requests. A failed bind stops startup; the runtime
does not silently fall back to another TCP engine.

Named configurations no longer accept the original Zero TCP/UDP provider names.
Use `nio-tcp` and `nio-udp`. Named NIO startup does not construct
the original socket engine. UDP defaults to one exclusive channel and one
independent reader. Explicit multi-channel settings use operating-system shared binding.

### UDP (nio-udp)

UDP binding, receive selectors and bounded dispatch are owned by the independent NIO module. Runtime validates the authenticated
current reliable connection and Datagram peer before dispatching application messages.

Unreliable datagrams associated with an existing authenticated Stream or Message connection (TCP or WebSocket).
Use for application messages that tolerate loss and reordering; do not assume
UDP has the same reliable delivery semantics as TCP.

```xml
<Transport name="movement" provider="nio-udp" port="20004"
           depends-on="game-tcp"/>
```

| Provider property | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| `cache-size` | 1 | 1–64 | Number of datagram channels assigned to each reader. |
| `max-payload-bytes` | 65507 | 1–65507 bytes | Maximum complete Datagram payload received. Shared receive bounds also respect eligible NIO Stream reader buffers. |
| `reader-workers` | 1 | 1–16 | Independent UDP reader/dispatch lanes. Total channels (readers × cache-size) cannot exceed 64. |

An enabled UDP endpoint must reference one or more enabled compatible reliable endpoints by name.
The application must provide the datagram access validation and result
handlers (`EventAccessDatagramChannelRequestValidation` and
`EventAccessDatagramChannelRequestValidationResult`). UDP is not an
independent login mechanism. Omit reader-workers and cache-size for portable exclusive binding (both default to 1). They are
different advanced controls, not aliases; a pair of 2 and 2 means four sockets. Do not select shared
binding automatically based on processor count. For explicit multiple
channels, the runtime preflights the endpoint, then requests address reuse
and port reuse where supported. The OS may concentrate datagrams on a single
socket; this is not a fairness or capacity guarantee. Shared binding is not
exclusive against a racing external process; use one channel for exclusivity.
An incomplete bind group is closed rather than silently downgraded.

### WebSocket (netty-websocket)

Persistent framed browser-compatible game connection using Netty. It is a
game transport, not the standalone HTTP application service below.

| Provider property | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| `producer-workers` | 1 | 1–64 threads | Advanced Netty producer/event-loop worker setting. |
| `consumer-workers` | 1 | 1–64 threads | Advanced Netty consumer worker setting; one is the normal provider default. |
| `sender-buffer-size` | 1024 | 1–1048576 bytes | Advanced WebSocket send socket buffer hint. |
| `receiver-buffer-size` | 1024 | 1–1048576 bytes | Advanced WebSocket receive socket buffer hint. |
| `ssl` | false | `true` / `false` | Enables TLS for WebSocket (`wss://` instead of `ws://`). |
| `max-connections` | 2048 | 1–65535 connections | Physical children held by this listener, including pending and upgraded peers before their first message. |
| `handshake-timeout-seconds` | 10 | 1–300 seconds | Absolute time from physical acceptance through TLS and WebSocket upgrade. |
| `first-message-timeout-seconds` | 15 | 1–300 seconds | Absolute time from upgrade to the first complete, nonempty binary application message. Control frames and partial messages do not renew it. |

The TLS implementation loads a JKS keystore and derives a server TLS context.
When `ssl=true`, supply:

- JVM system property `-Dkeystore.file.path=/path/to/server.jks` (default path
  `websocket-ssl-key.bin`, relative to the working directory).
- Secret environment variable `TENIO_KEYSTORE_PASSWORD` (preferred). The
  fallback is JVM property `keystore.file.password` when the environment
  variable is missing or blank.

For example, after setting the password privately in the deployment environment:

```sh
java -Dkeystore.file.path=/secure/server.jks -jar my-server.jar --config=server.xml --transport.browser.property.ssl=true
```

Use a certificate trusted by the clients, configure secret storage outside
the XML, and verify WSS with a real client. XML validation alone does not
verify the keystore. A missing password or failed keystore load aborts TLS
initialization rather than falling back to insecure WebSocket. A reverse
proxy terminating TLS is a separate deployment choice.

## HTTP services (jetty-http)

Path: `Server/Services/Service`.

```xml
<Services>
    <Service name="rest" provider="jetty-http" port="9999" enabled="true"/>
</Services>
```

| Attribute | Required | Valid value / default |
| --- | --- | --- |
| `name` | Yes | Unique identifier across all transports and services; same naming rule. |
| `provider` | Yes | Registered HTTP service provider ID; built-in: `jetty-http`. |
| `port` | Yes | Fixed integer 1–65535, not conflicting with enabled stream listeners. |
| `enabled` | No | `true` by default; `false` disables the service. |

Named HTTP factories are discovered through the HTTP service provider SPI.
Only an enabled service is instantiated. HTTP exposes the application's registered
servlet endpoints; it does not
authenticate players or substitute for WebSocket. No HTTP provider properties,
`bind-address` or `depends-on` are supported in this schema. Jetty binds synchronously to the configured `server-address` and port.
A failed bind aborts startup and releases the other listeners. Restrict HTTP access with host/network controls and
application authentication before enabling it. TLS, HTTP authentication,
servlet limits and public proxy configuration are not set by the WebSocket
`ssl` property.

## Shared network properties

Path: `Server/Network/Properties/Property`.

| Name | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| `max-connections-per-ip` | 10 | Integer >= 1, connection count | Shared default connection filter limits simultaneous admitted reliable connections per remote IP; refusal occurs before Connection registration. No application response is available. Not a Player limit or request-rate limit. |
| `packet-compression-threshold-bytes` | 10240 | Any signed integer, bytes | Positive thresholds enable compression for packets reaching the size threshold when a compressor is provided; 0 or a negative number disables it. |

Many legitimate clients may share an IP through NAT or a proxy. Use a
representative load test to choose the per-IP limit; do not disable admission
protection simply to pass a benchmark. A custom `ConnectionFilter` may
implement application-specific policy. Compression trades CPU for reduced
bandwidth and must be supported by the client codec; adding a compressor does
not automatically configure all clients.

Set `max-stream-frame-bytes` under `Network/Properties` or override it with
`--max-stream-frame-bytes=2097152`. It defaults to 1048576 bytes and accepts
integers from 1 to 67108864. The ceiling applies to the encoded body of
each inbound Stream frame, excluding the packet header and length prefix.
An invalid declared length retires that connection before allocating the body.
Choose a limit that accommodates legitimate traffic and budget for one partial
frame per active Stream connection.

The shared Network settings `max-decoded-packet-bytes` and `require-bounded-packet-transforms`
control inbound transformations. The byte limit defaults to 8388608 and accepts 1–67108864.
It applies after each transformation and before object decoding. Strict mode defaults to
`false`. With `true`, every installed inbound transform must implement its bounded contract.
Legacy plugins used with the default get an output check after they return.

## Automatic resource protection

Configure the expected maximum registered Players, Rooms and per-listener physical connections,
plus per-IP policy, network bindings and application-specific behavior. TenIO resolves the optional
execution limits once before startup from the **effective JVM processor count and maximum heap**.
These JVM values reflect limits such as container CPU/memory constraints and explicit JVM options;
they are not the amount of free system RAM. Leave headroom for application state, the OS, other
processes, native/direct memory, sockets and provider resources. Automatic values are conservative
logical limits, not eager allocations, guaranteed throughput or a heap sizing calculation.

| Framework-managed setting | Automatic sizing rule |
| --- | --- |
| Active command lanes | Minimum of Player + Room limits, 128 per effective processor, one per 128 KiB of maximum heap, and 16,384; minimum 1. |
| Outstanding commands | Two per automatic lane, limited to one per 32 KiB of maximum heap; minimum 1. Lanes never exceed commands. |
| Pending command payload bytes | Maximum heap / 16, capped at 64 MiB; minimum 1 byte. |
| Concurrent authentication tasks | Minimum of Player cap, 16 per processor, one per 256 KiB heap, and 256; minimum 1. |
| Background administration tasks | Minimum of effective processors, one per 16 MiB heap and 4; minimum 1. |
| Shared outbound workload | Maximum heap / 8, capped at 256 MiB; minimum 1 byte. Shared by all reliable connection queues and companion Datagram traffic. Charged serialized payload plus 128 logical bytes per entry, including the in-flight head. |

For a JVM with 1 effective processor, 128 MiB maximum heap, 100 Players and 50 Rooms, the
defaults are 128 lanes, 256 commands, 8 MiB command payload, 16 admissions, 1 admin task and
16 MiB shared outbound. With 16 processors, 2 GiB maximum heap, 10,000 Players and 1,000 Rooms,
they are 2,048 lanes, 4,096 commands, 64 MiB, 256 admissions, 4 admin tasks and 256 MiB shared
outbound. Idle Players do not consume execution lanes. Measure real application workloads;
the same population may require different concurrency for memory-heavy or blocking handlers.

An explicit validated XML or CLI value takes precedence over an automatic default. Advanced overrides
remain subject to effective-heap ceilings: outstanding commands at most min(262144, heap / 8 KiB),
lanes at most min(65535, heap / 16 KiB), admissions at most min(4096, heap / 32 KiB), and logical
command bytes at most min(Integer.MAX_VALUE, heap / 4). Each ceiling is at least 1. These are
conservative accounting heuristics, not exact estimates of application allocations. If only the
global pending-command cap is explicitly lower, automatic lanes are constrained to it. An explicit
lane count larger than the effective command count is invalid. The startup report lists CPU/heap,
configured Player/Room capacity, automatic values and explicit settings with the automatic
recommendation. Shared outbound protection is always active and cannot be disabled by an
advanced per-connection override. Provider options are independent and validated by their module.

### Authentication and execution limits

Path: Server/Configuration/Properties/Property.

| Name | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| max-concurrent-admissions | Automatic (1–256) | Positive, within effective-heap ceiling | Maximum live authentication, recovery and Datagram companion access tasks. Each accepted task runs on an on-demand virtual thread; excess work is explicitly rejected without waiting in a request queue. A registered reliable refusal supports a best-effort final response. |
| max-pending-commands | Automatic | Positive integer | Global queued plus running application invocations across all Player, Room and independent lanes. |
| max-concurrent-command-lanes | Automatic | Positive integer, at most max-pending-commands | Global simultaneously admitted execution lanes; idle Players consume no lane. |
| max-pending-player-commands | 100 | Positive integer, admitted queued plus running | Shared authenticated Player incarnation execution lane limit for all command codes and event-mode messages. |
| max-pending-room-commands | 64 | Positive integer, admitted queued plus running | Shared Room execution lane limit for all ROOM command codes and players in that room. |

### Which resources count toward each limit?

| Setting (default) | Unit and scope | Acquire / release | Exhaustion |
| --- | --- | --- | --- |
| `max-connections` (automatic for named reliable listeners) | Physical routes in one named provider listener | Provider accept / route retirement | Provider rejects an excess connection before Core registration; do not assume an application event or reply. |
| `max-connections-per-ip` (10) | Simultaneous admitted reliable Connections from one remote IP, shared by the default filter | Address reservation before registration / retire or roll back | `REACHED_MAX_CONNECTION_PER_IP`; peer metadata only, immediate close. |
| `max-concurrent-admissions` (automatic) | Shared active initial login, recovery and Datagram companion-authentication tasks | Accepted virtual task starts / that task exits | `REACHED_MAX_CONCURRENT_ADMISSIONS`; no pending queue. |
| `max-number-players` (1000) | Registered Players, including retained detached Players and bots | Actual registration / permanent removal | New Player admission at capacity reports `REACHED_MAX_PLAYERS`; actual registration still enforces the limit atomically. |

All four limits are positive; zero does not disable these safeguards. Provider-specific
options are validated by the individual provider. Per-IP capacity is shared across
reliable listeners and counts clients before login as well as after login. An authenticated
Datagram companion is not a second reliable Connection. HTTP and Cluster traffic
have independent provider and service limits.

For example, with an effective limit of 256 active admission slots, 200 initial logins,
40 recoveries and 16 Datagram access validations occupy all 256 slots. The next
admission is rejected rather than queued, even if few Players are registered.
Each slot remains occupied until the complete task returns (including blocked database
or service callbacks). Ordinary authenticated commands, movement, chat, idle
connections, retained Players and Cluster requests do not occupy these slots.
A saturated initial Stream or Message admission closes only the new registered
connection; the refusal event may first submit a best-effort final reply using
`ConnectionResponse.writeThenClose()`. A saturated Datagram access request is dropped
before resolving a Player.
Both outcomes carry `REACHED_MAX_CONCURRENT_ADMISSIONS` in the respective
`EventConnectionEstablishedResult` and `EventAccessDatagramChannelRequestValidationResult`.
The latter has a null Player and an null `DatagramConnection`. An implemented handler
receives the result without duplicate framework logging; otherwise WARN
fallback is limited to once per 30 seconds across the server. Inactive/shutdown
admission is not reported as capacity exhaustion. Every rejection contributes
to the dropped-read counter; each active slot is released when its task completes.
See the [application example](examples/AdmissionCapacityObserver.java).
Choose a limit appropriate for the downstream authentication service (e.g. the
available database connections), and use bounded timeouts in callbacks.

The old Configuration/Workers processor, RequestPolicy priority queue and
Connection-owned inbound queue settings are retired for named configuration.
Provider-specific options remain on their listeners. The common execution service
has global outstanding and active lane limits, not one permanent queue consumer
per connection. Full Player or Room application mailboxes reject new work and count the drop without
closing an authenticated connection. Implement the optional `EventPlayerRequestRejected`
for application-specific busy/retry responses; the expected-rejection DEBUG fallback then stays quiet.
Monitor actual rejection and latency metrics; virtual threads do
not make CPU-bound work faster or unbounded blocking work safe. Use external I/O
timeouts. Event-only applications and annotated commands retain explicit ordering
and stale-owner protection.

The shared `max-pending-command-bytes` setting counts logical serialized payload bytes,
including running work, across Player, Room and independent lanes. The automatic limit is heap / 16, capped
at 64 MiB. Advanced overrides must be positive and within the effective-heap ceiling above. Transformed ingress is charged at the validated serialized length after all inbound transformations and before object decoding. The configured decoded ceiling still applies after every transform. Secondary ROOM/CONCURRENT dispatch can temporarily require a second reservation; a count or lane limit of one may reject that handoff. The command mailbox reports a normal refusal when its byte budget is exhausted.
Background administration has a separate `max-concurrent-admin-commands` setting with an automatic
1-4 default and explicit range 1-256. Excess background commands are refused immediately.

## Connection queues

Path: `Server/Configuration/Properties/Property`. These settings operate
on each reliable connection's independent outbound queue, including its authenticated Datagram
companion. Stream and Message use the same capacity and queued delivery policies. See [Queued delivery](../docs/framework-services.md)
for delivery modes, expiry and admission policies.

| Name | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| `max-connection-response-queue-size` | 100 | Integer >= 0, queued responses per connection | Bound queued outbound responses (including the writer-claimed head). 0 removes the configured packet-count restriction. |

The configured queue capacity is a packet count, including an in-flight packet until local completion.
The separate `max-connection-response-queue-bytes` setting defaults to 1048576 encoded
application payload bytes and accepts 1–2147483647 under `Configuration/Properties`.
It applies from the first offer and includes the writer-claimed head. Every runtime queue also shares
the machine-derived outbound workload ceiling (heap / 8, maximum 256 MiB). Each accepted packet
charges its serialized bytes plus 128 logical bytes of entry overhead. The shared admission check
never replaces the per-connection caps. Charges are returned on acknowledgement, removal, expiry,
replacement, discard or retirement. A rejected final response follows normal connection closure.
Provider buffers and framing have separate limits. None of these ceilings guarantees throughput. Prefer
bounded queues. A warning does not raise capacity or guarantee that a message
was sent. Reaching capacity triggers the applicable queue admission policy.
Actual non-silent capacity or policy rejections warn at most once per connection
every 30 seconds; each drop is still counted. The retired backlog threshold
`slow-consuming-warning-connection-response-threshold` must be removed from XML
and command-line overrides; it is now rejected as unknown. A custom outbound policy can define how
different message kinds are admitted or rejected. Monitor actual queue depth,
rejections, latency and memory.

## Players, rooms and disconnection

Path: `Server/Configuration/Properties/Property`.

| Name | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| `max-number-players` | 1000 | Integer >= 1, players | Maximum registered Players, including retained Players. Registration checks the limit atomically. New Player admission at capacity emits `REACHED_MAX_PLAYERS` with a registered Connection for an optional final reliable reply, not an IP or physical listener capacity refusal. |
| `max-number-rooms` | 1000 | Integer >= 1, rooms | Maximum rooms managed by the server, not players per room. |
| `keep-player-on-disconnection` | false | `true` / `false` | Retains unenrolled Players after eligible connection loss for application-managed reconnection. Requires active retry and resumed event handlers. Enrolled Players follow `RecoveryPolicy` independently. |
| `max-player-idle-time` | 180 | Integer >= 0, seconds | Detached-player reconnect grace period; also supplied to the connection manager's idle settings. 0 disables the corresponding idle timeout. |

Connected Players, detached Players retained during a recovery grace period, and
connectionless bots all count toward this bound. A Player removed from the registry
releases capacity; replacing the physical Connection of the same Player does not add
another Player. A connection admission SUCCESS permits authentication but does not reserve
the registry slot. The actual login call can still fail if another registration fills the
last slot before it completes.

With retention enabled, configure the application retry and resumed event
handlers (`EventPlayerConnectionRetry`, `EventPlayerConnectionResumed`).
Retaining a player is not unconditional permission to resume: the
application's authentication/recovery policy still controls reattachment.
A Player represents the authenticated participant and owns its internal incarnation;
`ReliableConnection` represents the replaceable primary endpoint; the optional typed Datagram companion expires with it. See the [lifecycle guide](lifecycle/README.md). The grace period
is not a live primary reliable receive timer. Normal scheduled cleanup is periodic, so
cleanup need not take place at the exact second indicated by the timeout.
The repository's full example explicitly sets retention to true; the bundled
default and an omitted named setting use false. Token recovery is not activated
by either property: register a `RecoveryPolicy` and enroll each authenticated
Player. Its default grace is 30 seconds; the detached Player timeout can end
that window earlier. See [both reconnection configurations and examples](reconnection.md).

## Reliable write deadlines

`Configuration/Properties` accepts `reliable-write-timeout-seconds` with default 30 and range
1–3600. It bounds the total duration of an outstanding local reliable write. The
`final-response-timeout-seconds` setting defaults to 5 and accepts 1–300. Its clock
starts at successful terminal admission, including time behind preceding writes. On timeout
the framework fences and retires the exact route. Incoming traffic does not renew these
deadlines. Local completion does not certify peer receipt. Queue lengths, receive expiry,
recovery grace and provider negotiation use separate settings.

## Primary connection receive timeout

Path: `Server/Configuration/Properties/Property`.

| Name | Default | Range / unit | Meaning |
| --- | --- | --- | --- |
| `primary-connection-receive-scan-interval-seconds` | 0 | Integer >= 0, seconds | Delay between checks of authenticated active primary Stream and Message connections. |
| `primary-connection-receive-timeout-seconds` | 0 | Integer >= 0, seconds | Maximum reliable inbound application-data silence before expiry is eligible. |

Both values must be positive to schedule `SCAN_PRIMARY_CONNECTION_RECEIVE_TIMEOUT`.

| Scan interval | Receive timeout | Result |
| --- | --- | --- |
| omitted / 0 | omitted / 0 | Disabled; no scheduled primary receive-timeout scan. |
| > 0 | 0 | Disabled. |
| 0 | > 0 | Disabled. |
| > 0 | > 0 | Enabled; checks run at the configured interval. |

For a client sending reliable application heartbeats every 10 seconds, a possible
starting configuration is:

```xml
<Property name="primary-connection-receive-scan-interval-seconds">5</Property>
<Property name="primary-connection-receive-timeout-seconds">45</Property>
<Property name="keep-player-on-disconnection">true</Property>
<Property name="max-player-idle-time">180</Property>
```

Allow enough margin for actual network delays, pauses and reconnect behavior.
Any nonempty reliable Stream bytes or complete Message application data renew
the deadline, not just heartbeat requests. Transport-control frames, outbound data and Datagram packets do not renew it.
The normal close pipeline closes the stale primary connection as IDLE /
CONNECTION_LOST; Player retention/removal and reconnect grace are separate.
This is not a server-generated ping or a gameplay-idle timer. If enabled,
a quiet client should send a reliable application heartbeat before the timeout.
The former main-connection-keepalive-scan-interval and
main-connection-keepalive-timeout-seconds settings are rejected; use the two
primary receive settings in the table above.
With a zero timeout or zero scan interval the runtime does not schedule this
job. A missing named value is explicitly resolved to 0 and shown in
`Defaults applied`; it is not an undefined property after loading.

## Application extensions

Path: `Server/Extension/Properties/Property`.

Extensions are application-owned name/value strings. The framework does not
assign general defaults or validate the meanings of arbitrary custom values.
Use a project-specific configuration type and the corresponding typed getter
to interpret them:

| Example key | XML text | Possible application interpretation |
| --- | --- | --- |
| `custom-value-1` | String | String |
| `custom-value-2` | 1 | Integer |
| `custom-value-3` | 1.5 | Floating point |
| `custom-value-4` | True | Boolean through the configuration getter |

Use unique keys; the application must check required values and ranges.
XML-escape characters such as `&` and `<`. Do not put database passwords,
tokens or production credentials in XML or command-line extension overrides.
Core startup diagnostics show known settings and override keys. Extension values
are omitted. Supply secrets via the hosting
application's secret configuration mechanism.

The customization comment in the complete example refers to dependency
injection, not additional XML keys. Implement the desired contract and
register an eligible `@Component` (or the host's supported bean registration).
Relevant application contracts in the API JAR include `BinaryPacketEncryptor`, `BinaryPacketCompressor`,
`ConnectionFilter`, `OutboundQueuePolicy` and
`DatagramPacketPolicy`. See [Framework services](framework-services.md).
Packet encryption/compression changes must agree with the client SDK.
Provider configuration is not a class-name loader.

## Program arguments and embedded configuration

Standalone applications forward `main(String[] args)` to
`ApplicationLauncher.run(MyServer.class, args)`.

```cmd
java -jar my-server.jar --config=server.xml --server-address=127.0.0.1 --transport.game-tcp.port=8039 --transport.game-tcp.property.max-connections=2048 --transport.game-udp.enabled=false
```

Use `--key=value`; in IntelliJ, put arguments under **Program arguments**.
The first equals sign separates name and value; the last occurrence of a
setting wins. The optional positional XML path must come first. Do not
specify both a positional file and `--config=`. Overrides modify only the
in-memory configuration, not the source file.

| Option pattern | Example | Effect |
| --- | --- | --- |
| `--config=<path>` | `--config=server.xml` | Select existing XML file. |
| `--<shared-property>=<value>` | `--profile=default,metrics` | Change a documented shared property. |
| `--max-concurrent-admissions=<count>` | `--max-concurrent-admissions=128` | Bound active virtual authentication tasks. |
| `--max-pending-commands=<count>` | `--max-pending-commands=4096` | Bound all outstanding application work. |
| `--max-concurrent-command-lanes=<count>` | `--max-concurrent-command-lanes=2048` | Bound simultaneous active execution lanes. |
| `--max-pending-player-commands=<count>` | `--max-pending-player-commands=100` | Bound outstanding Player lane work. |
| `--max-pending-room-commands=<count>` | `--max-pending-room-commands=64` | Bound outstanding Room lane work. |
| `--primary-connection-receive-scan-interval-seconds=<seconds>` | `--primary-connection-receive-scan-interval-seconds=5` | Select the primary receive check interval. |
| `--primary-connection-receive-timeout-seconds=<seconds>` | `--primary-connection-receive-timeout-seconds=45` | Select the reliable receive deadline; both settings must be positive. |
| `--transport.<name>.port=<port>` | `--transport.game-tcp.port=8039` | Change the declared listener port. |
| `--transport.<name>.enabled=<bool>` | `--transport.game-udp.enabled=false` | Enable or disable a declaration. |
| `--transport.<name>.property.<key>=<value>` | `--transport.browser.property.ssl=true` | Change a supported option for that provider. |
| `--service.<name>.port=<port>` | `--service.rest.port=9998` | Change declared HTTP service port. |
| `--service.<name>.enabled=<bool>` | `--service.rest.enabled=false` | Toggle a declared HTTP service. |
| `--extension.<key>=<value>` | `--extension.custom-value-2=5` | Supply application configuration. |

Endpoint declarations must exist in XML before overriding them. Names are
not provider types. There is no override for changing a provider, its
dependency or its per-listener bind address. If disabling a Stream listener, update or disable
its dependent Datagram companion so every remaining dependency is valid. For the bundled game listener, use `--transport.game.port=8039`.

| Host | Configuration selection | Override example |
| --- | --- | --- |
| Spring Boot, Micronaut, Quarkus | `tenio.config=server.xml` | `tenio.overrides.transport.game.port=8039` |
| Vert.x | Supply the configuration path to the integration | `Map.of("transport.game.port", "8039")` |

For paths containing spaces, quote the entire argument as appropriate for
your terminal. JVM properties such as the TLS path must precede `-jar`;
application overrides follow the JAR filename. Integration host configuration
sources follow their host's precedence before passing the final override map
to TenIO.

## Configuration recipes

### Minimal TCP-only local application

```xml
<Server schemaVersion="2">
    <Network>
        <Transports>
            <Transport name="tcp" provider="nio-tcp" port="8032"/>
        </Transports>
    </Network>
</Server>
```

Uses loopback, bounded NIO connections, bounded virtual admissions, and all other
documented defaults. It does not open UDP, WebSocket or HTTP.

### Add browser clients without UDP

```xml
<Transports>
    <Transport name="tcp" provider="nio-tcp" port="8032"/>
    <Transport name="browser" provider="netty-websocket" port="8033"/>
</Transports>
```

Replace the existing `Network/Transports` section with this fragment. Both
listeners share the configured server address. Native and browser clients
use their corresponding server ports and the supported application protocol.

### TCP with dependent UDP

```xml
<Transports>
    <Transport name="tcp" provider="nio-tcp" port="8032"/>
    <Transport name="udp" provider="nio-udp" port="20004" depends-on="tcp"/>
</Transports>
```

One UDP reader independent from NIO TCP by default. Add the required validated datagram
access handlers before starting; no independent UDP authentication.

### Multiple workers on one PC

Use a distinct server ID and nonconflicting ports for each JVM. For two
copies of the same XML declaring `tcp` and `browser`:

```cmd
java -jar my-server.jar --config=server.xml --server-id=worker-1 --transport.tcp.port=19001 --transport.browser.port=19002
java -jar my-server.jar --config=server.xml --server-id=worker-2 --transport.tcp.port=19003 --transport.browser.port=19004
```

Run each in its own terminal. If UDP or HTTP is enabled, override those
ports too. This creates two framework instances, not automatic distributed
world ownership, shared persistence or cross-worker routing. Those belong
to the application.

## Diagnostics and troubleshooting

Read startup messages before attempting client connections. Named-provider
configuration prints the effective provider names, addresses/ports, enabled
state, worker allocation and option values. `Defaults applied` lists omitted
settings resolved by the parser. The effective runtime log labels overridden
fields with `[overridden]` where those fields have runtime log paths; the
provider summary also shows disabled endpoints and the derived effective datagram receive limit in bytes. Application admission and Player/Room execution limits are separate from outbound delivery (PROP_MAX_CONCURRENT_ADMISSIONS, PROP_MAX_PENDING_PLAYER_COMMANDS, PROP_MAX_PENDING_ROOM_COMMANDS, PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE). Retired request-queue settings and legacy queue property names are rejected for named configuration. Provider options are not represented by artificial global scalar values.

For an invalid named provider configuration, startup fails with the offending
field, the allowed value or range and a reference to this manual and the full
XML example. It does not silently change a bad port or select another provider.

| Symptom | Corrective action |
| --- | --- |
| Unknown provider | Use one of the supported providers listed in this manual. |
| Unknown property or override | Match the exact XML key and provider scope. Check the tables above. |
| Duplicate endpoint name | Give each transport and HTTP service a unique name. |
| Duplicate reliable port or listener name | Use unique names and distinct reliable ports. Multiple Stream declarations of one provider are valid. |
| Invalid Datagram dependency | Use the exact name of an enabled compatible Stream or Message listener; a provider ID, disabled listener or Datagram endpoint is not a valid dependency. |
| Built-in NIO companion dependency error | Point `depends-on` to enabled compatible reliable declarations. |
| Reader count error with UDP | For NIO keep the total channels within 64, readers within 16 and the reader buffer within 65507. |
| Port conflict in XML | Assign distinct reliable listener and HTTP ports; Datagram listeners may share a numerical reliable port. |
| Bind failure after validation | Check whether the address exists on the host or a process already occupies the endpoint. |
| Boolean/integer error | Use `true`/`false` and integers in the documented range. |
| Missing reconnect/datagram subscriber | Register the required active-profile application handlers. |
| TLS initializer error | Check the JKS file, secret password, keys and certificate trust. |
| Primary receive timeout not scheduled | Check that both scan interval and timeout are positive; the default is 0 for each. |
| Local client rejected under load | Check the shared per-IP limit, player limit, application validation and actual pending connections before adjusting limits. |
| Missing external config | Verify path and working directory; use explicit `--config=` for standalone startup. |

Example correction:

```xml
<!-- INVALID: port outside range and unknown provider -->
<Transport name="tcp" provider="wrong-provider" port="70000"/>
<!-- CORRECT -->
<Transport name="tcp" provider="nio-tcp" port="8032"/>
```

The launcher requires `Network/Transports`. A named document may omit the schema marker.
Raw `Network/Sockets`, `socket.*`, `tcp-transport-selection`, provider-global worker or buffer keys
and retired inbound queue settings fail validation. Declare the provider and all of its options
on the named endpoint. Ordinary response routing
uses the selected connection capability and exact owner, not the listener
name or provider ID. Queue count settings are the connection-prefixed schema
2 names above. `max-connection-response-queue-bytes` bounds each reliable connection and its Datagram companion; the separate automatically derived aggregate bound cannot be disabled.

## Deployment checklist

- Pin the actual XML file, application version and distinct server identity.
- Choose only required transports/services, verify bind addresses and ports.
- Configure firewall/proxy access; do not depend on a TCP loopback bind to
  protect the separate HTTP service.
- Keep secrets out of configuration logs and source control.
- Set worker pools and queue bounds from measured behavior, not maximum guesses.
- Verify authentication, reconnection, Datagram validation and TLS where enabled.
- Check startup configuration and readiness logs; connect real clients.
- Run the [benchmarks](../benchmarks/README.md) and application integration tests
  on the intended topology. Results on one machine are not production
  capacity or cross-host acceptance.
- Restart through the application's normal shutdown/startup process after
  changing startup configuration; there is no automatic live rebind.

[Back to TenIO Core](../README.md#configuration-overrides)

## Optional Cluster

Configure server-to-server traffic with the optional XML `Server/Cluster` element.
See the [Cluster settings and activation rules](cluster.md), including reciprocal peer XML,
PKCS12 credential setup, inbound route authorization, admission bounds and the two-node example.
Cluster configuration is separate from the public game listener configuration.

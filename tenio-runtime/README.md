<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Runtime</h1>

<p align="center">
  Game runtime, provider lifecycle, composition and aggregate verification.
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio"><img src="https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat&logo=openjdk&logoColor=white" alt="Java 21 or newer"></a>
  <img src="https://img.shields.io/badge/Source-2.0.0-orange?style=flat" alt="TenIO source">
  <a href="../LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg?style=flat" alt="MIT license"></a>
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio-core/actions/workflows/maven.yml"><img src="https://github.com/congcoi123/tenio-core/actions/workflows/maven.yml/badge.svg" alt="Maven build"></a>
  <a href="https://coveralls.io/github/congcoi123/tenio-core?branch=master"><img src="https://coveralls.io/repos/github/congcoi123/tenio-core/badge.svg?branch=master" alt="Test coverage"></a>
  <a href="https://github.com/congcoi123/tenio-core/commits/master"><img src="https://img.shields.io/github/last-commit/congcoi123/tenio-core?style=flat" alt="Latest commit"></a>
  <a href="https://github.com/congcoi123/tenio-core/issues"><img src="https://img.shields.io/github/issues/congcoi123/tenio-core?style=flat" alt="Open issues"></a>
  <a href="../CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-welcome-brightgreen.svg?style=flat" alt="Contributions welcome"></a>
  <a href="https://discord.gg/ybkNU87Psy"><img src="https://img.shields.io/discord/1146091189456613407?style=flat&logo=discord&logoColor=white&label=Discord" alt="Join the TenIO community"></a>
</p>

<p align="center">
  <a href="../README.md">Core guide</a> ·
  <a href="#module-boundary">Module boundary</a> ·
  <a href="#verification">Verification</a> ·
  <a href="#license">License</a>
</p>

## Module boundary

Game runtime, provider lifecycle, composition and aggregate verification.

Direct reactor dependencies: [tenio-api](../tenio-api/README.md) · [tenio-services](../tenio-services/README.md) · [tenio-transport-spi](../tenio-transport/tenio-transport-spi/README.md) · [tenio-transport-nio](../tenio-transport/tenio-transport-nio/README.md) · [tenio-transport-websocket](../tenio-transport/tenio-transport-websocket/README.md) · [tenio-http](../tenio-http/README.md)

Runtime composes named Stream, Message and Datagram providers. Physical I/O
belongs to the transport modules. HTTP is a separately discovered service;
runtime coordinates its lifecycle via the HTTP service contract without
constructing a Jetty server.

Runtime owns provider-neutral framing, connection admission, generation-fenced
Player attachment and recovery, response routing, event delivery and controller
discovery. The internal reliable Connection context holds decoder state, association
metadata, outbound queues and accounting, not native socket or selector handles.
StreamIngress reconstructs complete packets from ordered bytes. MessageIngress
decodes complete reliable messages. DatagramIngress validates complete packets,
listener ownership and peer associations. The internal DatagramIoHandler forwards
validated requests and accounts for rejected application delivery. ConnectionLifecycle
coordinates login, recovery, companion admission and connection cleanup.

Bounded admission accepts authentication tasks without a waiting request queue.
Decoded Player input uses the shared virtual-thread execution service. The
Stream endpoint owns bounded byte handoff and framed output; the Message endpoint sends complete
payloads. Both use a shared per-connection outbound route and dispatcher for queue admission,
ordering, delivery policies and final writes, including the authenticated Datagram companion.
OutboundRouter resolves the exact physical endpoint for reliable and Datagram output.
Either named reliable listener kind may have an explicitly configured Datagram companion.

See the [transport relationship guide](../docs/transports/README.md) and
[transport data flow](../docs/transports/data-flow.md) for admission, framing,
execution, backpressure and response delivery.

The parent POM is `tenio-core`.
For a standalone application, depend on this runtime JAR and call
`ApplicationLauncher.run(MyServer.class, args)` from your main class. See the
[root installation guide](../README.md#standalone-java-application).

The room registry configures and publishes default and custom Rooms. Each
Room owns its membership. PlayerManager owns server-side Player registration.

The [lifecycle guide](../docs/lifecycle/README.md) defines Player, Connection, recovery, room and channel ownership, including generation-fenced responses. The optional immutable Datagram connection holds its exact peer, sender and owning reliable identity; it is retired with that owner. See the [connection contract hierarchy](../docs/transports/README.md#2-player-and-physical-connection).

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../README.md#installation) for the source coordinates.

```cmd
mvn.cmd -pl tenio-runtime -am package
```

## Configuration

See the [complete XML configuration manual](../docs/configuration-overrides.md)
for named transports, services, all XML properties, defaults, startup validation,
CLI overrides, and deployment examples. The [bundled configuration](src/main/resources/configuration.tenio.xml)
starts one named Stream listener; the [complete example](../configuration.example.xml) demonstrates
all supported providers. Admission saturation is reported by the existing typed
connection and Datagram validation result events; the fallback warning is bounded.
Only actual outbound capacity or policy rejection warnings remain in production.
The optional primary receive timeout applies to authenticated Stream and Message
connections, not Datagram activity or Player reconnect grace.

Runtime owns concrete registry managers, server orchestration, framing codecs and physical write/drain.
Services owns the bounded OutboundQueue data structure and supplied Default application policies.
Application contracts are declared in tenio-api; ManagedConnection holds the physical state and its exact
companion association. RuntimeServerApi and RuntimeResponse adapt public contracts to the live server.
Player and Room remain application extension points. See the [module ownership and naming guide](../docs/module-boundaries.md).

## Verification

Run the complete Maven reactor build from the root, including the shared runtime tests and Checkstyle.

```sh
mvn clean verify checkstyle:check
```

## License

TenIO is available under the [MIT License](../LICENSE).

## Contributing
See the [checklist](../CHECKLIST.md) and [contribution guide](../CONTRIBUTING.md).

> Happy coding !

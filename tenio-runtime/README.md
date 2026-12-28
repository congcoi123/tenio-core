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
  <img src="https://img.shields.io/badge/Source-2.0.0-orange?style=flat" alt="TenIO 2.0.0 source">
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

Netty WebSocket listener and Jetty HTTP listener live in [tenio-transport-websocket](../tenio-transport/tenio-transport-websocket/README.md) and [tenio-http](../tenio-http/README.md). Runtime owns provider-neutral stream protocol, bounded admission and drain, recovery attachment and event delivery, plus internal connection context (provider-owned datagram return routes, queues, decoder state, lifecycle transitions and transport counters; no native socket or selector handles), the existing application pipeline, service lifecycle, controller discovery, Common dependency and full test suite.
Runtime connection ownership and the unified EventConnectionEstablishedResult callback expose an immutable API refusal observation, not the physical provider facade or native socket. Rejected address-policy admissions never register an application connection; the owning endpoint closes the physical peer. Datagram companion validation remains separate. The runtime artifact contains no concrete NIO, Netty or Jetty imports and no native socket or selector handles. StreamIngress owns only byte framing and decoded message admission; StreamEndpoint, StreamPacketEndpoint and StreamPacketEncoder own the common stream lifecycle and framing, with physical I/O entirely in the provider. Packet metadata uses TransportKind; it is not serialized into the wire format. Named startup consumes the validated provider plan directly, with no synthetic raw selector, provider-global worker/buffer/TLS values or pilot fallback. Named Stream plans are indexed by listener name rather than a synthetic socket slot. The runtime binds all named Stream endpoints before opening their shared admission gate; each owns its capacity and physical routes. Each Datagram companion is scoped to the declared set of eligible Stream listeners, with immutable physical ownership and per-connection port advertisement. A tagged return route is created for authentication; the known-packet path checks exact listener scope without allocating a wrapper per packet. See the [transport relationship guide](../docs/transports/README.md). Connection-owned application queues are retired; authentication uses bounded virtual admission and decoded Player input uses the shared execution service. Outbound delivery retains its own queue limits; datagram receive limits are resolved by the selected provider schema. All game listeners use validated named plans. The HTTP service has its own validated identity and shares the configured server address. No legacy WebSocket listener or fallback is packaged. OutboundRouter resolves
reliable and datagram paths by exact endpoint ownership; endpoints retain
local framing and accounting. There is no transport-label switch in the
response builder or network writer. The historical Zero socket handler, native connection context, lookup index and socket utility exist only in benchmark test sources.
The parent POM is `tenio-core`.
For a standalone application, depend on this runtime JAR and call
`ApplicationLauncher.run(MyServer.class, args)` from your main class. See the
[root installation guide](../README.md#standalone-java-application).

The room registry configures and publishes default and custom Rooms. Each
Room owns its membership. PlayerManager owns server-side Player registration.

The [lifecycle guide](../docs/lifecycle/README.md) defines Player, Connection, recovery, room and channel ownership, including generation-fenced responses.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../README.md#installation) for the 2.0.0 source coordinates.

```cmd
mvn.cmd -pl tenio-runtime -am package
```

## Configuration

See the [complete XML configuration manual](../docs/configuration-overrides.md)
for named transports, services, all XML properties, defaults, startup validation,
CLI overrides, and deployment examples. The [bundled configuration](src/main/resources/configuration.tenio.xml)
starts TCP only; the [complete example](../configuration.example.xml) demonstrates
all supported providers. Admission saturation is reported by the existing typed
connection and Datagram validation result events; the fallback warning is bounded.
Only actual outbound capacity or policy rejection warnings remain in production.
The optional primary receive timeout applies to authenticated Stream and Message
connections, not Datagram activity or Player reconnect grace.

## Verification

Run the complete Maven reactor build from the root, including the shared runtime tests and Checkstyle.

```sh
mvn clean verify checkstyle:check
```

## License

TenIO is available under the [MIT License](../LICENSE).

## Changelog
See the [changelog](../CHANGELOG.md) for version history.

## Contributing
See the [checklist](../CHECKLIST.md) and [contribution guide](../CONTRIBUTING.md).

> Happy coding !

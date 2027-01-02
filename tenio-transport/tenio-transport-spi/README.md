<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Transport SPI</h1>

<p align="center">
  Transport provider contracts, capabilities, channel and configuration primitives.
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio"><img src="https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat&logo=openjdk&logoColor=white" alt="Java 21 or newer"></a>
  <img src="https://img.shields.io/badge/Source-2.0.0-orange?style=flat" alt="TenIO source">
  <a href="../../LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg?style=flat" alt="MIT license"></a>
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio-core/actions/workflows/maven.yml"><img src="https://github.com/congcoi123/tenio-core/actions/workflows/maven.yml/badge.svg" alt="Maven build"></a>
  <a href="https://coveralls.io/github/congcoi123/tenio-core?branch=master"><img src="https://coveralls.io/repos/github/congcoi123/tenio-core/badge.svg?branch=master" alt="Test coverage"></a>
  <a href="https://github.com/congcoi123/tenio-core/commits/master"><img src="https://img.shields.io/github/last-commit/congcoi123/tenio-core?style=flat" alt="Latest commit"></a>
  <a href="https://github.com/congcoi123/tenio-core/issues"><img src="https://img.shields.io/github/issues/congcoi123/tenio-core?style=flat" alt="Open issues"></a>
  <a href="../../CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-welcome-brightgreen.svg?style=flat" alt="Contributions welcome"></a>
  <a href="https://discord.gg/ybkNU87Psy"><img src="https://img.shields.io/discord/1146091189456613407?style=flat&logo=discord&logoColor=white&label=Discord" alt="Join the TenIO community"></a>
</p>

<p align="center">
  <a href="../../README.md">Core guide</a> ·
  <a href="#module-boundary">Module boundary</a> ·
  <a href="#verification">Verification</a> ·
  <a href="#license">License</a>
</p>

## Module boundary

Provider capabilities and provider IDs are SPI concepts. `TransportProviders` discovers Stream, Message
and Datagram factories during setup, rejects duplicate or malformed identifiers, and returns a concrete
Stream provider registry or immutable listener indexes. `ClientConnection` is the framework-owned
physical connection facade with one idempotent close operation; providers implement `TransportConnection`
rather than duplicating facade lifecycle state. The runtime alone owns live connection registration. The application-facing TransportKind describes communication boundaries without requiring a dependency on SPI. Each provider supplies its schema and lifecycle binding through SPI discovery.

Transport provider contracts, capabilities, channel and configuration primitives.

Direct reactor dependencies: none (JDK 21 only).

No third-party runtime dependency is declared by this module. The contracts use no
native selector or socket-channel implementation types. The shared integration tests are in the runtime module.

## Provider-owned configuration

Implement `TransportConfigurationSchema` and register its public implementation in
`META-INF/services/com.tenio.core.transport.configuration.TransportConfigurationSchema`.
Declare a stable provider ID, public option defaults and canonical validation
rules through `TransportOption`. Declare the port namespace and any companion
provider requirement. Discovery through `TransportConfigurationSchemas`
rejects duplicate IDs. Schema implementations must be side-effect free: no
network binding at configuration time and no secrets in public option values.

Schema discovery is not transport activation. A single-stream provider also
implements `DrainableStreamTransportProvider` and registers its factory
in `META-INF/services/com.tenio.core.transport.api.TransportProvider`.
The factory ID must match the schema ID. The shared runtime listener owns
admission, framing, authenticated connections, queued replies and cleanup.
The public, normalized `max-connections` setting bounds admitted routes
and is not forwarded as a native socket option. Unknown provider options
are forwarded unchanged after normalization. An enabled schema without a
compatible factory fails startup explicitly.

The runtime can create several independently named listeners from one
registered Stream provider factory. Each uses a distinct port and its own
normalized configuration and capacity. The current Stream adapter requires one
reliable ordered bidirectional byte stream per physical connection; it does not
interpret multiplexed independent streams as separate authenticated Players.

A connectionless listener implements DatagramListenerProvider and registers
in META-INF/services/com.tenio.core.transport.api.DatagramListenerProvider.
Its schema declares a datagram port, option rules and any required companion.
The provider validates the receive bound, binds the exact configured endpoint,
reports its actual address and starts dispatch only upon activation. The
BoundDatagramListener.Listener callbacks receive complete packets and a
borrowed DatagramSender route, not a native socket. The runtime validates
association and ownership; the provider is responsible for physical send,
receive and cleanup. Multiple connectionless companions are supported. Runtime scopes each to its exact named Stream dependencies and retains the actual provider-owned return route. The transport SPI does not decide which Player may attach.

A reliable Message listener registers `MessageListenerProvider` using the same
identifier as its schema. It validates options, binds an inactive exact endpoint,
activates acceptance explicitly and delivers complete owned message arrays and
terminal physical connection callbacks through `BoundMessageListener.Listener`.
It handles negotiation and fragmentation and exposes a `ReliableMessageChannel`
with local write capacity and completion. Inbound messages and closure use the bound listener callback,
not a second channel receiver. Player admission and application
packet dispatch remain runtime responsibilities; write completion is not
remote acknowledgement. Runtime selects the exact owning endpoint for resolved
reliable or datagram delivery; a provider does not change application response routing.


A Datagram configuration schema must resolve its complete-payload receive limit with `datagramReceiveLimit` using its canonical options and the selected companion options. Runtime does not interpret provider-specific buffer names.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../../README.md#installation) for the source coordinates.

```cmd
mvn.cmd -pl tenio-transport-spi -am package
```

## Verification

Run the complete Maven reactor build from the root, including the shared runtime tests and Checkstyle.

```sh
mvn clean verify checkstyle:check
```



## License

TenIO is available under the [MIT License](../../LICENSE).

## Contributing
See the [checklist](../../CHECKLIST.md) and [contribution guide](../../CONTRIBUTING.md).

> Happy coding !

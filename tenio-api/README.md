<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO API</h1>

<p align="center">
  Application-facing server and service contracts.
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

ServerApi, Player, Room, Channel and Connection contracts, room settings,
default slot/credential policies, responses, provider-neutral event
callbacks, recovery policy/results, annotations, replication and room discovery.
Room implementations own their membership through the `Room` contract.
Uses the JDK and TenIO Common for shared data messages and room-builder logging.
No runtime or transport-provider dependency. The empty `Manager` marker has
been removed; concrete lifecycle and service contracts remain independent.
`EventPlayerRequestRejected` and `PlayerRequestRejectionReason` describe optional
mailbox and rate-limit notifications without exposing runtime execution internals.

The initial Cluster request contract provides immutable payloads, exact route
identifiers and an asynchronous peer request handler. These types can be used
with the API JAR alone. The optional provider and its startup settings are described in the [Cluster guide](../docs/cluster.md).

Connection exposes provider-neutral metadata and explicit close, not native
handles, decoder state, mutable queues, association publication or transport
accounting. Player exposes its authenticated incarnation ID and optional Connection without ownership setters.
Ordinary responses address Player; control replies address Connection.
`TransportKind` classifies Stream, Message and Datagram framing boundaries without exposing a fixed list of provider implementations. The primary kind is available via `getTransportKind()`; the `hasDatagramAssociation()` flag is distinct from current route availability. Connection reports reliable and available datagram routes; applications choose
DeliveryRoute without inspecting the concrete transport. `ServerApi.getDatagramPort(Connection)` advertises an available separately bound companion only for the exact live connection; it replaces the server-global UDP port getter and does not imply peer authentication. See the [lifecycle guide](../docs/lifecycle/README.md) and [transport relationships](../docs/transports/README.md).
Use server operations for login, logout and recovery. The provider-facade refusal and packet-write
callbacks stay in runtime until their SPI/packet parameters can be decoupled.
Planned Cluster public contracts and event interfaces belong here, without
a dependency on the optional implementation.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../README.md#installation) for the 2.0.0 source coordinates.

```cmd
mvn.cmd -pl tenio-api -am package
```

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

Public `EventConnectionEstablishedResult` accepts a single `ConnectionAdmission<D>` value.
Use `isRefused()` for every rejection and `result()` for the precise reason:
server Player capacity, live admission capacity, per-IP capacity or a banned peer. Only SUCCESS permits
application login, not automatic authentication. A refusal before registration has
`refusal()` peer metadata and empty `connection()` and `message()`. A refusal due to
server Player or live admission capacity retains the registered Connection for a final reply before the
runtime closes it; `refusal()` is empty because it describes pre-registration peers only.
No expected address-policy rejection is exposed as an exception. Datagram access
also reports `REACHED_MAX_CONCURRENT_ADMISSIONS` before validation, with null Player
and an empty convey ID. Capacity observers must be nonblocking and thread-safe.

`EventWriteMessageToConnection` uses the API Packet contract.
No concrete provider facade crosses this application boundary.

> Happy coding !

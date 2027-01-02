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

ServerApi, extensible Player and Room contracts, concrete Channel and Packet values,
provider-neutral Connection contracts, room settings,
slot/credential policy contracts, responses, provider-neutral event
callbacks, recovery policy/results, annotations, replication and room discovery.
Room implementations own their membership through the `Room` contract.
Both application-managed reconnection events and `RecoveryPolicy`/`RecoveryManager`
contracts are available to applications; see the [reconnection guide](../docs/reconnection.md).
`SwitchedPlayerRoleInRoomResult` distinguishes absent membership, target role
capacity and explicit participant slot availability. Both directional role-switch
events use this shared result. See the [room role switching guide](../docs/framework-services.md#room-role-switching).
Uses the JDK and TenIO Foundation for shared data messages and room-builder logging.
No runtime or transport-provider dependency. Application registration annotations, including `EventHandler` and `Setting`, are API contracts.

Application extension points: `ConnectionFilter`, `OutboundQueuePolicy`,
`DatagramPacketPolicy`, `ClientCommandPolicy`, `BinaryPacketCompressor`, `BinaryPacketEncryptor`,
`RecoveryPolicy` and room strategies. Register the server policies as active application beans.
Queue policies inspect a read-only `QueueView`; Datagram policies return a named `DecodedDatagram` result.
Services supplies concrete defaults and bounded queue state. Runtime coordinates admission, I/O,
queue dispatch and exact connection association validation. InitialRoomSetting declares application
strategies; null means that registration installs the corresponding fresh Services default.
Player and Room remain application extension points; the framework owns concrete Channel and Packet values.
`EventPlayerRequestRejected` and `PlayerRequestRejectionReason` describe optional
mailbox and rate-limit notifications without exposing runtime execution internals.

The Cluster request contract provides immutable payloads, exact route
identifiers and an asynchronous peer request handler. These types can be used
with the API JAR alone. The optional provider and its startup settings are described in the [Cluster guide](../docs/cluster.md).

`Connection` exposes common read-only identity, peer, kind and activation.
`ReliableConnection` adds the authenticated primary route's lifecycle, close
and accounting; its concrete public subtypes are `StreamConnection` and
`MessageConnection`. `Player.getConnection()` exposes an optional reliable
connection without ownership setters. The optional `DatagramConnection`
exposes its own immutable peer, routing identifier (`getRoutingId()`) and exact reliable owner;
absence is represented by `Optional.empty()`, not a sentinel. Availability
is advisory and distinct from attachment. Ordinary responses address Player;
control replies address the exact reliable owner. Applications choose
`DeliveryRoute` independently of the provider. `ServerApi.getDatagramPort(ReliableConnection)`
advertises an available separately bound companion only for the exact live
reliable route; it does not imply peer authentication. See the [lifecycle guide](../docs/lifecycle/README.md) and [transport relationships](../docs/transports/README.md).
Use server operations for login, logout and recovery. Connection admission
results and packet-write callbacks use API values. Cluster event interfaces
and peer messaging contracts do not depend on the optional implementation.

Public `EventConnectionEstablishedResult` accepts a single `ConnectionAdmission<D>` value.
Use `isRefused()` for every rejection and `result()` for the precise reason:
server Player capacity, live admission capacity, per-IP capacity or a banned peer. Only SUCCESS permits
application login, not automatic authentication. A refusal before registration has
`refusal()` peer metadata and empty `connection()` and `message()`. A refusal due to
server Player or live admission capacity retains the registered Connection for a final reply before the
runtime closes it; `refusal()` is empty because it describes pre-registration peers only.
No expected address-policy rejection is exposed as an exception. Datagram access
also reports `REACHED_MAX_CONCURRENT_ADMISSIONS` before validation, with null Player
and an null `DatagramConnection`. Capacity observers must be nonblocking and thread-safe.

`EventWriteMessageToConnection` uses the API Packet contract.
No concrete provider facade crosses this application boundary.

See the [module ownership and naming guide](../docs/module-boundaries.md).

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../README.md#installation) for the source coordinates.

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

## Contributing
See the [checklist](../CHECKLIST.md) and [contribution guide](../CONTRIBUTING.md).

> Happy coding !

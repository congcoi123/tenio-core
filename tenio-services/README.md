<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Services</h1>

<p align="center">
  Player recovery, entity implementations and framework services.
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

Default player and room entities, default address/Datagram/outbound and room policies,
bounded outbound queue, bounded recovery and replay, internal player incarnation registry,
generation fencing, command admission and dispatch, replicated state and room
discovery implementations, operational and performance history.

The Default prefix is reserved for supplied implementations of application contracts in this module.
Server-level policies are selected by active `@Component`/`@Bean` registrations against the interface;
Player/Room are extended per entity and room strategies are selected via settings. Runtime-managed
recovery, discovery and replication instances are not themselves automatic bean overrides.
Other independent service algorithms use descriptive concrete names. Services owns policy decisions
and bounded state; Runtime selects defaults and connects these services to registered entities,
provider callbacks and application events. See the [module ownership and naming guide](../docs/module-boundaries.md).

Depends on [tenio-api](../tenio-api/README.md) and TenIO Foundation for shared messages, logging and the player clock. Runtime wires the services. Services do not select transports or perform native I/O. DefaultRoom owns its identity index and publishes immutable member and role list
snapshots. Room admission keeps the original Player and preserves its authentication,
retention and connection state. Both directions of role switching use the same
capacity result (`TARGET_ROLE_FULL`); invalid or occupied explicit participant
slots report `TARGET_SLOT_UNAVAILABLE`.
The recovery implementation owns tokens, expiry and replay retention; runtime
coordinates attachment and event delivery. See the [reconnection guide](../docs/reconnection.md)
for retention, token claims and snapshot/replay examples. The internal PlayerOwnership and
ConnectionOwnership capabilities publish binding state on the same instances;
custom players should extend DefaultPlayer or provide equivalent atomic ownership.
The internal incarnation is a single final lifetime token; Player properties and
activity timestamps remain on the Player. The registry stores one immutable binding
for the current physical owner and replaces it only when ownership changes.

BoundedAdmission starts on-demand virtual authentication tasks without a waiting
request queue. Its typed submission result distinguishes saturation from an inactive
or stopping service. CommandDispatcher separately provides the shared bounded
Player/Room execution layer; provider callbacks do not own decoded-message queues.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../README.md#installation) for the source coordinates.

```cmd
mvn.cmd -pl tenio-services -am package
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

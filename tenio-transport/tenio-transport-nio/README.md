<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Transport NIO</h1>

<p align="center">
  Java NIO TCP and independent UDP transport lifecycle.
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

Java NIO TCP and independent UDP transport lifecycle.

Direct reactor dependencies: [tenio-transport-spi](../tenio-transport-spi/README.md)

No third-party runtime dependency is declared by this module. The shared integration tests are in the runtime module.


The NIO TCP factory can create multiple independent named Stream listener instances on distinct ports. The runtime enforces their individual admission caps and exact outbound ownership. The normal named listener default is the configured Player limit plus concurrent admission headroom, capped at 65,535; retain `max-connections` only as a validated advanced per-listener override. A Datagram companion names one or more eligible Stream or Message listeners (OR eligibility); other reliable listeners may be unpaired. The NIO UDP schema derives the effective receive limit from max-payload-bytes and any eligible NIO Stream reader-buffer-size values, taking the strictest ceiling.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../../README.md#installation) for the source coordinates.

```cmd
mvn.cmd -pl tenio-transport-nio -am package
```

## Named configuration

`NioTcpConfigurationSchema` and `NioUdpConfigurationSchema` own NIO option
defaults, bounds and authenticated companion validation. They are discovered
from this module's service registration before listener initialization.
The `NioTcpStreamTransportProvider` factory registers the canonical
`nio-tcp` ID through the transport SPI. It creates the actual byte-stream listener and
its native stream connections; all listener lifecycle tests use the same provider as the runtime.

## UDP lifecycle

The NioDatagramListenerProvider registers nio-udp through SPI discovery.
It binds through NioDatagramServer independently of either reliable listener kind
and adapts each shared physical socket to a borrowed DatagramSender
without exposing native channels to runtime. TCP likewise owns the accepted socket and selector registration; runtime receives generic provider routes and ordered bytes only. The NIO schema owns socket-buffer option limits and uses the generic Stream admission limit; direct provider construction enforces the same upper hint bounds.
A bounded selector and dispatch queue are assigned to each configured reader.
Binding completes before activation; oversized packets and queue overflow
are dropped rather than decoded as truncated frames. Every bound socket
is closed on shutdown or failed registration. Runtime owns authentication,
packet policy, associations and command dispatch; UDP is not an independent
login transport. Select `nio-tcp` and `nio-udp` in named XML. NIO is the
only built-in TCP/UDP engine.

### Configured TCP
Each named listener uses one acceptor and one shared selector owner on daemon platform
threads. Accepted sockets have no individual selector or idle transport thread. A bounded
coalesced state-update notification wakes the owner when interest or drain state changes.
Only the owner performs socket I/O; ordered callbacks and local write completions run on
demand on virtual tasks, so a blocked callback pauses only its own stream. Per-connection
byte and write-count limits, partial-write resumption and monotonic drain deadlines still
apply. Stopping admission leaves handed-off connections on the shared owner until the last
connection retires.

The named `nio-tcp` provider exposes reliable ordered byte streams. It uses the configured
address and port, bounded connections, existing TenIO framing and Player
routing. See the
[configuration manual](../../docs/configuration-overrides.md).

The UDP companion defaults to one exclusive datagram socket. Omit reader-workers and cache-size in normal XML; explicit advanced values are independent (readers times channels per reader). Omit buffer and max-payload options unless a measured application requirement warrants a validated override. A bounded,
explicit multi-channel configuration requests address reuse and port reuse
where supported. If any socket fails to bind, close the entire group instead
of silently reverting to one socket.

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

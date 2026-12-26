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
  <img src="https://img.shields.io/badge/Status-Unreleased-orange?style=flat" alt="Unreleased source">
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


The NIO TCP factory can create multiple independent named Stream listener instances on distinct ports. The runtime enforces their individual admission caps and exact outbound ownership. The current Datagram companion names one exact enabled Stream listener; additional Stream instances can be unpaired. The provider schema derives sizing from that named peer, not the first matching NIO provider. The NIO UDP schema resolves the complete datagram receive limit from the selected NIO stream's reader-buffer-size; old socket worker and buffer scalars are not generated in named configuration.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../../README.md#installation) for unreleased source coordinates.

```cmd
mvn.cmd -pl tenio-transport-nio -am package
```

## Named configuration

`NioTcpConfigurationSchema` and `NioUdpConfigurationSchema` own NIO option
defaults, bounds and authenticated companion validation. They are discovered
from this module's service registration before listener initialization.
The `NioTcpStreamTransportProvider` factory registers the canonical
`nio-tcp` ID through the transport SPI.

## UDP lifecycle

The NioDatagramListenerProvider registers nio-udp through SPI discovery.
It binds through NioDatagramServer independently of the Zero stream engine
and adapts each shared physical socket to a borrowed DatagramSender
without exposing native channels to runtime. TCP likewise owns the accepted socket and selector registration; runtime receives generic provider routes and ordered bytes only. The NIO schema owns socket-buffer option limits and uses the generic Stream admission limit; it does not depend on raw runtime fixture settings.
A bounded selector and dispatch queue are assigned to each configured reader.
Binding completes before activation; oversized packets and queue overflow
are dropped rather than decoded as truncated frames. Every bound socket
is closed on shutdown or failed registration. Runtime owns authentication,
packet policy, associations and command dispatch; UDP is not an independent
login transport. Select `nio-tcp` and `nio-udp` in named XML. NIO is the
only built-in TCP/UDP engine. Historical Zero comparison classes exist solely
in the benchmark test source tree, never the runtime JAR.

### Configured TCP
The named `nio-tcp` provider is the primary TCP candidate. It uses the configured
address and port, bounded connections, existing TenIO framing and Player
routing. The local pilot remains separate for verification. See the
[configuration manual](../../docs/configuration-overrides.md).

The UDP companion defaults to one exclusive datagram socket. A bounded,
explicit multi-channel configuration requests address reuse and port reuse
where supported. If any socket fails to bind, close the entire group instead
of silently reverting to one socket.

## Verification

Run the complete Maven reactor build from the root, including the shared runtime tests and Checkstyle.

```sh
mvn clean verify checkstyle:check
```



## License
The [TenIO](https://github.com/congcoi123/tenio) project is available under the [MIT](../../LICENSE) License.

## Changelog
Please check out the [changelog](../../CHANGELOG.md) for more details.

## Contributing
Please check out the [checklist](../../CHECKLIST.md) and [contributing guideline](../../CONTRIBUTING.md) for more details.

> Happy coding !

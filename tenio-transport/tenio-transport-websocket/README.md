<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Transport WebSocket</h1>

<p align="center">
  Netty WebSocket listener and physical connection adapter.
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

Netty WebSocket listener and physical connection adapter.

Direct reactor dependencies: [tenio-transport-spi](../tenio-transport-spi/README.md)

Declares the specific Netty Common, Buffer, Transport, Handler and HTTP codec dependencies rather than netty-all. QUIC, HTTP/3 and WebTransport are intentionally outside 2.0.0. All WebSocket listeners are provided by `NettyMessageListenerProvider` through the reliable message SPI. This module owns TLS, handshake validation, frame reassembly, control frames, physical writes and physical retirement. Runtime routes reliable responses to
the exact admitted message endpoint without a WebSocket-specific application route. Runtime supplies the application packet codec, admission and Player command dispatch. The shared integration tests run through the runtime reactor. Binary payloads are reassembled before delivery; empty binary payloads close with 1002, text closes with 1003, and ping/pong remains transport-owned. The retired runtime-owned bridge is retained only in benchmark test sources.

## Named configuration

`WebSocketConfigurationSchema` declares the WebSocket reader/producer settings,
socket buffer defaults and boolean TLS setting. The module registers the schema
for discovery before runtime listener startup.


Named Message provider worker, buffer and SSL options remain in the validated provider plan; they are not duplicated as global runtime settings.

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../../README.md#installation) for unreleased source coordinates.

```cmd
mvn.cmd -pl tenio-transport-websocket -am package
```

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

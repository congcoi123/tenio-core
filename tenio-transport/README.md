<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Transport</h1>

<p align="center">
  Maven parent for transport contracts and providers.
</p>

<p align="center">
  <a href="https://github.com/congcoi123/tenio"><img src="https://img.shields.io/badge/Java-21%2B-ED8B00?style=flat&logo=openjdk&logoColor=white" alt="Java 21 or newer"></a>
  <img src="https://img.shields.io/badge/Status-Unreleased-orange?style=flat" alt="Unreleased source">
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

Transport leaves own native I/O and channel retirement. Runtime has no direct concrete provider class or native socket/selector dependency. The shared byte framing and application connection lifecycle stay in runtime. Provider IDs identify implementations; public TransportKind describes Stream, Message and Datagram semantics independently. Raw fixture selection, pilot settings and raw NIO configuration adapters are not SPI contracts; they are scoped to runtime compatibility.

The transport parent organizes the SPI, NIO and WebSocket modules.
It is a Maven POM, not a game runtime JAR.

- [SPI](tenio-transport-spi/README.md)
- [NIO](tenio-transport-nio/README.md)
- [WebSocket](tenio-transport-websocket/README.md)

Stream protocol, application admission and outbound owner routing live in [runtime](../tenio-runtime/README.md). Each named Stream listener is a separate provider instance and owns its bound port and cap; provider identity alone does not select an outbound route. Datagram companions are associated with the exact named Stream, not an implementation ID. Physical provider I/O remains in its transport module. See the [transport relationship guide](../docs/transports/README.md).

## Verification

Run the reactor verification from the repository root.

## License
The [TenIO](https://github.com/congcoi123/tenio) project is available under the [MIT](../LICENSE) License.

## Changelog
Please check out the [changelog](../CHANGELOG.md) for more details.

## Contributing
Please check out the [checklist](../CHECKLIST.md) and [contributing guideline](../CONTRIBUTING.md) for more details.

> Happy coding !

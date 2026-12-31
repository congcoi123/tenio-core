<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Cluster</h1>

<p align="center">
  Optional authenticated private peer messaging.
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
  <a href="#usage">Usage</a> ·
  <a href="#verification">Verification</a> ·
  <a href="#license">License</a>
</p>

## Usage

Add the optional artifact to a peer application alongside tenio-runtime.
See the [Cluster configuration and usage guide](../docs/cluster.md) for reciprocal peer setup,
certificate pinning, asynchronous request/response, demand-driven snapshots and application-level
failure handling. The companion `tenio-examples` repository includes a dedicated Cluster Messaging
example (Example 19, `docs/example19.md`) with two JVMs, complete configurations and runnable scripts.

## Verification

Run the [packaged Cluster checks](../docs/cluster.md#verification) against the packaged artifacts.

## License

TenIO is available under the [MIT License](../LICENSE).

## Contributing
See the [checklist](../CHECKLIST.md) and [contribution guide](../CONTRIBUTING.md).

> Happy coding !

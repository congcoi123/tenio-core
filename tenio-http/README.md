<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO HTTP</h1>

<p align="center">
  Jetty HTTP listener and servlet container.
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

Provides HTTP servlet endpoints independently of game connections.
The runtime discovers the named `jetty-http` factory through
`HttpServiceProvider` and coordinates the generic HTTP service lifecycle.
`JettyHttpProvider` is discovered through Java's `ServiceLoader` and creates
`JettyHttp`, which owns the server, connector, servlet container and worker
resources. It binds the configured server address and service port during
activation; a failed bind prevents runtime readiness. The disabled service
does not create an HTTP server.

The module also provides the built-in ping controller, provider-independent JSON responses
(`ApiResponse` and `NoContent` in `com.tenio.core.http.response`), HTTP utility methods
and the configuration contract. REST registration annotations
belong to [tenio-api](../tenio-api/README.md). Runtime coordinates application
controller discovery and passes the servlet mappings to the selected provider.

Direct reactor dependency: [tenio-api](../tenio-api/README.md). TenIO Foundation
supplies shared logging and JSON utilities; Jetty and the Jakarta Servlet API
supply HTTP I/O. See the [HTTP configuration manual](../docs/configuration-overrides.md#http-services-jetty-http).

## Installation

Build from the repository root using Java 21 and Maven. See the [installation guide](../README.md#installation) for the source coordinates.

```cmd
mvn.cmd -pl tenio-http -am package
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

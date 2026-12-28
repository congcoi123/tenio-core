<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Quarkus integration</h1>

<p align="center">
  Embed TenIO in an existing Java application.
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
  <a href="#install">Installation</a> ·
  <a href="#license">License</a>
</p>

> This adapter depends on the matching `tenio-runtime` version. Build both in
> an isolated Maven repository.

The Quarkus adapter starts TenIO from its startup event and shuts it down from its shutdown event. Arc creates application handlers and injects their services. The adapter passes the same instances to Core.

| Adapter | TenIO Core | Quarkus | JDK |
| --- | --- | --- | --- |
| `2.0.0` | `2.0.0` | `3.33.5` in JVM mode | `21` |

## Install

When building from source, use an isolated repository from the TenIO Core root. Install the pinned Common project there first if needed.

```cmd
set "TENIO_M2=%TEMP%\tenio-build-%RANDOM%-%RANDOM%"
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" install
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" -f integrations/quarkus/pom.xml -Dgpg.skip=true install
```

Add the adapter to a Quarkus Maven app.

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-quarkus</artifactId>
    <version>2.0.0</version>
</dependency>
```

Set `tenio.enabled=true` to start TenIO. Set `tenio.config=./config/game-server.xml` to use an external XML file. Relative paths resolve from the working directory. Omitting `tenio.config` uses Core's bundled XML.

## Register handlers

Declare handlers with Jakarta `@Singleton` and the original TenIO annotations, such as `@ClientCommand` or `@EventHandler`. Supply them through a CDI producer so registration uses the same instances Arc created.

```java
import com.tenio.quarkus.TenioComponents;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import java.util.List;

@Singleton
class GameComponents {

    @Produces
    @Singleton
    TenioComponents components(GameCommandPolicy policy, ReadyCommand ready, LoginHandler login) {
        return new TenioComponents(List.of(policy, ready, login));
    }
}
```

Use concrete singleton handlers. Keep CDI interceptors on services injected into those handlers. TenIO XML profiles control TenIO registration. See [TenIO profiles and host-managed beans](../../README.md#tenio-profiles-and-host-managed-beans). Each JVM supports one TenIO server lifetime, so restart the application process after shutting down TenIO.

The Quarkus adapter supports a JVM application with the Arc extension. Native images, live reload, and additional Quarkus extensions have separate compatibility requirements. In an application using Quarkus networking extensions, check the resolved Netty versions against the TenIO Core version.


## Override XML configuration

See [Configuration overrides](../../docs/configuration-overrides.md#embedded-integrations) for the override settings this adapter accepts.


## License

TenIO is available under the [MIT License](../../LICENSE).

## Contributing
See the [checklist](../../CHECKLIST.md) and [contribution guide](../../CONTRIBUTING.md).

> Happy coding !

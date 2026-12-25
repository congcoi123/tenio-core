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
  <a href="#license">License</a> ·
  <a href="../../CHANGELOG.md">Changelog</a>
</p>

> The source adapter depends on `tenio-runtime`. The table records the previously
> published 1.3.0 integration; the new modular application build has not yet been
> independently validated. Use an isolated Maven repository for source builds.

The Quarkus adapter starts TenIO from its startup event and shuts it down from its shutdown event. Arc creates application handlers and injects their services. The adapter passes the same instances to Core.

| Adapter | TenIO Core | Quarkus verified | JDK verified |
| --- | --- | --- | --- |
| `1.3.0` | `1.3.0` | `3.33.5` in JVM mode | `21` |

## Install

When building from source, use an isolated repository from the TenIO Core root. Install the pinned Common project there first if needed.

```cmd
set "TENIO_M2=%TEMP%\tenio-migration-%RANDOM%-%RANDOM%"
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" install
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" -f integrations/quarkus/pom.xml -Dgpg.skip=true install
```

Add the adapter to a Quarkus Maven app.

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-quarkus</artifactId>
    <version>1.3.0</version>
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

This integration was verified with the Quarkus Arc extension and a packaged JVM application. Native images, live reload, and additional Quarkus extensions have separate compatibility requirements. In an application using Quarkus networking extensions, check the resolved Netty versions against the TenIO Core version.

[Published 1.x Example 17](https://github.com/congcoi123/tenio-examples/blob/master/docs/example17.md) contains a runnable JVM application and a TCP walkthrough.

## Override XML configuration

The external example is a published 1.x walkthrough, not verification of the
unreleased 2.0 API. Use the current adapter and in-repository instructions for the
candidate.

See [Configuration overrides](../../docs/configuration-overrides.md#embedded-integrations) for the override settings this adapter accepts.


## License
The [TenIO](https://github.com/congcoi123/tenio) project is available under the [MIT](../../LICENSE) License.

## Changelog
Please check out the [changelog](../../CHANGELOG.md) for more details.

## Contributing
Please check out the [checklist](../../CHECKLIST.md) and [contributing guideline](../../CONTRIBUTING.md) for more details.

> Happy coding !

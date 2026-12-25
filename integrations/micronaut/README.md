<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Micronaut integration</h1>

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

Micronaut creates application beans and injects their services. TenIO registers those same instances and handles the network, events and commands. Closing the Micronaut application context shuts down the TenIO server before Micronaut destroys its beans.

| TenIO Micronaut integration | TenIO Core dependency | Micronaut verified | JDK verified |
| --- | --- | --- | --- |
| `1.3.0` | `1.3.0` | `4.9.4` | `21` |

## Install

When building from source, use an isolated repository from the TenIO Core root. Install the pinned Common project there first if needed.

```cmd
set "TENIO_M2=%TEMP%\tenio-migration-%RANDOM%-%RANDOM%"
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" install
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" -f integrations/micronaut/pom.xml -Dgpg.skip=true install
```

Add the integration to your Micronaut application. Keep Micronaut Java annotation processing (`micronaut-inject-java`) enabled in the application's build.

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-micronaut</artifactId>
    <version>1.3.0</version>
</dependency>
```

## Enable TenIO

Set these properties in your Micronaut application configuration.

```properties
tenio.enabled=true
tenio.config=./config/game-server.xml
```

The starter is opt-in. The XML path is relative to the application working directory unless absolute. If the property is omitted, TenIO loads its bundled classpath XML. To configure a local server, start from the [bundled XML](../../tenio-runtime/src/main/resources/configuration.tenio.xml) and set its server address to `127.0.0.1`.

Run the application on a JVM with the application and dependency classes on its classpath. The integration uses Core's package discovery for built-in components and Micronaut's bean definitions for application components. Each JVM supports one TenIO server lifetime.

## Register a handler

Declare a concrete Micronaut singleton and use the original TenIO class annotation. Put Micronaut AOP advice such as transactions on services injected into the handler. TenIO XML profiles control TenIO registration. Micronaut `@Requires` controls bean availability. See [TenIO profiles and host-managed beans](../../README.md#tenio-profiles-and-host-managed-beans).

```java
import com.tenio.common.data.DataCollection;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.command.client.AbstractClientCommandHandler;
import com.tenio.core.entity.Player;
import jakarta.inject.Singleton;

@Singleton
@ClientCommand(value = 42, name = "Ready")
public final class ReadyCommand extends AbstractClientCommandHandler<Player, DataCollection> {

    private final GameService games;

    public ReadyCommand(GameService games) {
        this.games = games;
    }

    @Override
    public void execute(Player player, DataCollection message) {
        games.ready(player);
    }
}
```

Add a `ClientCommandPolicy` singleton annotated with TenIO's `@Component` to route incoming messages to the command. The standalone SDK client in [Published 1.x Example 16](https://github.com/congcoi123/tenio-examples/blob/master/docs/example16.md) demonstrates login, routing and a reply produced by an injected Micronaut service.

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

<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Spring Boot Starter</h1>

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

Run a TenIO game server inside a Spring Boot application. The starter starts TenIO through Spring’s application context lifecycle and shuts it down when the context closes. Spring creates application handlers and injects their services. The starter passes those same instances to TenIO Core, which handles network I/O, event dispatch, command execution modes and rate limits.

| Starter | TenIO Core | Spring Boot verified | JDK verified |
| --- | --- | --- | --- |
| `1.3.0` | `1.3.0` | `4.2.0` | `21` |

## Install

Use Java 21 and a Spring Boot 4.2 application. When building from source, use an isolated repository from the TenIO Core root. Install the pinned Common project there first if needed.

```cmd
set "TENIO_M2=%TEMP%\tenio-migration-%RANDOM%-%RANDOM%"
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" install
mvn.cmd "-Dmaven.repo.local=%TENIO_M2%" -f integrations/spring-boot/pom.xml -Dgpg.skip=true install
```

Add the starter to the application's `pom.xml`.

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-spring-boot-starter</artifactId>
    <version>1.3.0</version>
</dependency>
```

The starter uses Log4j 2. If the application also uses Spring Boot starters that bring in `spring-boot-starter-logging`, exclude that dependency to keep one logging provider. The leaderboard example POM shows the exclusions for Spring MVC and JPA.

## Configure TenIO

Copy the [default TenIO XML](../../tenio-runtime/src/main/resources/configuration.tenio.xml) to `config/game-server.xml` in your application. For local testing, set the XML's `server-address` property to `127.0.0.1`. The sample opens a TCP listener on port `8032` and activates the `default,metrics` TenIO profiles.

In the Spring application's `src/main/resources/application.properties`, add:

```properties
tenio.enabled=true
tenio.config=./config/game-server.xml
```

| Property | Behavior |
| --- | --- |
| `tenio.enabled` | Defaults to `false`. Set it to `true` to enable the TenIO lifecycle. |
| `tenio.config` | Path to the TenIO XML, relative to the application's working directory unless absolute. If omitted, TenIO loads its bundled classpath XML. |

Spring Boot's `server.port` controls its HTTP server. The TenIO XML controls TenIO listeners independently. An application can expose both, as Example 15 does.

## Start the application

Use the application's usual Spring Boot entry point. This minimal example works with the starter dependency above.

```java
package example.game;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GameApplication {

    public static void main(String[] args) {
        SpringApplication.run(GameApplication.class, args);
    }
}
```

Place the following handler in `example.game` or one of its subpackages. Spring discovers it and TenIO registers it for its initialization event.

```java
package example.game;

import com.tenio.core.handler.event.EventServerInitialization;
import com.tenio.spring.boot.annotation.EventHandler;

@EventHandler(profile = "default")
public final class StartupHandler implements EventServerInitialization {

    @Override
    public void onServerInitialization(String serverName) {
        System.out.println("TenIO ready: " + serverName);
    }
}
```

In IntelliJ, reload the application's Maven project and run `GameApplication.main()` with Java 21. Set the working directory to the application root. The default XML path above comes from `application.properties`, so leave **Program arguments** empty. To override it for one run, use `--tenio.config=path/to/other.xml`.

Look for `[TCP TRANSPORT]`, `[STATE] RUNNING`, and the handler's `TenIO ready` message. Closing the Spring context shuts down TenIO. The starter supports one TenIO server lifetime per JVM, so restart the application process to launch another instance.

## Register a command

Place this class in Spring's component scan path. Supply a Spring-managed `GameService` with a `ready(Player)` method.

```java
import com.tenio.common.data.DataCollection;
import com.tenio.core.command.client.AbstractClientCommandHandler;
import com.tenio.core.entity.Player;
import com.tenio.spring.boot.annotation.ClientCommand;

@ClientCommand(value = 42, name = "Ready", requestsPerSecond = 2, burst = 4)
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

The command needs a TenIO `ClientCommandPolicy` that maps decoded gameplay messages to command code `42`. Register the policy with the integration’s `@Component` wrapper. See [client command routing](../../README.md#client-commands) for the policy contract and packet example.

## Spring-aware TenIO annotations

Import the registration annotations below from `com.tenio.spring.boot.annotation`. Each includes Spring's component stereotype and the corresponding TenIO registration annotation. Use the wrapper on its own.

| Annotation | Registers |
| --- | --- |
| `@Component` | A TenIO component or extension point, such as a packet policy |
| `@EventHandler` | A subscriber to TenIO server events |
| `@ClientCommand` | A client command with its code, execution mode and limits |
| `@SystemCommand` | A system command with its label, usage and execution options |
| `@Setting` | A custom TenIO configuration |
| `@BeanFactory` | A TenIO factory with TenIO `@Bean` methods |
| `@RestController` | A TenIO HTTP controller with TenIO `@RestMapping` methods |

Keep using the Core annotations for fields and methods. For example, put Core's `@Scheduled` on a method of a class annotated with the integration's `@Component`. Spring Boot starts the server through its lifecycle. The application entry point uses `@SpringBootApplication`.

For existing code, a Spring singleton carrying a Core registration annotation works as well. Use concrete handlers, and put transactional or asynchronous Spring advice on their injected services. TenIO XML profiles control TenIO registration. Add Spring's `@Profile` when bean construction itself should depend on a Spring profile. See [TenIO profiles and host-managed beans](../../README.md#tenio-profiles-and-host-managed-beans).


### Startup validation

Before opening TenIO listeners, the starter looks for concrete classes in Spring Boot's auto-configuration packages that directly declare one of the Core annotations above. A class without a matching Spring bean fails startup. The message names the class, the Core annotation, and the Spring wrapper to import. A class explicitly registered as a Spring singleton, for example through a Spring `@Bean` method, can use the Core annotation.

Validation uses the active Spring profiles. It runs before TenIO applies its XML profiles. If you scan application packages outside the defaults, add them to the validation scope:

```properties
tenio.validation-packages=com.example.game,com.example.matchmaking
```

## Run the leaderboard example

[Published 1.x Example 15](https://github.com/congcoi123/tenio-examples/blob/master/docs/example15.md) includes the XML configuration, an IntelliJ walkthrough, a Spring MVC API, a TenIO TCP client, and a shared transactional service backed by H2. Start `LeaderboardApplication`, run `ScoreClient` with arguments `Bob 42`, and open `http://127.0.0.1:8080/api/leaderboard` to read the score submitted over TCP.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Maven or IntelliJ cannot resolve the starter artifact | If you are building from source, install Core and the matching starter version, then reload Maven in IntelliJ using that same isolated repository. |
| Spring starts, and the TenIO listener is missing | Check `tenio.enabled=true` and confirm the starter is on the application's runtime classpath. |
| TenIO reports a missing configuration file | Check the run configuration's working directory and confirm the XML exists at the path in `tenio.config`. |
| TenIO reports missing Spring bean registration | Use the Spring wrapper named in the error or register the class as a Spring singleton. |
| TenIO starts but a handler is missing | Check Spring's component scan path, the wrapper import, and the active TenIO XML profile. For a client command, check its registration in `[CLIENT COMMANDS]` and its routing policy. |
| A port is already in use | Check the exact listener in the startup log. Set Spring HTTP's port in Spring properties and TenIO's listener ports in the XML. |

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

<p align="center">
  <a href="https://github.com/congcoi123/tenio">
    <img src="https://raw.githubusercontent.com/congcoi123/tenio/master/assets/tenio-github-logo.png" alt="TenIO — multiplayer game server framework">
  </a>
</p>

<h1 align="center">TenIO Foundation</h1>

<p align="center">
  Shared Java data, logging, scheduling and utility classes.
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

## Foundation

Shared Java 21 primitives used by TenIO Core and applications that need its utility types.
Foundation does not depend on server APIs, lifecycle, networking or transport providers.

| Area | Responsibility |
| --- | --- |
| Data | DataCollection, Zero and MessagePack binary formats, immutable snapshots, bounded codecs |
| Configuration | General XML configuration and secure XML parsing |
| Logging | AbstractLogger, SystemLogger, bootstrapping and pooled builders |
| Pooling | Bounded, reusable object pool contracts and defaults |
| Scheduling | Generic tasks, cancellation and ownership-safe registration |
| Workers | Bounded WorkerPool and worker lifecycle |
| Utilities | Byte, class loading, math, OS, string, time and XML helpers |

Use the same Foundation version as the Core reactor. The public Java package is
com.tenio.common.*. Foundation can be used independently of runtime and transport libraries; Engine does not depend on it.

~~~xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-foundation</artifactId>
    <version>2.0.0</version>
</dependency>
~~~

When a project uses tenio-runtime it already resolves Foundation transitively; declare an
explicit matching Foundation dependency if application code directly uses its types.
Do not include the separate legacy tenio-common JAR alongside Foundation.

From the reactor root, run mvn -pl tenio-foundation -am clean verify.
Tests verify codec bounds and protocol compatibility, logging, pool ownership, scheduler and
worker lifecycle, utilities, code conventions and 80% minimum line coverage.
Use the Core benchmark runner for serialization, snapshots, concurrency, scheduler and
startup discovery measurements. See [benchmarks](../benchmarks/README.md).
The SDK maintains a Java 7-compatible source port of the wire types rather than depending
on this Java 21 artifact.

## License

[MIT License](../LICENSE). See [Contributing](../CONTRIBUTING.md).

> Happy coding !

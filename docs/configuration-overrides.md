# Configuration overrides

TenIO 1.3.0 accepts settings as program arguments. Keep your XML as a baseline for local or deployed environments, then supply only the values that differ for a particular run.

```java
public static void main(String[] args) {
    ApplicationLauncher.run(MyServer.class, args);
}
```

Pass options after the main class or JAR. Quote an argument containing spaces. In IntelliJ, use **Run → Edit Configurations → Program arguments**.

```sh
java -jar my-server.jar --config=configuration.xml "--server-name=Local Test" --socket.tcp.port=8039
```

The leading positional path is also supported, for example `configuration.xml --socket.tcp.port=8039`. With no path, the base is the bundled `configuration.tenio.xml`. A missing `--config` path fails startup. A missing positional file retains the legacy fallback to the bundled file.

Arguments override the base in memory. The XML file stays intact. If a key appears twice on the command line, its last value wins. Use the first `=` to separate the key from the value. Known keys can be supplied even if their element or section is missing. When using a custom XML file, supply any other settings the server requires in that file or through arguments.

The startup configuration log marks supplied values with `[overridden]`, including values that match the XML. For sockets, the label appears beside the exact field. Options without a matching field in the log, such as a disabled socket or an application-only extension, appear below the configuration by option name.

## Properties and workers

Use the XML `name` value as the argument key, for example `--processor=2` or `--max-number-rooms=100`.

| XML location | Keys |
| --- | --- |
| `Server/Properties` | `profile`, `server-name`, `server-id`, `server-address`, `version-code`, `version-name` |
| `Server/Network/Properties` | `websocket-using-ssl`, `websocket-sender-buffer-size`, `websocket-receiver-buffer-size`, `socket-acceptor-buffer-size`, `socket-reader-buffer-size`, `socket-writer-buffer-size`, `packet-compression-threshold-bytes`, `max-connections-per-ip`, `tcp-transport-selection` |
| `Server/Configuration/Workers` | `processor`, `socket-reader`, `socket-writer`, `websocket-producer`, `websocket-consumer` |
| `Server/Configuration/Properties` | `max-session-request-queue-size`, `max-session-response-queue-size`, `slow-consuming-warning-session-request-threshold`, `slow-consuming-warning-session-response-threshold`, `keep-player-on-disconnection`, `max-number-players`, `max-number-rooms`, `main-connection-keepalive-scan-interval`, `main-connection-keepalive-timeout-seconds`, `max-player-idle-time` |
| `Server/Extension/Properties` | Any application key via `--extension.<name>=value` |

`--profile=default,metrics` selects profiles before TenIO discovers components. Supply `--profile=` to select unrestricted components. The option can supply a missing `profile` element in a custom file.

Worker and property values use their usual XML types and units. Legacy names that TenIO already ignores in XML have no runtime effect. Extension options are passed to `CoreConfiguration.extend(Map<String, String>)`, including new keys, empty strings, and values containing additional `=` characters. An application must read an extension key to give it meaning.

## Sockets

Use `--socket.<transport>.<field>=value`. Select the existing listener by its XML `type`, which is one of `tcp`, `udp`, `websocket`, or `http`.

| Field | XML equivalent or effect |
| --- | --- |
| `port` | The text inside `<Port>`. Providing this field can also add a listener. |
| `name` | The `name` attribute. New listeners default to the selected transport's name. |
| `type` | The `type` attribute. This can change the transport if the target type is available. |
| `cache-size` | The `cacheSize` attribute. Defaults to `1` for newly added listeners. |
| `enabled` | Setting `false` removes the listener for this run. A new enabled listener requires a port. |

For example, the bundled XML declares TCP but omits WebSocket. The following options add a WebSocket listener and provision its workers:

```text
--socket.websocket.port=8033 --websocket-producer=1 --websocket-consumer=2
```

If adding a transport, provide its required worker and network settings for the application. Unknown argument keys, invalid socket option values, and conflicting transport types fail startup.

## TCP transport selection (local staging only)

When omitted, or set to `legacy`, startup keeps the existing configured
TCP, UDP, WebSocket and HTTP services. To additionally start the bounded
local staged TCP route:

```xml
<Property name="tcp-transport-selection">legacy-with-local-staged:19005:32</Property>
```

Place the property once inside `Server/Network/Properties`. Alternatively,
pass the following single program argument:

```text
--tcp-transport-selection=legacy-with-local-staged:19005:32
```

The two required numeric fields select the fixed port (1–65535) and
simultaneous staged connection limit (1–64). The listener is always bound
to loopback, independently of `server-address`. The normal TCP endpoint
must remain configured; no existing listener changes transport, port or
protocol. The staged port must differ from all configured listener ports.
An invalid selection, missing required Core login/close handlers, or
failed bind aborts startup; there is no automatic fallback or alternate
port. Existing connection filtering and session/queue limits still apply.

For a later JVM launch, restore `--tcp-transport-selection=legacy` or
remove the property. If a custom configuration object is reused after
changing selection, clear it before loading. The existing programmatic
`openLocalStagedTcp` API remains an explicit separate option. Do not use
both launch paths for the same pilot. The companion is not a production TCP replacement or remote-access option.

### Isolated startup replacement (local test only)

A dedicated local test can select the staged TCP implementation **at
the existing configured TCP port**, instead of starting the legacy TCP
acceptor at that port:

```text
--server-address=127.0.0.1 --socket.tcp.port=19005 --socket.udp.enabled=false --socket.http.enabled=false --tcp-transport-selection=local-staged-replacement:19005:32
```

The replacement mode requires all of the following:

- The configured TCP port exists, is fixed, and matches the selected port.
- The configured address is exactly `127.0.0.1`; HTTP is disabled.
- UDP is optional. If enabled, use a distinct fixed port, one UDP channel
  (`socket.udp.cache-size=1`), one reader (`socket-reader=1`), and a
  `socket-reader-buffer-size` in 1–65507 bytes.
- A configured WebSocket listener has a different fixed port, and still
  uses the normal WebSocket implementation.
- The staged connection limit is 1–64; prior application-level limits
  remain independent.

To include authenticated local UDP, use e.g.:

```text
--server-address=127.0.0.1 --socket.tcp.port=19005 --socket.udp.port=19006 --socket.udp.cache-size=1 --socket-reader=1 --socket.http.enabled=false --tcp-transport-selection=local-staged-replacement:19005:32
```

This starts a private, exclusive UDP reader and the staged TCP adapter;
neither the old TCP acceptor nor its socket writer is started. Incoming
UDP is bounded and attached to the authenticated staged session. The
existing configured WebSocket listener remains independent. This mode
does not start a second TCP listener or support a public bind, live
migration, or automatic fallback. It also
fences manual pilot opening for the lifetime of that server. Close
clients, shut down the JVM cleanly, and launch a fresh JVM with
`--tcp-transport-selection=legacy` to restore the normal provider on
the configured port. There is no same-JVM production cutover.

## Embedded integrations

| Host | How to supply overrides |
| --- | --- |
| Spring Boot | Use its program arguments with a `tenio.overrides.` prefix, such as `--tenio.overrides.socket.tcp.port=8039`, or set matching Spring properties. |
| Micronaut | Set `tenio.overrides.<key>` in the application configuration or as a JVM property such as `-Dtenio.overrides.socket.tcp.port=8039`. |
| Quarkus | Set `tenio.overrides.<key>` in the application configuration or as a JVM property such as `-Dtenio.overrides.socket.tcp.port=8039`. |
| Vert.x | Pass a `Map<String, String>` of overrides to the `TenioVerticle` constructor, for example `Map.of("socket.tcp.port", "8039")`. |

For Spring Boot, Micronaut, and Quarkus, `tenio.config` still selects the base XML path. The path resolves from the application's working directory. A custom embedded launcher can pass its argument array to `ApplicationLauncher.startEmbedded(Class, String[], Bootstrapper)`.

[Back to TenIO Core](../README.md#configuration-overrides)

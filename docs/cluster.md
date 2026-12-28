# Optional TenIO Cluster

Add the `tenio-cluster` artifact alongside the matching version of `tenio-runtime` in a peer application. Build and verify both artifacts in an isolated Maven repository. Each JVM hosts one Cluster listener. An absent `Cluster` element or `enabled="false"` leaves Cluster inactive. Enabled startup requires exactly one registered `EventClusterRequest` after profile selection and one matching ServiceLoader provider.

## Configuration

Place the following element directly under `Server` in schema version 2. Configure the opposite peer on the other JVM, with its own local ID, store, and port.

```xml
<Cluster enabled="true" provider="jdk-tls" id="alpha"
         address="127.0.0.1" port="19061" store="alpha.p12"
         password-env="TENIO_CLUSTER_STORE_PASSWORD"
         capacity="32" max-bytes="65536" timeout-ms="3000">
    <Peer id="beta" address="127.0.0.1" port="19062" routes="visibility/view"/>
</Cluster>
```

| Field | Validation and effect |
| --- | --- |
| `enabled` | Explicit lowercase `true` or `false`. Disabled startup ignores the remaining Cluster options. |
| `provider` | Exact SPI provider identifier. This implementation registers `jdk-tls`. |
| `id` | Lowercase identifier starting with a letter, followed by up to 62 letters, digits or hyphens. IDs, local and peer endpoints, and certificates are distinct. |
| `address`, `port` | Canonical loopback or RFC 1918 IPv4 literal and TCP port 1–65535. Use a reserved private address on each host. |
| `store`, `password-env` | PKCS12 path relative to the process working directory or absolute path, and name of an environment variable that contains its password. |
| `capacity` | 1–1024. Independent caps apply to inbound exchanges, outbound requests, and subscriptions. |
| `max-bytes` | 1–1048576 encoded bytes per request or response. The product of capacity and this value is at most 64 MiB. |
| `timeout-ms` | 1–60000 ms. Limits inbound exchange time and caps the caller's outbound deadline. |
| `Peer` | 1–256 explicitly named peers, each with a private endpoint and comma-separated inbound route names. Each route is 1–128 ASCII letters, digits, underscores, dots, slashes or hyphens. |

All fields in the enabled example are required. The PKCS12 store contains the local private key and certificate under the local ID, plus each remote certificate as a certificate-only entry under its peer ID. Inbound capacity is reserved before accepting a socket and released after its TLS exchange retires. When all inbound slots are occupied, further connections can wait only in the bounded OS listen backlog; there is no application request queue. The caller's deadline still includes connection establishment and handshake. Outbound and subscription capacity remain independent. Each TLS 1.3 connection verifies both peer certificates. The provider pins the certificate to the configured identity and checks the incoming route before dispatch. Rotate certificates and peer pins together during a coordinated restart. Protect the stores and their passwords with the host's secret management. Use a separate Cluster port from game listeners.

## Application lifecycle

Register one profile-selected event handler that implements `EventClusterRequest`. Receive the `ClusterClient` through an active `EventClusterLifecycle` observer's `onClusterReady` callback. Startup validates the provider settings before starting listener services and rolls back Cluster if later Core startup fails. Ready indicates local startup. A remote peer can be unavailable independently. Shutdown fences new work and closes the listener and current exchanges.

A request opens one TLS connection, negotiates protocol version 1 and sends the route and payload. The reply acknowledges application processing. Timeouts can occur after processing, so use application-level idempotency before retry. Use `snapshots` with an idempotent read route that returns a complete current view. Each demand credit issues one request with at most one outstanding per subscription. The publisher terminates on failure and the caller can resubscribe to fetch a fresh view. Control request cadence through demand. Peer stats expose successful and failed outbound requests, rejections, pending count, byte counts and elapsed time.

## Verification

Run the reactor tests and package first. Then run `python benchmarks/run-cluster.py --java PATH_TO_JAVA`. It launches fresh JVMs against the packaged optional JAR, provisions disposable loopback credentials, exercises preflight and the peer exchange, and retains per-process logs. The default gate checks 24 sequential capacity-one requests after restart; use `--exchanges 128` for a longer stress check without changing the release gate. See the [benchmark catalog](../benchmarks/README.md).

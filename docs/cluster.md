# Optional TenIO Cluster

Add the `tenio-cluster` artifact alongside the matching version of `tenio-runtime` in a peer application. Build and verify both artifacts in an isolated Maven repository. Each JVM hosts one Cluster listener. An absent `Cluster` element or `enabled="false"` leaves Cluster inactive. Enabled startup requires exactly one registered `EventClusterRequest` after profile selection and one matching ServiceLoader provider.

Cluster is an application-facing request/response service between trusted server processes. It is not a shared player registry, distributed room manager, database, or automatic world replication service. Game clients continue using the normal game listeners; Cluster uses a separate private endpoint.

```text
 Game client A             Game client B
       |                         |
       v                         v
   Server alpha              Server beta
   game listener             game listener
   Cluster :19061 <--------> Cluster :19062
          mutual TLS, named peers,
         authorized application routes
```

A peer can send different kinds of application messages through the same Cluster listener. For example, two chat servers can forward a chat line or request a snapshot of remote presence. A world service can request a border view from a neighboring authority. A lobby can ask another server whether a room has capacity. The application owns the meaning, validation, authorization beyond the configured route, and durability of each operation.

## Dependencies and setup

An application using Cluster adds the provider in addition to the ordinary runtime. Both artifacts must have matching versions.

```xml
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-runtime</artifactId>
    <version>2.0.0</version>
</dependency>
<dependency>
    <groupId>io.github.congcoi123</groupId>
    <artifactId>tenio-cluster</artifactId>
    <version>2.0.0</version>
</dependency>
```

The public contracts are in `tenio-api` (transitively available from the runtime), the optional provider implements the transport and security, and `tenio-runtime` owns activation. Register the application handler using the event discovery conventions of the selected host integration; standalone uses `com.tenio.core.bootstrap.annotation.EventHandler`. No provider-specific class is needed in the application.

## Configuration

Place the following element directly under `Server` in schema version 2. Configure the opposite peer on the other JVM, with its own local ID, store, and port.

```xml
<Cluster enabled="true" provider="jdk-tls" id="alpha"
         address="127.0.0.1" port="19061" store="alpha.p12"
         password-env="TENIO_CLUSTER_STORE_PASSWORD"
         capacity="32" max-bytes="65536" timeout-ms="3000">
    <Peer id="beta" address="127.0.0.1" port="19062" routes="chat/announce,presence/view"/>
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

## Two-node example

Use the following reciprocal configuration on beta. Both examples are fragments to place directly under the respective `Server` roots. Set the same route allowlist on each peer if both servers may initiate the same operations.

```xml
<Cluster enabled="true" provider="jdk-tls" id="beta"
         address="127.0.0.1" port="19062" store="beta.p12"
         password-env="TENIO_CLUSTER_STORE_PASSWORD"
         capacity="32" max-bytes="65536" timeout-ms="3000">
    <Peer id="alpha" address="127.0.0.1" port="19061"
          routes="chat/announce,presence/view"/>
</Cluster>
```

Alpha's configuration above gives beta the same two routes. A peer entry authorizes **inbound** operations by that peer; it is not an outbound route whitelist. To send from alpha to beta, beta must authorize alpha for the requested route.

### Local TLS credentials

The dedicated **Example 19 — Cluster Messaging** in the companion `tenio-examples` repository (`docs/example19.md`) provides complete reciprocal XML configurations, a runnable two-JVM demo, credential setup and explicit failure demonstrations. The condensed snippets here explain the API independently of that repository.

For a disposable loopback example, use a fresh working directory, Java 21's `keytool` and an environment variable containing a local demo password (at least six characters). Do not use production credentials or checked-in private keys. Both JVMs need the variable in their environment. The following commands assume the current directory is the dedicated demo directory and the password variable is already set.

```text
keytool -genkeypair -alias alpha -keyalg EC -groupname secp256r1 -dname CN=alpha -validity 2 -storetype PKCS12 -keystore alpha.p12 -storepass:env TENIO_CLUSTER_STORE_PASSWORD
keytool -genkeypair -alias beta -keyalg EC -groupname secp256r1 -dname CN=beta -validity 2 -storetype PKCS12 -keystore beta.p12 -storepass:env TENIO_CLUSTER_STORE_PASSWORD
keytool -exportcert -alias alpha -keystore alpha.p12 -storepass:env TENIO_CLUSTER_STORE_PASSWORD -file alpha.cer
keytool -exportcert -alias beta -keystore beta.p12 -storepass:env TENIO_CLUSTER_STORE_PASSWORD -file beta.cer
keytool -importcert -noprompt -alias beta -file beta.cer -keystore alpha.p12 -storepass:env TENIO_CLUSTER_STORE_PASSWORD
keytool -importcert -noprompt -alias alpha -file alpha.cer -keystore beta.p12 -storepass:env TENIO_CLUSTER_STORE_PASSWORD
```

Each store contains only its local private key and the pinned remote public certificate for this example. The certificates above are created locally and expire after two days. Run the respective JVMs with their own configuration and store paths. In a real deployment, keep secrets out of the repository, verify remote certificates through a trusted channel before importing them, use private network/firewall restrictions, and coordinate rotations. Do not copy one node's private key to another node. Local loopback tests establish functionality, not public internet deployment readiness.

## API usage

| Contract | Responsibility |
| --- | --- |
| `ClusterRequest` | Immutable route and encoded application payload. |
| `ClusterPayload` | Immutable defensive copy of remaining input bytes; `bytes()` returns an independent read-only buffer. |
| `ClusterMessaging.request` | Submit a non-blocking request to a configured peer, returning `CompletionStage<ClusterPayload>`. |
| `ClusterClient.snapshots` | Cold, demand-driven publisher of complete application snapshots. |
| `ClusterClient.statistics` | Cumulative local outbound observations for a known peer. |
| `EventClusterRequest` | Single active handler for admitted and authenticated requests. |
| `EventClusterLifecycle` | Local service readiness, failure and shutdown callbacks. |
| `ClusterProvider`, `ClusterService` | Provider extension and service lifecycle; application code normally uses the client and events instead. |

### Receive a message and return an acknowledgment

This standalone event component illustrates routing and a local readiness reference. In this small example a chat action prints the incoming line; the presence route returns two sample users. Real applications should read their own immutable presence snapshot, validate message schema and size, check application permissions, and deliver messages through their own local chat service. A real handler can return an asynchronously completed stage. Do not wait synchronously for another peer from within a request handler.

```java
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.cluster.ClusterClient;
import com.tenio.core.cluster.ClusterPayload;
import com.tenio.core.cluster.ClusterRequest;
import com.tenio.core.handler.event.EventClusterLifecycle;
import com.tenio.core.handler.event.EventClusterRequest;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Handles the demonstration routes on a local peer. */
@EventHandler
public final class PeerChat implements EventClusterRequest, EventClusterLifecycle {
    /** Inbound route for delivering a chat line. */
    private static final String CHAT = "chat/announce";
    /** Inbound route for reading the current presence view. */
    private static final String PRESENCE = "presence/view";
    /** Maximum time for one demonstration request. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(2);

    private volatile ClusterClient client;

    @Override
    public void onClusterReady(ClusterClient messaging) {
        client = messaging;
    }

    @Override
    public void onClusterFailure() {
        client = null;
    }

    @Override
    public void onClusterShutdown() {
        client = null;
    }

    @Override
    public CompletionStage<ClusterPayload> onClusterRequest(
            String peerId, ClusterRequest request) {
        if (CHAT.equals(request.route())) {
            String line = StandardCharsets.UTF_8.decode(request.payload().bytes()).toString();
            System.out.println(peerId + ": " + line);
            return CompletableFuture.completedFuture(encode("accepted"));
        }
        if (PRESENCE.equals(request.route())) {
            return CompletableFuture.completedFuture(encode("Alice,Bob"));
        }
        return CompletableFuture.failedFuture(
                new IllegalArgumentException("Unknown route"));
    }

    /**
     * Sends a chat line to the named peer.
     *
     * @param peerId configured peer identifier
     * @param line chat message
     * @return the remote acknowledgment or an exceptional completion
     */
    public CompletionStage<ClusterPayload> send(String peerId, String line) {
        ClusterClient active = client;
        if (active == null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Cluster is not ready"));
        }
        return active.request(peerId, new ClusterRequest(CHAT, encode(line)), REQUEST_TIMEOUT);
    }

    private static ClusterPayload encode(String value) {
        return new ClusterPayload(ByteBuffer.wrap(value.getBytes(StandardCharsets.UTF_8)));
    }
}
```

From alpha, call `send("beta", "Hello from alpha")` on its registered component. Beta prints `alpha: Hello from alpha`, then alpha receives the payload `accepted`. The reverse direction works with reciprocal authorization. A received acknowledgment means the remote application completed the handler successfully, not that every recipient displayed the message or that it was written to durable storage.

For example, attach a completion callback instead of blocking the caller's command or simulation lane:

```java
peerChat.send("beta", "Hello from alpha").whenComplete((reply, failure) -> {
    if (failure != null) {
        System.err.println("Peer request failed: " + failure.getMessage());
    } else {
        System.out.println(StandardCharsets.UTF_8.decode(reply.bytes()));
    }
});
```

### Demand-driven remote presence

Import `java.util.concurrent.Flow`. Given the `ClusterClient` received in `onClusterReady`, create a publisher for an idempotent read route. Creating the publisher does not open a connection. With the JDK Flow API, each `request(1)` on its subscription permits one full remote view. The consumer controls when to ask for the next view; there is no automatic broadcast or periodic refresh.

```java
var query = new ClusterRequest("presence/view", new ClusterPayload(ByteBuffer.allocate(0)));
var publisher = client.snapshots("beta", query, Duration.ofSeconds(2));

publisher.subscribe(new Flow.Subscriber<ClusterPayload>() {
    private Flow.Subscription subscription;

    @Override
    public void onSubscribe(Flow.Subscription value) {
        subscription = value;
        subscription.request(1);
    }

    @Override
    public void onNext(ClusterPayload view) {
        System.out.println(StandardCharsets.UTF_8.decode(view.bytes()));
        subscription.cancel(); // One snapshot for this example.
    }

    @Override
    public void onError(Throwable failure) {
        System.err.println("Presence unavailable: " + failure.getMessage());
    }

    @Override
    public void onComplete() {
        // No further snapshots.
    }
});
```

For continuous presence, keep a subscription while interested, and request the next item at an application-defined cadence (for example after processing the current immutable view or on a scheduled refresh). Cancel on lifecycle shutdown. On failure mark the view stale/unavailable, use bounded backoff, and subscribe afresh. Do not treat a stale snapshot as authoritative current state. Keep application-specific scene or room mutations on their designated execution lane.

## Request lifecycle and failure handling

```text
  Application A                         Application B
   request(peer, route, payload)
        |  validate + outbound admission
        |-- connect + mutual TLS -->    inbound admission
        |-- protocol version/route -->  authenticate + authorize
        |-- encoded payload ----------> EventClusterRequest
        |                               complete response stage
        |<--------- response ---------- send bounded payload
  complete caller's stage               retire exchange
  release admission
```

The `jdk-tls` provider opens one TLS connection per request; it is not a persistent multiplexed stream. Handshake cost is therefore relevant when choosing a snapshot cadence. Do not use it as an unrestricted per-entity packet relay. Batch coherent bounded views and use local simulation for local entities.

| Condition | Application behavior |
| --- | --- |
| Cluster disabled or absent | No listener or ready client; application may operate independently. |
| Enabled configuration invalid, handler missing/duplicated, or provider unavailable | Fail startup, report configuration issue, and do not leave a partially started Cluster. |
| Peer offline, wrong certificate, or unauthorized route | Request completes exceptionally; remote business handler must not run for unauthenticated/unauthorized input. |
| Capacity exhausted or encoded payload exceeds cap | Reject rather than queuing unlimited work. Report busy/unavailable, never spin-retry. |
| Deadline expires | Outcome can be unknown. Retry safe reads with bounded backoff; use a stable application message ID and deduplication for repeatable writes. |
| Handler rejects or fails | Forward failure to the caller; do not assume the response is valid. |
| Subscription fails | It terminates; resubscribe explicitly to obtain a fresh complete view. |
| Local shutdown | No new admitted work; cancel subscriptions and treat outstanding operations as potentially failed. |

Use `client.statistics("beta")` to inspect `completed()`, `failed()`, `rejected()`, `pending()`, `sentBytes()`, `receivedBytes()` and `elapsedNanos()`. They are local cumulative observations, not remote health guarantees. Peer readiness and application freshness are separate from local lifecycle readiness. Use application-level metrics and operation-specific deadlines for operational monitoring.

## Typical application patterns

- **Cross-server chat:** forward a bounded encoded message to authorized peers; acknowledge application acceptance, deduplicate on stable message IDs before retries.
- **Presence/discovery:** request complete views or use the demand-driven publisher; replace cached views and expire stale ones.
- **Matchmaking:** query room availability, then reserve a place on the room's authoritative server. A query result alone is not a reservation.
- **World partitioning:** exchange read-only neighbor views and coordinate handoff decisions. Player ownership, fencing, durable persistence and handoff transactions remain the responsibility of the application.

## Verification

Run the reactor tests and package first. Then run `python benchmarks/run-cluster.py --java PATH_TO_JAVA`. It launches fresh JVMs against the packaged optional JAR, provisions disposable loopback credentials, exercises preflight and the peer exchange, and retains per-process logs. The default gate checks 24 sequential capacity-one requests after restart; use `--exchanges 128` for a longer stress check without changing the release gate. See the [benchmark catalog](../benchmarks/README.md).

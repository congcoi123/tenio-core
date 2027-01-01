# Player reconnection and authenticated recovery

TenIO separates authenticated **Player** lifetime from physical **Connection**
lifetime. A retained Player may temporarily have no connection. On successful
recovery, the exact Player instance, its application properties, room membership,
channel subscriptions and execution lane can survive while the reliable Connection
changes. A fresh login after removal creates a different Player incarnation,
even when the account identity is identical.

This guide covers both application-managed reconnection and token-based
authenticated recovery, including configuration, event contracts, client behavior,
failure handling and a runnable local example.

## Choose a mechanism

| Responsibility | Application-managed reconnection | Token-based authenticated recovery |
| --- | --- | --- |
| Enable | `keep-player-on-disconnection=true` and active retry/resumed event handlers | Active `RecoveryPolicy` bean; enroll each authenticated Player via `RecoveryManager.issue(player)` |
| Identity proof | Existing application's authentication service validates a reconnect request | TenIO verifies a previously issued opaque secret bound to the Player |
| Detached lifetime | `max-player-idle-time` (180 seconds by default); application may set the Player's grace period | `RecoveryPolicy.grace()` (30 seconds by default); detached-player cleanup also applies |
| State restoration | Application constructs and sends its own response | Policy chooses snapshot, replay, or snapshot plus replay |
| Credentials | Application owns credential issuance, expiry, revocation and concurrent authorization | TenIO owns token validity, exclusive claims and token rotation |
| Successful rebind | Runtime owns exact association and stale route fencing | Same runtime ownership and additional recovery-delivery barrier |
| Process restart | Fresh authenticated login and application persistence | Fresh authenticated login and application persistence |

Both mechanisms support reliable Stream and Message connections. Datagram access
is an optional typed DatagramConnection of the current ReliableConnection, not an independent
recovery path. Recovery is local to the current server process; neither mechanism
replicates Player state to another JVM or persists unsent commands.

An application can use both: a registered policy alone does not enroll anyone.
Unenrolled Players still follow the application-managed configuration and handlers.
A request that explicitly presents token-recovery credentials must not be treated
as ordinary login when token validation fails.

## Shared ownership and handshake flow

```mermaid
flowchart TD
    A["Authenticated Player + Connection A"] --> B{"Connection lost?"}
    B -->|"Eligible + retention"| C["Same Player: no physical connection"]
    B -->|"Permanent removal"| X["Revoke credentials; leave rooms/channels; remove Player"]
    B -->|"Active replacement requested"| D["Fresh reliable Connection B"]
    C --> D
    C -->|"Grace expires"| X
    D --> E{"Address and shared admission limits permit?"}
    E -->|"No"| F["Refuse B; existing Player unaffected"]
    E -->|"Yes"| G{"Policy recognizes token intent?"}
    G -->|"Yes"| H{"Exclusive valid token claim?"}
    G -->|"No"| I{"Retry event returns authorized Player?"}
    H -->|"No"| F
    I -->|"No"| J["New Player admission result; application authenticates login or rejects failed retry"]
    H -->|"Yes"| K["Fence old owner; attach B to same Player"]
    I -->|"Yes"| K
    K --> L{"Association succeeded?"}
    L -->|"No"| R["Close B; token claim revoked if used; old route may already be retired"]
    L -->|"Yes"| M["Restore state; rotate token if enrolled"]
    M --> N["Connection resumed; client resumes gameplay"]
    M -->|"Token capture or delivery fails"| X
    X -->|"Fresh authenticated login"| Y["New Player incarnation"]
```

Connection admission and Player authentication are distinct. A recovery claim or
retry callback executes only after the new reliable endpoint is admitted; the
shared `max-concurrent-admissions` limit bounds that work. A recovered Player
does not consume another registered Player slot. A refused endpoint may have no
reply route; see [configuration admission limits](configuration-overrides.md#which-resources-count-toward-each-limit).

The old Connection can still appear active when a client reconnects after a
network partition. Once an authenticated replacement is accepted for processing,
the runtime fences the old route before `EventPlayerConnectionReplacing`.
The event is only a pre-replacement notification; final attachment can still fail.
Use an explicitly addressed `connectionResponse()` and `writeThenClose()` for an
optional final duplicate-login notice. Normal Player-addressed traffic must not
be redirected to the old Connection. Only the exact current binding can affect
the Player; late old-route close callbacks and stale queued commands cannot
remove or mutate the new owner.

## Application-managed reconnection

### 1. Configure Player retention

In the existing server XML, under `Server/Configuration/Properties`:

```xml
<Property name="keep-player-on-disconnection">true</Property>
<Property name="max-player-idle-time">180</Property>
```

The embedded defaults are `false` and 180 seconds respectively. The second
setting is a detached-Player grace period, not the reliable receive timeout.
It starts when an existing Connection is detached, not whenever the Player
last sent gameplay input. A connectionless server-created bot does not start
a grace timer merely because it has no connection. Zero disables detached
Player expiry; use a positive interval for bounded retention. The application
can specialize the grace period using `player.configureMaxIdleTimeInSeconds(n)`.
Periodic cleanup can happen after the deadline, so an application-managed
retry should also check `!player.isReconnectGracePeriodExpired()` explicitly.

With retention enabled, startup requires active subscribers for both
`EventPlayerConnectionRetry` and `EventPlayerConnectionResumed`; missing
subscribers fail configuration assessment. Select their startup profiles.
The initial login handler remains responsible for creating Players only after
authentication.

### 2. Authenticate and identify the original Player

```mermaid
sequenceDiagram
    participant C as Client
    participant F as TenIO runtime
    participant Auth as Application authentication
    participant P as Registered Player
    C->>F: Open reliable Connection A; login request
    F->>Auth: Connection establishment result
    Auth->>Auth: Verify account credentials
    Auth->>F: api.login(canonical identity, A)
    F->>P: Publish Player and attach A
    F-->>C: EventPlayerLogin handler sends welcome
    Note over C,F: Unexpected network loss
    F->>P: Detach A; retain Player and membership
    C->>F: Open Connection B; explicit resume request
    F->>Auth: EventPlayerConnectionRetry(B, request)
    Auth->>Auth: Reauthenticate; verify retained instance and grace
    alt Approved recovery
        Auth-->>F: Optional.of(existing Player)
        F->>P: Atomically attach B; fence stale ownership
        F->>Auth: EventPlayerConnectionResumed(Player, B)
        Auth-->>C: Current application snapshot on B
    else Failed resume
        Auth-->>F: Optional.empty()
        F->>Auth: New-connection admission result if applicable
        Auth-->>C: Reject resume; no new Player
    end
```

The retry callback runs for a fresh reliable handshake before the ordinary
new-Player admission decision. `Optional.empty()` is **not** a refusal by
itself. It allows the normal admission flow. The login handler must distinguish
explicit failed resumes from fresh login requests and must never accidentally
register a new Player for the former. Likewise, a name or an existing Player
lookup is not proof of identity. Verify an authenticated account credential,
its scope, and application policy before returning a Player. Do not rely on
throwing from a retry handler as an authentication rejection mechanism.

The application decides whether authenticated active replacement is allowed.
If denied, refuse the proposed new connection without retiring the current one.
Without retention, an application-authorized active replacement can still
occur, but the normal retry path leaves the current room when
`keep-player-on-disconnection=false`; do not use that mode if room persistence
is required. Permanent removal requires a new authenticated login.

### 3. Implement the two event interfaces

The following illustrates the integration points. Replace the authentication
and application snapshot operations with the actual game service. The complete,
compilable version, including the initial login handler that rejects failed
resume requests, is in [ReconnectionDemo.java](examples/reconnection/ReconnectionDemo.java)
(`ApplicationRecovery` and `Login`).

```java
@Override
public Optional<Player> onPlayerConnectionRetry(ReliableConnection connection, DataCollection message) {
    // The local example verifies the request's disposable credential here.
    if (!(message instanceof ZeroMap request) || !"resume".equals(text(request, "kind"))
            || !verified(request, secret)) {
        return Optional.empty();
    }
    return api().getPlayerByIdentity(IDENTITY)
            .filter(player -> !player.isReconnectGracePeriodExpired());
}

private static final Object DEMO_STATE_LOCK = new Object();

@Override
public void onPlayerConnectionResumed(Player player, ReliableConnection connection) {
    synchronized (DEMO_STATE_LOCK) {
        connectionResponse().setContent(map().putString("kind", "resumed")
                        .putZeroMap("snapshot", snapshotOf(player)))
                .setRecipientConnection(connection).write();
    }
}
```

The example uses a dedicated application-owned snapshot lock. In a game, use the same lock or ordered mutation context
as the relevant simulation, room updates and broadcasts. Include only state
the client is authorized to see. Send the snapshot to the newly attached
physical Connection, not to an arbitrary or previously captured route.
The application owns its reconnection handshake, catch-up ordering and response
acknowledgment. Wait for the resume response before sending new gameplay.

Example application-defined ZeroMap messages (shown as readable JSON; not raw
JSON wire frames):

```json
{"kind":"login","identity":"demo-player","credential":"<account credential>"}
{"kind":"resume","identity":"demo-player","credential":"<account credential>"}
{"kind":"resumed","snapshot":{"identity":"demo-player","state-id":"<retained state>"}}
```

Use a real account service and encrypted reliable transport in production.
The example uses a generated, process-local fixture credential, not an account
password or a hard-coded production secret.

## Token-based authenticated recovery

### 1. Configure the policy and Player lifetime

In the server XML:

```xml
<Property name="keep-player-on-disconnection">false</Property>
<Property name="max-player-idle-time">180</Property>
```

Set `keep-player-on-disconnection=true` only if unenrolled Players should
also use application-managed retention. The token policy does not need it and
does not fall back to it after an ineligible enrolled disconnect. Register one
active `@Component` or `@Bean` implementing `RecoveryPolicy` in the
application's startup profile. Without a policy bean no recovery registry
or expiry job is created. Without enrollment no token-based recovery is available.
When enabled, the runtime schedules token expiry once per second.

These settings are methods on the policy, not additional XML property names:

| Policy method | Default | Scope |
| --- | --- | --- |
| `grace()` | 30 seconds | Recoverable absence after eligible disconnect |
| `maxPlayers()` | 4096 | Maximum enrolled Players |
| `maxReplayEvents()` | 256 | Per-Player retained replay events |
| `maxReplayBytes()` | 256 KiB | Per-Player encoded replay bytes |
| `maxReplayAge()` | 2 minutes | Maximum age of retained replay events |
| `strategy()` | `SNAPSHOT` | Snapshot/replay material to capture |

Override the methods for the application, for example
`return Duration.ofSeconds(60)` from `grace()`. The policy and resource
bounds are captured at startup. Choose `max-player-idle-time` at least
as long as the recovery window, with a margin for cleanup, or set a
deliberate per-Player lifetime. Detached Player cleanup can otherwise
end recovery before the token's own deadline.

### 2. Issue and privately deliver the initial credential

After the normal account authentication and successful Player publication,
for example in `EventPlayerLogin`:

```java
String token = api().getRecoveryManager().issue(player);
// Send token only to this authenticated client on its encrypted Connection.
```

Do not issue tokens to unauthenticated connections. Store them privately on
the client; do not log, broadcast, include them in analytics, or store them in
a public room property. Bind them to the authenticated canonical identity.
Calling `issue` again rotates/reset enrollment; do not call it on every request.
Recovery tokens and the replay archive are process-local.

### 3. Recognize recovery intent and choose state transfer

```mermaid
sequenceDiagram
    participant C as Client
    participant F as TenIO runtime
    participant P as RecoveryPolicy
    participant M as RecoveryManager
    participant G as Application state
    C->>F: Authenticated login on A
    F->>M: Application calls issue(Player)
    M-->>F: Initial token T1
    F-->>C: Application welcome with T1 and cursor
    Note over C,F: Unexpected eligible connection loss
    F->>M: Record disconnect; start grace
    C->>F: New reliable Connection B; identity + T1 + cursor
    F->>P: credentials(B, request)
    P-->>F: Credentials
    F->>M: claim(credentials)
    alt Valid exclusive claim
        M-->>F: Claim original Player
        F->>F: Fence old route if present; attach B
        F->>P: recover(Player, B, capture)
        P->>M: Call capture supplier: complete claim
        M->>P: snapshot(Player, cursor) when required
        P->>G: Capture consistent application state
        P-->>M: Snapshot and cursor
        M-->>P: Rotated T2 and recovery material
        P-->>C: Snapshot, ordered replay if chosen, T2 and cursor
        F->>M: Finish claim
        F->>F: Emit EventPlayerConnectionResumed; release ingress barrier
    else Invalid, expired, used token or invalid cursor
        M-->>F: No claim
        F--xC: Close B; no ordinary-login fallback
    end
```

The application's `credentials(connection, message)` returns
`RecoveryPolicy.Credentials(identity, token, lastSequence)` for a recovery
handshake, or `null` for normal login/application-managed retry.
Recognize an explicitly presented token even if malformed. Invalid credentials
must not return `null` and accidentally become ordinary login. The runtime
rejects invalid tokens, invalid cursors, duplicate claims and replay gaps.
One claim consumes the old token before attachment; successful recovery
rotates it. An explicit recovery delivery failure revokes the enrollment and
requires fresh authentication.

| Strategy | Example |
| --- | --- |
| `SNAPSHOT` | Restore the current authoritative lobby or world; no per-event archive is retained. |
| `REPLAY` | Replay retained ordered state updates after the client's acknowledged cursor; reject a cursor older than the archive coverage. |
| `SNAPSHOT_AND_REPLAY` | Capture state at a precise cursor, then deliver only the events after that cursor. |

For a replay strategy, the application calls
`api().getRecoveryManager().record(player, update)` in mutation order for
chosen replayable messages. Track the assigned sequence end to end; a client
reports its last fully applied sequence, applies a snapshot before its later
events, and suppresses duplicate application sequences. Ordinary responses
are not automatically copied into the archive. Replay is bounded, not durable,
and does not provide exactly-once gameplay transactions.

The supplied `capture` function completes the claim and generates the material
(including the rotated token). Implement `RecoveryPolicy.recover(...)` under
the same mutation context used for live state and broadcasts, holding it across
capture and response submission. The runtime's token-recovery ingress barrier
waits up to five seconds for completion; a failed or timed-out recovery closes the new connection.
This is not a guarantee of network delivery: the client must wait for the state
and successful recovery response before sending gameplay or replacing its stored
token. Neither callbacks nor account-service I/O should block indefinitely.

The complete [TokenRecovery component](examples/reconnection/ReconnectionDemo.java)
demonstrates `credentials`, `snapshot`, `recover` and `resumed`. The latter
decodes the snapshot bytes and sends a response addressed explicitly to the new
Connection:

```java
@Override
public void resumed(Player player, ReliableConnection connection, RecoveryManager.Result result) {
    ZeroMap snapshot = (ZeroMap) DataUtility.binariesToCollection(result.snapshot().type(),
            result.snapshot().bytes());
    connectionResponse().setContent(map().putString("kind", "resumed")
                    .putString("resume-token", result.token()).putLong("sequence", result.sequence())
                    .putZeroMap("snapshot", snapshot))
            .setRecipientConnection(connection).write();
}
```

Example request and response shapes (illustrative JSON representation of
ZeroMap; the field names are not reserved by TenIO):

```json
{"kind":"resume","identity":"demo-player","resume-token":"<T1>","sequence":0}
{"kind":"resumed","resume-token":"<T2>","sequence":0,"snapshot":{"identity":"demo-player","state-id":"<retained state>"}}
```

The client must atomically replace T1 with T2 only after receiving successful
recovery. If the response is lost after the old token was consumed, the client
may need a fresh authenticated login.

## Events, failure handling and transport changes

| Event / operation | Meaning |
| --- | --- |
| `EventConnectionEstablishedResult` | New-Player admission outcome; SUCCESS is not authentication. Also reports applicable initial admission refusals. |
| `EventPlayerLogin` | Fresh Player publication; issue initial token here if enabled. Not emitted again for the same retained Player. |
| `EventConnectionWillBeClosed` | Associated connection is closing; not necessarily permanent Player removal. |
| `EventPlayerConnectionRetry` | Application-managed authentication/lookup; skipped when a policy recognizes token-recovery credentials. |
| `EventPlayerConnectionReplacing` | Optional notice to the fenced old active Connection, before attaching its proposed replacement. |
| `RecoveryPolicy.resumed` | Token-specific snapshot/replay and rotated credential delivery; finishes before resumed event. |
| `EventPlayerConnectionResumed` | Successful association; in token mode emitted after policy delivery finishes. Avoid sending a second recovery response here. |
| `EventDisconnectPlayer` | Player disconnection cleanup on permanent removal paths, not a notification for every retained detach. |

During physical connection retirement, an observer failure in the
connection-will-close or player-disconnect notification is logged and
cleanup continues for the captured connection and Player.

Permanent retirement unpublishes the exact Player before running channel,
room and disconnect callbacks. Those callbacks run outside the Player
identity guard and may enter another Player's lifecycle. They receive the
retiring instance. The registry permits a new instance for the same identity
and keeps the retiring instance unavailable for registration until its cleanup
ends. A stale unsubscribe cannot remove that identity's replacement channel
member.

The idle sweep nominates candidates. Runtime rechecks the exact registration,
detached grace period and pending recovery under the identity guard before
retiring a candidate. The token timer also nominates an exact enrollment and
rechecks its deadline at commit under that guard. Finishing recovery first
invalidates the nomination. When token expiry wins, an expired in-flight
recovery can lose only its captured route. A stale detached enrollment does
not close an active connection established outside the token policy.

- A reliable read/write loss or connection exception can start an enrolled
  recovery window. Explicit logout, kick, ban, server shutdown and idle
  cleanup revoke recovery; these are not recoverable token disconnects.
  An optional primary reliable receive timeout closes with
  `ConnectionDisconnectMode.IDLE` and `PlayerDisconnectMode.CONNECTION_LOST`;
  current token eligibility does not include that close reason. Unenrolled
  application retention follows its independent close-mode decision.
- Expired, wrong, reused or concurrently consumed tokens are refused. A
  refused fresh Connection must not displace a valid existing owner. The
  application decides its user-facing sign-in retry messaging; invalid token
  claims currently close without an application recovery-result callback.
- If the grace expires and cleanup completes, the original Player is removed
  along with room/channel membership and its incarnation. A fresh login after
  removal loads durable progress from application storage, not Core recovery.
- Reconnection may change the named reliable listener or switch Stream and
  Message. No raw Datagram can authenticate a Player independently.
  The old Datagram association is invalidated on replacement; obtain fresh
  association credentials and register against an eligible named companion.
  Only resume gameplay after required reliable and optional companion setup.
- Both mechanisms retain the same registered Player count on eligible detach
  and successful recovery. The address, named listener and live admission
  limits still apply to every newly opened physical Connection. See
  [data flow](transports/data-flow.md) and [lifecycles](lifecycle/README.md).
- On the client, use a bounded, backoff-based reconnect attempt. Stop after
  authenticated refusal, explicit logout, or a terminal grace failure. A
  transport closure alone may not indicate a precise server-side reason.

## Run both real local examples

The [reconnection examples](examples/reconnection/) run one configured server
per JVM using the public embedded entry point and real loopback Message sockets.
Both use the same initial authentication component and an ephemeral generated
account credential; the token profile also issues its own Core recovery token.
The client aborts the first socket to simulate network loss, attempts invalid
recovery, recovers the original Player, then replaces a still-active connection.
The token example additionally rejects the consumed token and verifies rotation.
No credentials are printed, persisted, forwarded to external systems or usable
outside the disposable demonstration. The local XML uses unencrypted loopback
only; for actual deployment use a trusted encrypted transport. See the
[provider TLS configuration](configuration-overrides.md#websocket-netty-websocket).

| File | Purpose |
| --- | --- |
| [application.xml](examples/reconnection/application.xml) | Enables retention with both application-managed events. |
| [token.xml](examples/reconnection/token.xml) | Disables unenrolled retention and selects the token policy. |
| [ReconnectionDemo.java](examples/reconnection/ReconnectionDemo.java) | Complete server components, bounded client and runtime assertions. |
| [run.py](examples/reconnection/run.py) | Compiles against the current reactor classpath; runs each selected mode in a fresh JVM. |

From the `tenio-core` repository root, build and run the existing
`ModuleBoundaryTest` to generate the reactor-classpath receipt used by the
examples. Java 21 and Python 3 are required:

**Windows CMD:**

```bat
set "JAVA_HOME=%USERPROFILE%\scoop\apps\temurin21-jdk\current"
mvn.cmd -pl tenio-runtime -am -Dtest=ModuleBoundaryTest -Dsurefire.failIfNoSpecifiedTests=false test
python docs\examples\reconnection\run.py --java "%JAVA_HOME%\bin\java.exe"
```

**Linux/macOS:**

```sh
mvn -pl tenio-runtime -am -Dtest=ModuleBoundaryTest -Dsurefire.failIfNoSpecifiedTests=false test
python3 docs/examples/reconnection/run.py --java "$JAVA_HOME/bin/java"
```

A completed full test gate also generates the receipt. Run a fresh build after
changing sources. Use `--mode application` or `--mode token` to run a single
walkthrough. The launcher allocates disposable loopback ports and shuts down
the server after each test. Expected output includes:

```text
PASS: unexpected loss retained the original Player with no connection
PASS: invalid credentials refused without creating another Player
PASS: new connection, same Player and application state
PASS: old active route notified and retired; replacement owns the Player
PASS: application reconnection walkthrough
PASS: rotated token and rejected old token
PASS: token reconnection walkthrough
```

The independent [TenIO Examples SDK showcase](https://github.com/congcoi123/tenio-examples#example-14-standalone-java-client-sdk)
demonstrates token snapshot recovery with the native Java Client SDK, actual
Stream/Message switches and companion association. The SDK repository's
`verification/check-showcase.py` checks all eight TCP/WebSocket and Zero/MessagePack
combinations when built against the same Core artifacts. Core's
`RecoveryManagerTest`, `RecoveryProcessorTest`, `RecoveryRetentionTest`,
`RecoveryLoginBindingTest` and `ConfiguredTransportLauncherTest` cover further
expiry, replay, generation and real configured-listener behavior. See
[validation](validation.md) and [benchmarks](../benchmarks/README.md).

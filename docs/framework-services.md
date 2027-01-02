# TenIO framework services

TenIO Core provides command execution, authenticated Player recovery, queued delivery,
performance archives, public room discovery and typed replicated state. This guide covers their
APIs, configuration, resource bounds and integration with application protocols. Each section
explains the startup configuration or API call that activates its service. The framework preserves
existing wire formats and reserves no application operation codes.

Default application policy implementations and bounded execution/queue state belong to Services.
Runtime configures and orchestrates them. See the [module ownership and naming guide](module-boundaries.md).

## Command execution

### Register a command

```java
@ClientCommand(value = 42, name = "ready", execution = ExecutionMode.ROOM,
    requestsPerSecond = 2, burst = 4)
public final class ReadyCommand extends AbstractClientCommandHandler<Player, DataCollection> {
  @Override
  public void execute(Player player, DataCollection message) {
    // Mutate room state here. All ROOM commands for this room share a lane.
  }
}
```

Import `ExecutionMode` from `com.tenio.core.command.client`. The Injector registers the annotation
through the client command manager. Register a `ClientCommandPolicy` bean for automatic routing
from the common Stream/Message/Datagram receive path, or use event mode without a policy.
The startup log names the selected mode; command mode never falls back to the player-message
event. Core caches whether commands exist at startup. See the README extension/default tables.

The repository's [ReadyCommand.java](examples/ReadyCommand.java) is a real example: it validates
the joined room and the `ready` field, updates replicated state, and replies with the new state
and revision. Its profile is `capabilities-example`; see
[ApplicationFeatures.java](examples/ApplicationFeatures.java) for initialization.
For example, after authentication and room join, a client can submit the following payload
using the application's command policy (which maps `op` to the command code):

```java
var request = ZeroUtility.newZeroMap()
    .putShort("op", (short) 42)
    .putBoolean("ready", true);
```

TenIO does not reserve the `op` field or the command code 42.

| Mode | Contract |
| --- | --- |
| `INLINE` (default) | Synchronous handler execution on the caller. Authenticated network input already runs on the shared Player lane. Manual invocations run on the calling thread. |
| `PLAYER` | Shared FIFO mailbox for one authenticated Player incarnation, including different commands. An admitted Connection is required. |
| `ROOM` | Shared FIFO mailbox for one room, including different players and handlers. Membership and an admitted Connection are required. |
| `CONCURRENT` | Independent virtual-thread invocations, subject to the shared command-dispatch bound (separate from authentication admission). |

Command registration resolves its annotation and execution mode once, alongside the display metadata
and rate limits. Dispatch uses the registered metadata rather than looking up annotations on each request.
The handler map is read-only; register commands through the manager to keep routing and rate limits consistent.

### Mailbox capacity and command rate limits

Configure per-Player and per-Room mailbox capacities in server XML, not in individual annotations.
The shared command limits are automatically sized from effective JVM processors, heap and configured
population; see [automatic resource protection](configuration-overrides.md#automatic-resource-protection):

```xml
<Configuration>
    <Properties>
        <Property name="max-pending-player-commands">100</Property>
        <Property name="max-pending-room-commands">64</Property>
    </Properties>
</Configuration>
```

Both settings have the CLI override and positive integer validation described in the
[configuration manual](configuration-overrides.md). Restart to change capacities.
The former `mailboxCapacity` annotation attribute has been removed.

| Setting | Unit and scope | Default and validation |
| --- | --- | --- |
| `max-pending-commands` | Maximum outstanding application invocations across all execution lanes. | Automatic; positive advanced override. |
| `max-concurrent-command-lanes` | Maximum active Player, Room and independent execution lanes, not connected Players. | Automatic; positive and no greater than the global invocation limit. |
| `max-pending-player-commands = 100` | Maximum outstanding work (queued **plus running**) per authenticated Player lane. | 100; must be positive. |
| `max-pending-room-commands = 64` | Maximum outstanding work (queued **plus running**) per Room lane. | 64; must be positive. |
| `requestsPerSecond = 2` | Sustained token refill rate for each authenticated player identity and command code, at the command manager. | 0 disables this command's limiter; must be non-negative. |
| `burst = 4` | Maximum saved tokens in that same bucket. It allows a short burst above the sustained rate. | 0 uses `requestsPerSecond` when positive; must be non-negative. A positive burst alone does not enable limiting. |

#### Example 1: a busy lobby mailbox

A room with `max-pending-room-commands = 64` allows one running invocation and up to
63 waiting. Suppose the handler is still running while 63 more requests have passed their
individual rate limits and joined the lane:

| Outstanding before arrival | Incoming ROOM invocation with capacity 64 | Outstanding after |
| --- | --- | --- |
| 0 | Admitted, starts draining | 1 |
| 63 | Admitted, waits behind earlier work | 64 |
| 64 | Rejected, not added to the mailbox | 64 |
| 63 (after one completes) | Admitted if all other limits permit | 64 |

All ROOM commands for the same room share this FIFO lane, not 64 slots for each player
or handler. Every Room lane has the same configured capacity regardless of command code.
Other rooms have their own lanes and may execute independently, subject to the dispatcher-wide limits.

A PLAYER command is useful for inventory or personal settings, where one player's operations
must be ordered but other players can proceed independently. The server's
`max-pending-player-commands` (default 100) applies to both authenticated input and manual PLAYER
command dispatch. Commands already executing on their own Player lane run there without a second enqueue.
ROOM commands can move from the Player lane to the room lane; their per-room capacity is separate.
INLINE does not create an additional mailbox and CONCURRENT uses independent worker admission.

#### Example 2: four quick ready clicks, then two per second

The token bucket starts full with four tokens. Each allowed request consumes one token.
At two tokens per second, one token becomes available every 500 ms. This is continuous
refill using monotonic time, not a counter reset at each wall-clock second.
Assume the following times are when Alice's requests reach the rate limiter:

| Time | Request | Tokens after check | Rate decision |
| --- | --- | --- | --- |
| 0 ms | Four rapid requests | 0 | All four allowed |
| 0 ms | Fifth immediate request | 0 | Rejected |
| 250 ms | Another request | 0.5 | Rejected |
| 500 ms | Another request | 0 | Allowed |
| 1,000 ms | Another request | 0 | Allowed |
| 3,000 ms | No requests for two seconds | 4 available | Bucket is full again |

A full bucket never stores more than four tokens, regardless of idle time. Sustained
traffic gets two tokens per second, not four per second. The limiter does not delay a
rejected request or retry it later. Bob has his own bucket for code 42, and Alice's
other command codes have independent rules.

#### Example 3: choose values for different game actions

The following are alternative handler annotations with application-selected unique codes,
not universal production defaults. Choose values based on the workload and measured handler time.

```java
// Chat: allow short bursts, suppress sustained spam.
@ClientCommand(value = 43, name = "chat", execution = ExecutionMode.PLAYER,
    requestsPerSecond = 2, burst = 4)

// Turn-based game: serialize moves from both players in the same room.
@ClientCommand(value = 44, name = "play-turn", execution = ExecutionMode.ROOM,
    requestsPerSecond = 2, burst = 2)

// Movement samples: allow a faster input stream; still keep outstanding work bounded.
@ClientCommand(value = 45, name = "move", execution = ExecutionMode.PLAYER,
    requestsPerSecond = 20, burst = 5)
```

Attach each annotation to its own handler class. Both `chat` and `move` share the
same Player lane and its configured capacity of 100 by default. Their rate buckets remain independent. Movement remains subject to server-side
validation, sequence handling and application simulation rules; rate limiting does not provide
those rules. For room mutations, use the ROOM lane or another explicit shared mutation context.
A small mailbox limits accumulated latency; a larger one is not a throughput increase.
Prefer short handlers, bounded I/O, and measure queue pressure before raising capacities.

### Connection and Datagram admission pressure

The global `max-concurrent-admissions` setting limits live initial reliable login,
recovery and companion-access tasks, not authenticated command execution. A single shared
positive limit covers all configured eligible listeners. A task owns a virtual-thread
slot until it completes, including time spent waiting on an application database or
other I/O. There is no separate per-transport admission pool and no pending admission
queue. Zero is invalid.

| Task | Uses a live admission slot? |
| --- | --- |
| Initial login, including authentication callback | Yes, for the complete task |
| Recovery/reconnect to an existing Player | Yes, for the complete task |
| Datagram companion access validation | Yes, for the complete task |
| Accepted connection waiting for its initial message | No |
| Established Player input, command handler, game chat | No |
| Connected or retained detached Player at rest | No |
| HTTP/Cluster exchange | No; separately bounded |

With capacity 256, 200 logins + 40 recoveries + 16 Datagram access validations
exhaust the shared limit. The next task is rejected immediately rather than queued,
whether the server has 10 or 1,000 registered Players. The existing connection result and Datagram validation result callbacks
receive `REACHED_MAX_CONCURRENT_ADMISSIONS`. A reliable refusal carries the new
Connection for an optional final response; a Datagram refusal has a null Player
and an null `DatagramConnection` because validation never ran. Neither may start new login
work. Keep these callbacks nonblocking; the runtime counts each rejection and
uses a bounded WARN fallback only if the corresponding event is not implemented.
See the [admission-capacity observer example](examples/AdmissionCapacityObserver.java)
and [configuration manual](configuration-overrides.md#authentication-and-execution-limits).

### Connection admission refusals

The `EventConnectionEstablishedResult<D>` callback receives a typed `ConnectionAdmission<D>`.
Every outcome other than `SUCCESS` is a refusal; only success permits new Player authentication.
Physical transport admission, address filtering, Player registration and live admission task capacity
are separate limits. The per-address filter counts reliable Connections even before authentication;
its slot releases when the physical connection retires. The Player registry instead counts
registered attached Players, retained detached Players and bots until removal. A successful
connection admission does not reserve a Player slot and the later login call can still fail
if capacity becomes exhausted concurrently.

| Result | Trigger | Registered Connection? | Client reply |
| --- | --- | --- | --- |
| `SUCCESS` | Initial admission accepted | Yes | Normal application login may continue. |
| `REACHED_MAX_PLAYERS` | `max-number-players`: registered Players including retained Players | Yes | Optional final reliable reply, then close. |
| `REACHED_MAX_CONCURRENT_ADMISSIONS` | `max-concurrent-admissions`: live login/recovery/companion admission tasks | Yes | Optional final reliable reply, then close. |
| `REACHED_MAX_CONNECTION_PER_IP` | `max-connections-per-ip`: simultaneous admitted physical connections from one IP | No | Immediate closure, no application reply. |
| `ADDRESS_BANNED` | Banned remote address | No | Immediate closure, no application reply. |

The Player limit is not a physical connection limit. An existing Player may recover
through its normal recovery policy; this result refers to new Player admission.
Named listener capacity is a separate provider-level resource limit. A peer rejected
before application Connection registration must not acquire a Connection solely to
send a rejection packet. This preserves the address-based protection; the server-side
event retains `admission.refusal()` metadata for diagnostics. A client seeing an early
close cannot distinguish every security refusal from an unavailable server or network
failure. Show a generic connection failure and use bounded backoff instead of tight
reconnection loops.

For registered refusals, send a final reply synchronously inside the event callback
using the connection-scoped response builder. The reliable writer owns the reply and
subsequent close once `writeThenClose()` is called; the lifecycle must not immediately
retire the transport behind it. If no final response is requested, the runtime closes
after the event. Delivery remains best-effort; failed serialization, queue rejection,
transport failure or shutdown may close without a reply. Ordinary `write()` or a response
scheduled after the callback does not transfer final-close ownership.

For example, integrate the following branch into a registered handler extending
`AbstractHandler` (the success path remains the application's authentication logic):

```java
@Override
public void onConnectionEstablishedResult(ConnectionAdmission<DataCollection> admission) {
    if (!admission.isRefused()) {
        // Continue the application's normal login path here.
        return;
    }
    switch (admission.result()) {
        case REACHED_MAX_PLAYERS, REACHED_MAX_CONCURRENT_ADMISSIONS ->
            admission.connection().ifPresent(connection ->
                connectionResponse()
                    .setContent(DataUtility.newZeroMap().putString("error", admission.result().name()))
                    .setRecipientConnection(connection)
                    .writeThenClose());
        case ADDRESS_BANNED, REACHED_MAX_CONNECTION_PER_IP -> {
            // Server-side diagnostics only; never attempt application delivery.
        }
        default -> { }
    }
}
```

Choose the data format agreed with the initiating client (the snippet uses Zero).
The application's protocol owns the displayed error messages. These refusal handlers must not
authenticate a Player, wait for the remote recipient, or start another admission.
The admission-capacity observer can run on a transport caller thread.

### Admission, rejection and diagnostics

The server first admits authenticated decoded messages into the bounded Player lane.
After the policy resolves a command, the manager checks its rate bucket before executing or
dispatching it to the required lane. This means the mailbox and rate limiter protect
different stages. The shared dispatcher automatically sizes queued/running invocations across all lanes and active lanes from effective JVM processors, heap and population. Advanced overrides use
`max-pending-commands` and `max-concurrent-command-lanes`; the latter must not exceed the former.
The ingress charge is the validated serialized length after transformations, not the configured maximum decoded size. ROOM and CONCURRENT handoffs temporarily require a second reservation until detachment is accounted for; an explicit count or lane limit of one can reject secondary work, without running it inline or bypassing the ceiling. Idle Players hold no execution lane. A new lane or independent CONCURRENT invocation
can be rejected if no worker slot is available; an existing lane can accept further work
within its bounds. These limits can reject a request even when its own rate bucket allows it.

- If the initial Player lane rejects admission, the command manager throws `RejectedExecutionException`.
  The internal connection lifecycle catches it; Stream, Message and Datagram ingress count the
  rejected message once and do not close the connection. The previously accepted work stays queued.
  When capacity is free, a subsequent request can be accepted. This does not change initial authentication
  admission or transport/protocol failure handling.
- If the command rate limit rejects an invocation, the handler is skipped and its rate-rejection
  counter is incremented. The ordinary player-message event is never used as a fallback.
- If subsequent command dispatch rejects admission, a deliberate manual
  `ClientCommandManager.invoke` can throw `CommandMailboxFullException` (a
  `RejectedExecutionException`). It returns false for a rate-limit rejection, not a completion receipt. Automatic network
  routing catches it and accounts for the rejection without closing the connection; it does not
  automatically send a busy/retry response. If application-level retry feedback is needed, design it explicitly.
- Rate-limit acceptance is counted before command dispatch and is not refunded when dispatch
  later rejects it. In particular, rate acceptance is neither mailbox admission nor handler
  completion. The `limits` monitor command shows cumulative accepted/rejected rate checks
  by code; use execution diagnostics and application acknowledgments separately.

### Notify the application of rejected requests

Implement the optional `EventPlayerRequestRejected<Player>` from `tenio-api` on a
scanned event handler. It receives the authenticated Player, a
`PlayerRequestRejectionReason` and an `Optional<Short>` containing the command code
if command routing already resolved it.

| Reason | When | Command code |
| --- | --- | --- |
| `MAILBOX_FULL` | Player mailbox, Room mailbox or shared execution capacity cannot admit the request. | Empty before envelope routing, otherwise present. |
| `RATE_LIMITED` | The resolved command's per-Player token bucket has no available token. | Present. |

For example, the application may send its own busy response (see the compiled
[RequestRejections.java](examples/RequestRejections.java) example):

```java
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.handler.event.EventPlayerRequestRejected;
import java.util.Optional;

@EventHandler
public final class RequestRejections extends AbstractHandler
    implements EventPlayerRequestRejected<Player> {

    @Override
    public void onPlayerRequestRejected(Player player, PlayerRequestRejectionReason reason,
                                        Optional<Short> commandCode) {
        var content = map().putString("error", reason.name());
        commandCode.ifPresent(code -> content.putShort("op", code));
        response().setContent(content).setRecipientPlayer(player).write();
    }
}
```

The example envelope is application-defined, not a reserved TenIO protocol. The
client decides whether to retry, with backoff and application-level idempotency
where needed. Consider rate-limiting busy replies to avoid adding outbound pressure.
The callback must return quickly: initial Player mailbox saturation can notify on an
ingress thread, while resolved command rejections can notify on the Player lane.
It does not enqueue new work in a full mailbox. Synchronous Player replies are
fenced to the original connection generation; stale or closed senders are not notified.
Do not perform blocking I/O or ordered state mutations in this observer.
TenIO catches unexpected observer failures separately and does not disconnect a Player
because a request was rejected.

When the observer is registered, the expected-rejection DEBUG fallback is suppressed.
Without an observer, the rejection is still counted and optionally logged at DEBUG.
Rate-limit counters and execution/network drop counters retain their distinct meanings.
No automatic response, retry or ordinary message-event fallback occurs.

Accepted async commands receive a detached Zero/MessagePack input copy when crossing
execution contexts. Queued work is skipped if its original physical binding is stale or
its room changed. Commands already running must cooperate with interruption and observe
their own application state versions. Inline commands, event handlers, and direct Room
mutations do not automatically join a ROOM lane. Commands lacking their required
room/connection context are rejected before input copying or dispatch; they do not produce
ERROR stack traces. Application handler failures still propagate or are logged by their
execution context. External completions must re-enter the application's mutation context before commit.

Workers stop before SERVER_TEARDOWN, discard queued requests and wait at most five seconds in
total. Blocking handlers must use I/O timeouts and release resources on interruption. Virtual threads
are not an unlimited-work admission mechanism. This feature does not implement transactions or
provide rollback for a handler that partially updates state before throwing.

### Run the focused verification

From the repository root, with the project's Maven dependencies available:

```bat
mvn.cmd -pl tenio-runtime -am "-Dtest=CommandLimitsTest,CommandDispatcherTest,CommandExecutionTest,ClientCommandManagerTest,ClientCommandRoutingTest,CommandContextRejectionTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

On Linux/macOS, replace `mvn.cmd` with `mvn`. The existing tests cover the
2-per-second/4-token bucket, concurrent calls, ordered Player and Room work,
shared mailbox saturation, stale generation handling, and command routing.

## Application-managed reconnection

Set `keep-player-on-disconnection=true` and register active `EventPlayerConnectionRetry`
and `EventPlayerConnectionResumed` handlers. The former authenticates a fresh reliable
handshake and returns the original Player; the latter delivers current application state.
The ordinary login handler must reject failed explicit resume requests rather than create
another Player. `max-player-idle-time` controls the detached Player lifetime.
See the [complete reconnection guide](reconnection.md#application-managed-reconnection)
for configuration, sequence diagrams, examples and failure handling.

## Authenticated recovery

The [token-based walkthrough](reconnection.md#token-based-authenticated-recovery) includes
both policy and login components, a client, and real loopback verification.
Provide one scanned `@Component`/`@Bean` implementing `RecoveryPolicy`. Without that bean, all
existing retry/disconnection behavior is retained. A policy enables the shared reliable Stream/Message
handshake path and a one-second expiry job through the Injector-owned scheduler.

After the application's normal authentication/login succeeds:

```java
String token = api().getRecoveryManager().issue(player);
// Deliver this token privately over the authenticated encrypted connection.
```

Policy defaults are a 30-second disconnected grace period, 4,096 enrolled players, 256 replay events
and 256 KiB replay bytes per player. Replay events expire after two minutes by default. Override the policy methods to choose bounded application
values. Resource limits and strategy are captured at startup, not changed at runtime. Explicit logout, kick, ban, idle cleanup and server shutdown do not create recovery windows.
Only enrolled players use these recovery rules, independently of the legacy
`keep-player-on-disconnection` setting. Unenrolled players continue to use that setting even when
a policy is configured; an explicit close of an enrolled player does not fall back to it.
Unexpected read/write loss and connection exceptions can retain enrolled players. Enrolling a
player does not make messages durable across a process restart. Existing idle-player maintenance
can end a recovery window earlier; choose an idle timeout longer than the desired grace period.

`credentials(connection, message)` returns the identity, opaque token and last applied sequence when
the handshake requests recovery, or null for the existing login/retry flow. Never return an identity
based only on a player name as proof of recovery. A present invalid/expired token closes the fresh
connection; it does not fall back to a normal login. One claim wins concurrent attempts. Successful
recovery rotates the token. Failed attachment/delivery revokes the prior credential and requires a
new authenticated login.

| Strategy | Application contract |
| --- | --- |
| `SNAPSHOT` (default) | Return current authoritative state and its latest sequence. No replay event archive is retained. |
| `REPLAY` | Call `record(player, message)` for selected replayable updates in mutation order. Reject reconnect when the client's cursor predates retained coverage. |
| `SNAPSHOT_AND_REPLAY` | Capture a snapshot with the exact cursor represented in it, then replay retained messages after that cursor. |

`record` does not automatically capture all Responses, inventory transactions or property changes.
The application chooses which updates may be replayed. Do not duplicate an update in both the
snapshot and the subsequent replay. Call `RecoveryPolicy.recover` in the same room mutation context
used by state changes/broadcasts: override it to hold that context across `capture.get()` and
`resumed(...)`. The default implementation is appropriate only when the application already
serializes those operations. The application supplies a consistent snapshot/cursor pair.

The new physical connection is attached before `resumed` delivers the snapshot, ordered replay and rotated
token. The connection's virtual reader waits up to five seconds for an in-flight delivery before dispatching
queued gameplay, preserving the recovery barrier without silently discarding commands. Failed or
timed-out delivery closes the new connection. Clients must still wait for the recovery response
before sending gameplay commands. PLAYER_CONNECTION_RESUMED
is emitted after the callback completes. Existing old-connection fencing remains active. An application
must serialize live broadcasts with recovery delivery to prevent newer output overtaking the
snapshot; it must not block network threads indefinitely waiting for external services.

Client adapter requirements: privately retain the current token, track the last applied replay
cursor, send recovery credentials after transport reconnection, apply snapshot before replay,
ignore duplicate sequences, and replace the old token only from a successful recovery response.
The server does not automatically reconnect client sockets or guarantee exactly-once application
side effects. Tokens require an encrypted transport; adding a policy does not enable TLS itself.

## Queued delivery

```java
response().setContent(position).setRecipientPlayer(player)
    .delivery(DeliveryOptions.replaceable("position:" + entityId, Duration.ofMillis(150)))
    .write();
```

`DeliveryOptions` holds queued-message mode, replacement key and lifetime. `important()` retains
FIFO order without expiry or replacement; `replaceable(key, lifetime)` can supersede a matching
unclaimed update; `bestEffort(lifetime)` allows capacity dropping and optional expiry.

Congestion admission is a separate `OutboundQueuePolicy` responsibility. The default policy
silently rejects incoming datagrams at 90% or greater packet occupancy or a hard capacity bound. Reliable Stream and Message packets remain
eligible until full. Delivery mode cannot bypass these rules, provide datagram reliability, reorder
retained FIFO packets or bypass hard packet/byte bounds. Register an application policy bean to
change admission rules. Both reliable transport types and their authenticated Datagram companions
use independent per-connection queues with the same admission policy.

The priority component, `Priority` enum and `withPriority(...)` API have been removed without
compatibility adapters. The record constructor is now `DeliveryOptions(mode, key, timeToLive)`.
Existing mode factory methods keep their signatures; custom admission rules belong in a policy.

`OutboundQueuePolicy.applyPolicy(queue, packet, capacityExceeded)` receives a read-only `QueueView` and returns a `Decision` enum:
`ACCEPT`, `REJECT` or `REJECT_SILENTLY`. The queue computes the capacity flag from projected packet
count and byte usage, allowing for an eligible replacement. Policies control admission and
rejection visibility; the queue enforces hard bounds uniformly for every transport. All datagram rules
live in `DefaultOutboundQueuePolicy`. A custom policy can admit datagrams above 90% or make a rejection
visible/silent for any transport, but cannot bypass hard bounds.

`put` returns `ENQUEUED`, `EXPIRED`, `DROPPED`, `POLICY_REJECTED`,
`SILENTLY_DROPPED` or `SILENTLY_POLICY_REJECTED`. Hard-bound failures count as capacity drops;
other policy rejections count as policy drops. The writer counts both visible and silent outcomes,
logs only visible rejections and schedules only admitted packets. `putWithDelivery` delegates to
`put` and preserves its result for basic and enhanced delivery alike.
Expected outbound policy and capacity rejections never throw, regardless of transport or delivery
mode. Enum decisions/results require no allocation. Unexpected failures retain normal error logging.

The default policy silently rejects datagrams at 90% occupancy or at a hard packet/byte bound. Reliable stream and message capacity rejections remain visible through the standard connection's rate-limited warning
gate. Connection/network totals are recorded even without monitor; queue diagnostics require monitor.
BEST_EFFORT capacity rejections also update their dedicated diagnostics when monitor is enabled.
Outbound visible capacity/policy rejections share at most one WARN per 30 seconds.
Application mailbox rejections are counted and delivered to an optional rejection observer;
otherwise they may be logged at DEBUG without a stack trace.
Expected outbound rejection warnings omit stack traces. Never use
replaceable/best-effort for purchases or final match results.

Responses with no delivery metadata retain basic FIFO behavior without replacement or expiry,
subject to the same transport admission policy. Every queued occurrence, including the writer's
head, counts toward the shared packet and serialized payload limits. The default payload budget
is 1 MiB and can be set with `max-connection-response-queue-bytes`. Runtime queues also share a finite
logical workload budget derived from effective JVM heap (heap / 8, capped at 256 MiB), including
128 estimated entry bytes per packet. Charges are released on every queue removal and physical
retirement; late offers cannot repopulate retired queues. Framing, transforms and
provider buffers have separate costs. Treat payload data as immutable after submission.
Replacement removes
one unclaimed update with the same key and transport and appends the newer one, preserving FIFO
among retained important events. A replacement rejected by policy restores the prior packet at
its original position. Expiry uses monotonic time. Packet TTL starts at `setDeliveryOptions`,
which the framework calls while creating a packet during `Response.write()`/`ConnectionResponse.writeThenClose()`.
Assigning `Response.delivery(...)` beforehand does not start a TTL. Serialization, encoding and
admission wait after packet creation consume that lifetime. Claimed, fragmented and final-close packets
are protected. Data already handed to a socket cannot be replaced or expired. A failed or rejected
final reliable response closes its recipients without waiting for an unsent final packet;
unexpected synchronous failures still propagate.

Only `monitor` enables the extra reason counters: expired updates, superseded updates and
best-effort capacity drops. Required queued-byte admission bookkeeping is independent of diagnostics.
Every reliable connection queue uses these options; coalescing cannot cross TransportKind boundaries.
One packet is claimed at a time; the next cannot reach its provider until local completion. A failed
reliable write retires that connection, while a failed Datagram send increments a drop counter and
keeps the reliable connection. A final reliable response ends admission on that route and closes after
its own local completion, or closes immediately if rejected at admission. On replacement, the old
queue discards unsent updates and retains its in-flight head and any admitted final response.

## Performance archives and native charts

```xml
<!-- Top-level Server/Properties -->
<Property name="profile">default,monitor,performance</Property>
```

`performance` is independent of `metrics` and `history`. The Injector selects `PerformanceJob`; its
five-second cadence is a private annotation constant, not an XML scheduler entry. Samples cover
players, rooms, connections, process CPU, heap, cumulative GC time, byte rates, cumulative drop counts
outstanding opted-in commands, lifetime execution failure counts, and coarse command execution p95/maximum durations. Rates use actual elapsed monotonic time. Command timing is enabled only by monitor/performance; it uses a fixed 64-bucket histogram. Its p95 is a power-of-two upper bound over completed calls since monitoring began, not a rolling exact percentile. The first rate sample
is zero because no prior sample exists. Unsupported process CPU is recorded as -1.

TSV exports go under `logs/performance/`, carry UTC epoch timestamps and a unique boot ID, rotate
at approximately 8 MiB, and retain at most seven files. The directory is exclusively locked while
its exporter is active; separate JVMs require separate working/output directories. The bounded
export queue contains at most 256 samples. I/O failures or overflow increment lost-export counts.
Graceful shutdown drains for at most five seconds; an abrupt process kill can lose pending samples.
Archive retention is file-count/size based, not a guarantee of seven days of history.

With a graphical `monitor`, a 720-sample ring is available and the native window adds
**Performance history**. Choose a metric and range, then Load. Queries run off the Swing event thread;
there is no additional polling timer. UTC files display in the window's local time zone. Boot changes
break plotted lines. Large ranges preserve CPU peaks in each bucket and the latest sample, so
other metrics at those selected points are approximate rather than averages or guaranteed peaks.

The `performance [minutes]` command accepts 1–10,080 minutes and returns at most 50 historical points.
The Java query API permits at most 2,000 points and retains only bounded bucket state while reading.
Without the graphical window, no recent-sample ring is allocated. Without `performance`, no recorder,
export thread, archive or sampling job is created. Operational `history` continues to record events
independently, with its existing storage behavior.

## Room role switching

A room owns the membership, participant slots and spectator capacity of its
original Player instances. Repeating a switch to the current role retains the
existing slot. A spectator has no participant slot. Use `Room.switchParticipantToSpectator(player)` to
release a participant slot, or `Room.switchSpectatorToParticipant(player, targetSlot)`
to reserve one. The overload without a target slot selects a free slot automatically.
A direct Room call completes successfully or throws `SwitchedPlayerRoleInRoomException`;
its `getResult()` supplies the reason. The direction-specific
`EventSwitchParticipantToSpectatorResult` and `EventSwitchSpectatorToParticipantResult`
contracts share the same result enum, so they do not need separate capacity codes.

| Result | Meaning |
| --- | --- |
| `SUCCESS` | The requested role switch completed. |
| `PLAYER_NOT_IN_ROOM` | The supplied Player is not the current member instance. |
| `TARGET_ROLE_FULL` | The requested role has reached its configured capacity, including zero permitted members. |
| `TARGET_SLOT_UNAVAILABLE` | There is participant capacity, but the explicit participant slot is invalid or already occupied. |

For example, if all spectator capacity is used, a participant requesting spectator
status receives `TARGET_ROLE_FULL`. A spectator requesting a participant role
receives the same reason when all participant capacity is used. If a participant
slot is still available but the requested numbered slot is occupied, the reason
is `TARGET_SLOT_UNAVAILABLE` instead. Capacity is checked before explicit slot
selection. On these failures the default Room leaves the member's role and slot
unchanged; successful role changes preserve Player authentication and connection
ownership.

## Public room discovery

```java
var directory = api().enableRoomDiscovery(Set.of("rank"), 10_000, 1_000);
directory.publish(room, "pong", "duel", "waiting", Map.of("rank", 3));
var page = directory.query(RoomDirectory.Query.group("pong"));
```

Call enable once during initialization. Nothing is published automatically. Summary fields are ID,
name, group, game type, application state, available participant slots, active flag and explicitly
allowlisted scalar attributes. Room passwords, owner secrets and existing property maps are not
copied. Custom searchable values are bounded String/Boolean/Integer/Long/finite Double values.
Groups index the catalog; queries inspect only the selected group, bound custom fields to 16 and
page size to 100. Store totals and cursors in the client; if revision changes between pages, restart
pagination. Summary visibility does not authorize joining a private room.

```java
var subscription = directory.subscribe(authenticatedIdentity, "pong");
var initial = directory.query(RoomDirectory.Query.group("pong"));
// Send initial page; ignore deltas <= initial.revision().
subscription.acknowledgeSnapshot(initial.revision());
var change = subscription.poll(); // null when caught up
```

Applications authorize access to groups and schedule bounded polling/delivery using their own
handlers/jobs. There is no thread or callback per subscription. Each identity may own four
subscriptions, each with at most 128 pending deltas. Overflow returns RESET, never an apparently
complete but missing update stream. Re-query then acknowledge the new snapshot revision. Changes
newer than the acknowledged revision are retained, including another RESET if the subscriber
fell behind again. Send identifiers/fields with an application-defined versioned envelope.

ServerApi joins/leaves, RoomManager renames/capacity changes and removals refresh/remove published
entries. Direct Room mutations and application state changes require `directory.refresh(room)` or
`publish(...)`. Final logout removes subscriptions. Recoverable disconnection retains them only
within the bounded recovery/player lifetime. Close an individual subscription when leaving a lobby.

## Typed replicated state

```java
var replication = api().enableStateReplication(10_000, 64 * 1024, 64);
var schema = Map.of(
    "ready", new ReplicatedState.Definition(ReplicatedState.Type.BOOLEAN,
        ReplicatedState.Visibility.ROOM, true, 1),
    "phase", new ReplicatedState.Definition(ReplicatedState.Type.STRING,
        ReplicatedState.Visibility.LOBBY, false, 32));
var state = replication.createRoom(room.getId(), owner.getIdentity(), schema);
state.updateServer(Map.of("ready", false, "phase", "waiting"), -1);
```

The registry bounds entity count; each entity bounds stored bytes and subscriptions. Schemas have
at most 64 fields. V1 supports Boolean, Integer, Long, finite Double and bounded UTF-8 String values.
Existing local property maps remain local. Arbitrary nested objects and simulation replication are
outside this scalar state API. Null batch values delete fields. Every batch validates completely
before changing values or advancing its revision; no-op batches keep the existing revision.

| Visibility | Readers |
| --- | --- |
| SERVER | Never included in client snapshots or deltas. |
| OWNER | The owner assigned at state creation. |
| ROOM | Current room members. |
| LOBBY | Authorized lobby subscribers and current room members. |

Client writes require the authenticated owner, an explicitly client-writable field, current room
membership for room-scoped state, and an exact expected revision. Server updates can supply an exact
revision or -1. Owner identity is immutable; handle ownership transfers explicitly in application
logic rather than assuming Room ownership automatically rewrites state authorization.

```java
var audience = new ReplicatedState.Audience(player.getIdentity(), isCurrentRoomMember, isAuthorizedLobbySubscriber);
var subscription = state.subscribe(player.getIdentity());
var initial = subscription.snapshot(audience);
var change = subscription.poll(audience);
```

Compute audience flags from actual server membership/authorization on every delivery. Never accept
these flags from a client. Polling filters queued deltas again, so a former room member cannot read
ROOM values queued before leaving. Send empty filtered deltas too: they advance the global revision
without exposing hidden values. On leave/logout, clients must discard previously delivered room
state; already received data cannot be revoked. A subscription queue holds at most 128 deltas;
RESYNC requires a new snapshot before continuing. There is no per-subscription worker/timer.

Final logout closes player state and removes its subscriptions to other states. Room removal closes
room state and all its subscriptions. Recoverable disconnection retains the logical player's state.
Server shutdown closes the registry. Client adapters must apply ordered revisions, detect missing
revisions, request a fresh snapshot, and check the resync marker. State changes are not automatically
written to sockets: applications choose their envelopes, authentication and send cadence.

## Cluster messaging

Optional Cluster connects application servers over authenticated private peer requests.
Applications use `EventClusterRequest` to route incoming operations and
`EventClusterLifecycle` to acquire the ready `ClusterClient`. The client provides asynchronous
request/response, demand-driven complete snapshots and per-peer outbound statistics. It does
not automatically distribute room or player ownership. Keep authoritative state and command
execution in the application, use bounded payloads and idempotent retry rules, and configure
explicit inbound route permissions for each peer. See the [Cluster guide](cluster.md) for
complete setup, security, usage and diagnostic examples.

## Validation

Run `mvn clean verify checkstyle:check` at the repository root on Java 21. The suite includes
concurrency, module-boundary and documented-example compilation tests. Integration tests exercise recovery through the common connection lifecycle service for Stream and
Message; they are not an end-to-end test of a real remote client or TLS deployment.

Start with command routing and delivery policies, then implement the client's recovery handshake.
Use the performance profile in a test instance to inspect queue and command behavior. Room
discovery and replicated state use application-defined client envelopes; negotiate protocol
versions before sending those messages to older deployed clients. The published [Example 13](https://github.com/congcoi123/tenio-examples#example-13-framework-services) targets Core 1.2.1, not the current Player API. Use the in-repository
[examples](examples) for current contracts; TLS and remote deployment remain application
integration checks.

### Player response addressing

For ordinary authenticated gameplay, `response().setRecipientPlayer(player)` captures
the exact authenticated incarnation and current physical binding generation. A delayed response does not follow a
replacement socket, and a detached target is not automatically queued for replay. Use the existing
recovery policy for replay when needed. Use `connectionResponse().setRecipientConnection(connection)` for
pre-authentication, recovery handshakes, and reliable final writes. The logical Response interface
no longer exposes connection targeting, physical recipient groups or final close. The
ConnectionResponse interface does not expose logical targets. Both runtime views retain the
explicit generation and mixed-target validation. An authenticated command/event's synchronous reply to its own
Player remains fenced to the original connection even if the command is still running during
reconnection. Capture an address before handing work to an independent asynchronous task if it
must remain tied to that generation. The public Player API exposes an opaque
incarnation ID; application metadata belongs in Player properties, not a second
separate authenticated participant object. See [lifecycle](lifecycle/README.md).

Select delivery capability with `route(DeliveryRoute.RELIABLE)` (default),
`PREFER_DATAGRAM`, or `DATAGRAM_ONLY`. This is independent of queued-message
`DeliveryOptions`. Datagram preference permits fallback only before dispatch
when no eligible Datagram path exists; it does not retransmit uncertain sends.
Final connection replies always use the reliable path, and Datagram-only final
writes are rejected. `ReliableConnection.hasReliableRoute()` reports configured
reliable capability; the optional `getDatagramConnection()` and its
`isAvailable()` report companion attachment and availability independently of
the provider label. The runtime groups
recipients by exact owner; no owner means no send, and ambiguous owners are
rejected before that group is dispatched. Each endpoint retains its framing,
queue and local completion behavior.

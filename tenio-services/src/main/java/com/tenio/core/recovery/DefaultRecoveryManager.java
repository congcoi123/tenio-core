/*
The MIT License

Copyright (c) 2016-2027 kong <congcoi123@gmail.com>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.
*/

package com.tenio.core.recovery;

import com.tenio.common.data.DataCollection;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Opt-in, process-local recovery authority with single-use tokens and bounded replay storage.
 * Enrollment follows application authentication. Process restart never restores credentials.
 *
 * @since 2.0.0
 */
public final class DefaultRecoveryManager implements RecoveryManager {

    /**
     * Number of secure random bytes in a recovery token.
     */
    private static final int TOKEN_BYTES = 32;
    /**
     * Maximum submitted recovery token length.
     */
    private static final int MAX_TOKEN_LENGTH = 64;
    /**
     * Maximum wait for recovery work to finish during shutdown.
     */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();
    /**
     * Maximum enrollments examined per replay maintenance pass.
     */
    private static final int PRUNE_ENTRIES_PER_TICK = 128;
    /**
     * Maximum replay records removed per maintenance pass.
     */
    private static final int PRUNE_RECORDS_PER_TICK = 1_024;

    private final RecoveryPolicy policy;
    private final Clock clock;
    private final BiConsumer<Player, BooleanSupplier> expiration;
    private final Map<String, Entry> players;
    private final Map<Player, Entry> identities;
    private final int maxPlayers;
    private final int maxReplayBytes;
    private final int maxReplayEvents;
    private final RecoveryPolicy.Strategy strategy;
    private final long graceMillis;
    private final long replayAgeMillis;
    private boolean closed;
    private int pruneOffset;

    /**
     * Creates a recovery authority with a system UTC clock.
     *
     * @param policy     application handshake and delivery callbacks
     * @param expiration removes a player whose disconnected recovery window expires
     */
    public DefaultRecoveryManager(RecoveryPolicy policy, Consumer<Player> expiration) {
        this(policy, expiration, Clock.systemUTC());
    }

    /**
     * Creates an authority with an injectable clock for deterministic expiry testing.
     *
     * @param policy     application recovery policy
     * @param expiration expired player cleanup
     * @param clock      clock used for retention and replay expiry
     */
    public DefaultRecoveryManager(RecoveryPolicy policy, Consumer<Player> expiration, Clock clock) {
        this(policy, clock, afterExpiry(expiration));
    }

    /**
     * Creates an authority whose runtime coordinates expiry with Player attachment.
     *
     * @param policy     application recovery policy
     * @param clock      clock used for retention and replay expiry
     * @param expiration runtime callback receiving the Player and exact expiry commit
     */
    public DefaultRecoveryManager(RecoveryPolicy policy, Clock clock,
                                  BiConsumer<Player, BooleanSupplier> expiration) {
        this.players = new HashMap<>();
        this.identities = new IdentityHashMap<>();
        this.policy = Objects.requireNonNull(policy);
        this.expiration = Objects.requireNonNull(expiration);
        this.clock = Objects.requireNonNull(clock);
        graceMillis = policy.grace().toMillis();
        replayAgeMillis = policy.maxReplayAge().toMillis();
        maxPlayers = policy.maxPlayers();
        maxReplayBytes = policy.maxReplayBytes();
        maxReplayEvents = policy.maxReplayEvents();
        strategy = Objects.requireNonNull(policy.strategy());
        if (graceMillis <= 0
            || replayAgeMillis <= 0
            || maxPlayers <= 0
            || maxReplayBytes <= 0
            || maxReplayEvents <= 0) {
            throw new IllegalArgumentException("Recovery bounds must be positive");
        }
    }

    private static byte[] token() {
        var token = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(token);
        return token;
    }

    private static BiConsumer<Player, BooleanSupplier> afterExpiry(Consumer<Player> listener) {
        Objects.requireNonNull(listener, "expiration");
        return (player, commit) -> {
            if (commit.getAsBoolean()) {
                listener.accept(player);
            }
        };
    }

    /**
     * Enrolls an authenticated player or rotates its existing token. Retained state is reset.
     *
     * @param player authenticated, logged-in player owned by this server
     * @return opaque token to send privately to that player
     */
    @Override
    public String issue(Player player) {
        Objects.requireNonNull(player);
        // Player implementations can own their own locks. Read their identity before taking ours.
        String identity = player.getIdentity();
        boolean loggedIn = player.isLoggedIn();
        if (!loggedIn || identity == null) {
            throw new IllegalStateException("Recovery enrollment requires an authenticated player");
        }
        byte[] token = token();
        synchronized (this) {
            if (closed || (!players.containsKey(identity) && players.size() >= maxPlayers)) {
                throw new IllegalStateException("Recovery closed or player capacity reached");
            }
            Entry old = players.get(identity);
            if (old != null) {
                identities.remove(old.player);
            }
            var entry = new Entry(player, identity, token);
            players.put(identity, entry);
            identities.put(player, entry);
            notifyAll();
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(token);
    }

    /**
     * Records only application-selected replayable messages. Call in game-state mutation order.
     *
     * @param player  enrolled player
     * @param message detached during this call
     * @return assigned sequence, or zero when not enrolled
     */
    @Override
    public long record(Player player, DataCollection message) {
        Entry enrolled;
        synchronized (this) {
            enrolled = entry(player);
            if (closed || enrolled == null) {
                return 0;
            }
        }
        // Detach custom data without holding the authority monitor. Call in application mutation order.
        var bytes = message.toBinaries();
        var type = message.getType();
        if (bytes.length > maxReplayBytes) {
            throw new IllegalArgumentException("Replay message exceeds byte bound");
        }
        synchronized (this) {
            Entry entry = entry(player);
            if (closed || entry != enrolled) {
                return 0;
            }
            long sequence = ++entry.sequence;
            if (strategy == RecoveryPolicy.Strategy.SNAPSHOT) {
                return sequence;
            }
            entry.events.add(new Message(sequence, type, bytes, clock.millis()));
            entry.bytes += bytes.length;
            prune(entry);
            while (entry.events.size() > maxReplayEvents || entry.bytes > maxReplayBytes) {
                var removed = entry.events.remove();
                entry.bytes -= removed.byteSize();
                entry.discardedThrough = removed.sequence();
            }
            return sequence;
        }
    }

    /**
     * Marks eligible transport failures as recoverable. Unenrolled players are not retained;
     * explicit logout, kick and ban remove an existing enrollment.
     *
     * @param player the player whose connection closed
     * @param reason the connection close reason
     * @return whether recovery retains the player
     */
    @Override
    public boolean disconnected(Player player, ConnectionDisconnectMode reason) {
        return disconnected(player, reason, false);
    }

    /**
     * Resolves recovery retention atomically with enrollment lookup. Enrolled players follow the
     * recovery policy independently of legacy retention. Unenrolled players use the caller's
     * retention decision. Explicit closes of enrolled players never fall back to legacy retention.
     *
     * @param player           the player whose connection closed
     * @param reason           the connection close reason
     * @param retainUnenrolled the caller's retention decision when this player is not enrolled
     * @return whether the player should be retained; a closed recovery manager always returns false
     */
    @Override
    public synchronized boolean disconnected(Player player, ConnectionDisconnectMode reason, boolean retainUnenrolled) {
        if (closed) {
            return false;
        }
        Entry entry = entry(player);
        if (entry == null) {
            return retainUnenrolled;
        }
        if (reason == ConnectionDisconnectMode.RECONNECTION && entry.claim != null) {
            return true;
        }
        boolean eligible = reason == ConnectionDisconnectMode.LOST_IN_READ
            || reason == ConnectionDisconnectMode.LOST_IN_WRITTEN
            || reason == ConnectionDisconnectMode.EXCEPTION;
        if (!eligible) {
            players.remove(entry.identity);
            identities.remove(player);
            notifyAll();
            return false;
        }
        if (entry.disconnectedAt < 0) {
            entry.disconnectedAt = clock.millis();
        }
        return true;
    }

    /**
     * Claims a token exactly once. Active connections may be replaced using their valid token.
     *
     * @param credentials application handshake credentials
     * @return exclusive claim, or null for invalid/expired credentials or replay gaps
     */
    @Override
    public synchronized Claim claim(RecoveryPolicy.Credentials credentials) {
        if (closed
            || credentials == null
            || credentials.identity() == null
            || credentials.token() == null
            || credentials.token().length() > MAX_TOKEN_LENGTH) {
            return null;
        }
        Entry entry = players.get(credentials.identity());
        if (entry == null
            || entry.claim != null
            || entry.token == null
            || expired(entry)
            || credentials.lastSequence() < 0
            || credentials.lastSequence() > entry.sequence) {
            return null;
        }
        byte[] supplied;
        try {
            supplied = Base64.getUrlDecoder().decode(credentials.token());
        } catch (IllegalArgumentException malformed) {
            return null;
        }
        if (!MessageDigest.isEqual(entry.token, supplied)) {
            return null;
        }
        prune(entry);
        if (strategy == RecoveryPolicy.Strategy.REPLAY
            && credentials.lastSequence() < entry.discardedThrough) {
            return null;
        }
        entry.token = null;
        entry.claimedAt = clock.millis();
        entry.claim = new Claim(entry.player, credentials);
        return entry.claim;
    }

    /**
     * Completes a successful transport attachment and captures recovery material. Application
     * snapshot construction executes outside this manager's monitor.
     *
     * @param claim exclusive accepted claim
     * @return immutable result, or throws when state cannot safely be reconstructed
     */
    @Override
    public Result complete(Claim claim) {
        long before;
        synchronized (this) {
            before = requireClaim(claim).sequence;
        }
        RecoveryPolicy.Snapshot snapshot = strategy == RecoveryPolicy.Strategy.REPLAY
            ? null
            : Objects.requireNonNull(policy.snapshot(claim.player(), before), "snapshot");
        Message encoded = snapshot == null
            ? null
            : new Message(
            snapshot.sequence(),
            snapshot.data().getType(),
            snapshot.data().toBinaries(),
            clock.millis());
        synchronized (this) {
            Entry entry = requireClaim(claim);
            prune(entry);
            long cursor = snapshot == null ? claim.credentials().lastSequence() : snapshot.sequence();
            if (cursor < entry.discardedThrough
                || cursor > entry.sequence
                || (strategy == RecoveryPolicy.Strategy.SNAPSHOT && cursor != entry.sequence)
                || (encoded != null && encoded.byteSize() > maxReplayBytes)) {
                throw new IllegalStateException("Recovery snapshot/replay cursor no longer covered");
            }
            var replay = strategy == RecoveryPolicy.Strategy.SNAPSHOT
                ? List.<Message>of()
                : entry.events.stream().filter(event -> event.sequence() > cursor).toList();
            entry.token = token();
            return new Result(
                Base64.getUrlEncoder().withoutPadding().encodeToString(entry.token),
                entry.sequence,
                encoded,
                replay
            );
        }
    }

    /**
     * Finishes recovery after its snapshot/replay response has been queued successfully.
     */
    @Override
    public synchronized void finish(Claim claim) {
        Entry entry = requireClaim(claim);
        entry.claim = null;
        entry.disconnectedAt = -1;
        notifyAll();
    }

    /**
     * Checks for an active recovery claim.
     *
     * @return whether a token claim is currently attaching/delivering this player's state
     */
    @Override
    public synchronized boolean isRecovering(Player player) {
        Entry entry = entry(player);
        return entry != null && entry.claim != null;
    }

    /**
     * Checks whether the captured claim can still attach or deliver recovery state.
     *
     * @param claim captured token recovery claim
     * @return whether the exact claim is current
     */
    public synchronized boolean ownsClaim(Claim claim) {
        Entry entry = entry(claim.player());
        return !closed && entry != null && entry.claim == claim;
    }

    /**
     * Revokes only the enrollment still owned by an unsuccessful recovery claim.
     *
     * @param claim captured token recovery claim
     * @return whether its enrollment was revoked
     */
    public synchronized boolean revokeClaim(Claim claim) {
        if (!ownsClaim(claim)) {
            return false;
        }
        revoke(claim.player());
        return true;
    }

    /**
     * Revokes a player's token and discards replay state after explicit logout or recovery failure.
     */
    @Override
    public synchronized void revoke(Player player) {
        Entry entry = entry(player);
        if (entry != null) {
            players.remove(entry.identity);
            identities.remove(player);
            notifyAll();
        }
    }

    /**
     * Waits for an in-flight recovery delivery before dispatching queued inbound gameplay. Only the
     * connection's virtual reader should call this; never call from a recovery callback. Wait is bounded
     * to five seconds, and interruption/failed delivery terminates admission explicitly.
     *
     * @param player player whose snapshot/replay must precede incoming gameplay
     * @return whether delivery finished and its original enrollment remains valid
     */
    @Override
    public synchronized boolean awaitReady(Player player) {
        Entry original = entry(player);
        if (original == null) {
            return !closed;
        }
        Claim awaited = original.claim;
        if (awaited == null) {
            return !closed;
        }
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(SHUTDOWN_TIMEOUT_SECONDS);
        while (!closed && entry(player) == original && original.claim == awaited) {
            long remaining = until - System.nanoTime();
            if (remaining <= 0) {
                return false;
            }
            try {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !closed && entry(player) == original && original.claim == null;
    }

    /**
     * Removes expired disconnected entries and invokes cleanup outside the manager's monitor.
     */
    @Override
    public void expire() {
        expire(expiration);
    }

    /**
     * Offers expired entries to the runtime without holding the recovery monitor. The runtime
     * commits under its Player identity guard so expiry and route attachment have one winner.
     *
     * @param onExpiry receives the Player and the exact expiry commit
     */
    void expire(BiConsumer<Player, BooleanSupplier> onExpiry) {
        List<Entry> candidates;
        synchronized (this) {
            candidates = players.values().stream().filter(this::canExpire).toList();
            pruneIdleReplay();
        }
        for (var entry : candidates) {
            onExpiry.accept(entry.player, () -> commitExpiry(entry));
        }
    }

    private boolean canExpire(Entry entry) {
        return entry.claim == null ? expired(entry) : clock.millis() - entry.claimedAt >= graceMillis;
    }

    private synchronized boolean commitExpiry(Entry expected) {
        if (players.get(expected.identity) != expected || !canExpire(expected)) {
            return false;
        }
        players.remove(expected.identity);
        identities.remove(expected.player);
        notifyAll();
        return true;
    }

    private void pruneIdleReplay() {
        if (strategy == RecoveryPolicy.Strategy.SNAPSHOT || players.isEmpty()) {
            return;
        }
        var entries = new ArrayList<>(players.values());
        int offset = pruneOffset % entries.size();
        int remaining = PRUNE_RECORDS_PER_TICK;
        long now = clock.millis();
        for (int visited = 0; visited < Math.min(PRUNE_ENTRIES_PER_TICK, entries.size()); visited++) {
            var entry = entries.get(offset);
            remaining -= prune(entry, now, remaining);
            offset = (offset + 1) % entries.size();
            if (remaining == 0) {
                break;
            }
        }
        pruneOffset = offset;
    }

    private void prune(Entry entry) {
        prune(entry, clock.millis(), Integer.MAX_VALUE);
    }

    private int prune(Entry entry, long now, int limit) {
        int removedCount = 0;
        while (removedCount < limit && !entry.events.isEmpty()
            && now - entry.events.getFirst().recordedAt() >= replayAgeMillis) {
            removedCount++;
            var removed = entry.events.remove();
            entry.bytes -= removed.byteSize();
            entry.discardedThrough = removed.sequence();
        }
        return removedCount;
    }

    private Entry requireClaim(Claim claim) {
        Entry entry = entry(claim.player());
        if (closed || entry == null || entry.claim != claim) {
            throw new IllegalStateException("Recovery claim no longer owns the player");
        }
        return entry;
    }

    private Entry entry(Player player) {
        return identities.get(player);
    }

    private boolean expired(Entry entry) {
        return entry.disconnectedAt >= 0 && clock.millis() - entry.disconnectedAt >= graceMillis;
    }

    /**
     * Revokes all credentials and releases stored application state.
     */
    @Override
    public synchronized void close() {
        closed = true;
        players.clear();
        identities.clear();
        notifyAll();
    }

    /**
     * Retains recovery identity, token, queued events, generation and outstanding claim state.
     */
    private static final class Entry {

        final Player player;
        final String identity;
        final ArrayDeque<Message> events;
        byte[] token;
        long disconnectedAt;
        long sequence;
        long discardedThrough;
        long bytes;
        Claim claim;
        long claimedAt;

        Entry(Player player, String identity, byte[] token) {
            this.events = new ArrayDeque<>();
            this.disconnectedAt = -1;
            this.player = player;
            this.identity = identity;
            this.token = token;
        }
    }
}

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

package com.tenio.core.entity.internal;


import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Owns incarnations by player identity, independently of physical connections.
 *
 * @since 2.0.0
 */
public final class PlayerIncarnationRegistry {

    private final ConcurrentHashMap<String, Entry> entries;
    private final AtomicLong generations;

    /**
     * Creates an empty registry for incarnations and physical owner generations.
     */
    public PlayerIncarnationRegistry() {
        this.entries = new ConcurrentHashMap<>();
        this.generations = new AtomicLong();
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " cannot be blank");
        }
        return normalized;
    }

    /**
     * Creates a new detached authenticated incarnation. A previously retained incarnation must be
     * explicitly closed before this identity can be opened again.
     *
     * @param playerId the nonblank approved player identity
     * @return the new active, detached incarnation
     * @throws IllegalStateException    if the identity already has a retained incarnation
     * @throws IllegalArgumentException if the identity is blank
     * @throws NullPointerException     if the identity is null
     * @since 2.0.0
     */
    public PlayerIncarnation open(String playerId) {
        String key = requireText(playerId, "playerId");
        long generation = generations.incrementAndGet();
        PlayerIncarnation incarnation = new PlayerIncarnation("player:" + key + ":" + generation, key);
        Entry entry = new Entry(incarnation, null, 0);
        if (entries.putIfAbsent(key, entry) != null) {
            throw new IllegalStateException("Player already has a retained incarnation: " + key);
        }
        return incarnation;
    }

    /**
     * Binds only a previously opened incarnation, never implicitly creating or reusing an
     * identity from a different incarnation.
     *
     * @param playerId             the approved player identity
     * @param expected             the exact incarnation being attached
     * @param physicalConnectionId the physical connection identifier
     * @return the new fencing token, or empty if the incarnation is no longer current
     * @throws NullPointerException     if the identity or expected incarnation is null
     * @throws IllegalArgumentException if the identity is blank or the connection identifier is negative
     * @since 2.0.0
     */
    public Optional<Binding> bindExisting(String playerId, PlayerIncarnation expected, long physicalConnectionId) {
        String key = requireText(playerId, "playerId");
        Objects.requireNonNull(expected, "expected");
        if (physicalConnectionId < 0) {
            throw new IllegalArgumentException("Physical connection identifier cannot be negative");
        }
        Binding[] result = {null};
        entries.computeIfPresent(key, (ignored, current) -> {
            PlayerIncarnation.State state = current.incarnation().state();
            if (current.incarnation() != expected
                || (state != PlayerIncarnation.State.ACTIVE && state != PlayerIncarnation.State.RECOVERING)) {
                return current;
            }
            long generation = generations.incrementAndGet();
            result[0] = new Binding(expected, physicalConnectionId, generation);
            return new Entry(current.incarnation(), result[0], current.recoveryGeneration());
        });
        return Optional.ofNullable(result[0]);
    }

    /**
     * Detaches only the exact incarnation and physical ownership token.
     *
     * @param expected the captured physical binding
     * @return whether that exact owner was detached
     */
    public boolean unbind(Binding expected) {
        Objects.requireNonNull(expected, "expected");
        boolean[] detached = {false};
        entries.computeIfPresent(expected.incarnation().playerId(), (ignored, current) -> {
            if (!expected.equals(current.binding())) {
                return current;
            }
            detached[0] = true;
            return new Entry(current.incarnation(), null, current.recoveryGeneration());
        });
        return detached[0];
    }

    /**
     * Closes the exact detached incarnation, without affecting a new login with the same identity.
     *
     * @param playerId the approved player identity
     * @param expected the exact detached incarnation to close
     * @return whether the expected detached incarnation was closed
     * @throws NullPointerException     if either argument is null
     * @throws IllegalArgumentException if the identity is blank
     * @since 2.0.0
     */
    public boolean close(String playerId, PlayerIncarnation expected) {
        String key = requireText(playerId, "playerId");
        Objects.requireNonNull(expected, "expected");
        Entry entry = entries.get(key);
        if (entry == null || entry.incarnation() != expected || entry.binding() != null) {
            return false;
        }
        boolean[] removed = {false};
        entries.computeIfPresent(key, (ignored, current) -> {
            // A detach/rebind/detach cycle can produce equivalent values but is a new entry.
            if (current != entry) {
                return current;
            }
            removed[0] = true;
            return null;
        });
        if (removed[0]) {
            entry.incarnation().close();
        }
        return removed[0];
    }

    /**
     * Retires every remaining incarnation after runtime connection and processor shutdown.
     * The caller must have stopped all admission and recovery work before invoking this method.
     *
     * @since 2.0.0
     */
    public void shutdown() {
        entries.forEach((key, entry) -> {
            if (entries.remove(key, entry)) {
                entry.incarnation().close();
            }
        });
    }

    /**
     * Claims recovery only for the expected logical incarnation.
     *
     * @param playerId the approved identity
     * @param expected the exact expected incarnation
     * @return a fenced recovery token when the expected incarnation is active
     * @throws NullPointerException     if either argument is null
     * @throws IllegalArgumentException if the identity is blank
     * @since 2.0.0
     */
    public Optional<RecoveryBinding> claimRecovery(String playerId, PlayerIncarnation expected) {
        String key = requireText(playerId, "playerId");
        Objects.requireNonNull(expected, "expected");
        RecoveryBinding[] result = {null};
        entries.computeIfPresent(key, (ignored, current) -> {
            if (current.incarnation() == expected
                && current.incarnation().transition(PlayerIncarnation.State.ACTIVE, PlayerIncarnation.State.RECOVERING)) {
                long nextRecoveryGeneration = current.recoveryGeneration() + 1;
                result[0] = new RecoveryBinding(current.incarnation(), nextRecoveryGeneration);
                return new Entry(current.incarnation(), current.binding(), nextRecoveryGeneration);
            }
            return current;
        });
        return Optional.ofNullable(result[0]);
    }

    /**
     * Completes only the exact logical recovery claim.
     *
     * @param claim the original recovery claim
     * @return whether the claim was still current and recovery completed
     * @throws NullPointerException if the claim is null
     */
    public boolean finishRecovery(RecoveryBinding claim) {
        return endRecovery(claim);
    }

    /**
     * Aborts only the exact logical recovery claim.
     *
     * @param claim the original recovery claim
     * @return whether the claim was still current and recovery ended
     * @throws NullPointerException if the claim is null
     */
    public boolean abortRecovery(RecoveryBinding claim) {
        return endRecovery(claim);
    }

    private boolean endRecovery(RecoveryBinding claim) {
        Objects.requireNonNull(claim, "claim");
        boolean[] changed = {false};
        entries.computeIfPresent(claim.incarnation().playerId(), (ignored, current) -> {
            if (current.incarnation() == claim.incarnation()
                && current.recoveryGeneration() == claim.recoveryGeneration()) {
                changed[0] = current.incarnation().transition(PlayerIncarnation.State.RECOVERING, PlayerIncarnation.State.ACTIVE);
            }
            return current;
        });
        return changed[0];
    }

    /**
     * Finds the retained incarnation independently of connection presence.
     *
     * @param playerId the nonblank player identity
     * @return the retained incarnation, if available
     * @throws IllegalArgumentException if the identity is blank
     * @throws NullPointerException     if the identity is null
     */
    public Optional<PlayerIncarnation> find(String playerId) {
        Entry entry = entries.get(requireText(playerId, "playerId"));
        return Optional.ofNullable(entry).map(Entry::incarnation);
    }

    /**
     * Retrieves the currently published physical ownership token.
     *
     * @param playerId the nonblank player identity
     * @return the current owner, or empty when absent or detached
     * @throws IllegalArgumentException if the identity is blank
     * @throws NullPointerException     if the identity is null
     */
    public Optional<Binding> currentBinding(String playerId) {
        Entry entry = entries.get(requireText(playerId, "playerId"));
        return entry == null ? Optional.empty() : Optional.ofNullable(entry.binding());
    }

    /**
     * Tests a previously captured owner without allocating a new binding snapshot.
     *
     * @param expected the immutable physical owner token
     * @return whether that exact logical and physical generation is still current
     * @since 2.0.0
     */
    public boolean matches(Binding expected) {
        Objects.requireNonNull(expected, "expected");
        Entry current = entries.get(expected.incarnation().playerId());
        return current != null && expected.equals(current.binding());
    }

    /**
     * Validates current ownership without creating a lookup snapshot or an Optional.
     *
     * @param playerId             the approved player identity
     * @param incarnation          exact authenticated lifetime
     * @param physicalConnectionId expected physical owner
     * @return whether the exact owner is current
     */
    public boolean matches(String playerId, PlayerIncarnation incarnation, long physicalConnectionId) {
        Entry current = entries.get(requireText(playerId, "playerId"));
        return current != null && current.incarnation() == incarnation && current.binding() != null
            && current.binding().physicalConnectionId() == physicalConnectionId;
    }

    /**
     * Immutable registry snapshot; the physical binding is reused by readers until ownership changes.
     */
    private record Entry(PlayerIncarnation incarnation, Binding binding, long recoveryGeneration) {
    }

    /**
     * Immutable token fencing recovery against later Player incarnations.
     *
     * @param incarnation        the incarnation at claim time
     * @param recoveryGeneration the positive recovery claim generation
     * @since 2.0.0
     */
    public record RecoveryBinding(PlayerIncarnation incarnation, long recoveryGeneration) {

        /**
         * Validates the recovery claim token.
         *
         * @throws NullPointerException     if the incarnation is null
         * @throws IllegalArgumentException if the recovery generation is not positive
         */
        public RecoveryBinding {
            Objects.requireNonNull(incarnation, "incarnation");
            if (recoveryGeneration < 1) {
                throw new IllegalArgumentException("recoveryGeneration must be positive");
            }
        }
    }

    /**
     * Immutable token fencing physical connection detachment.
     *
     * @param incarnation          the incarnation
     * @param physicalConnectionId the physical owner identifier
     * @param generation           the ownership generation
     * @since 2.0.0
     */
    public record Binding(PlayerIncarnation incarnation, long physicalConnectionId, long generation) {

        /**
         * Validates the ownership token.
         *
         * @throws NullPointerException if the incarnation is null
         */
        public Binding {
            Objects.requireNonNull(incarnation, "incarnation");
        }
    }
}

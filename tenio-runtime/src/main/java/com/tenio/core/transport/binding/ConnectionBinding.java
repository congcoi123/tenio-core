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

package com.tenio.core.transport.binding;

import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Fenced association between a incarnation and its current physical connection.
 *
 * @since 2.0.0
 */
public final class ConnectionBinding {

    private boolean retired;
    private long lastAssociatedGeneration;
    private final AtomicReference<PlayerIncarnationRegistry.Binding> playerAssociation;
    private final AtomicReference<Snapshot> current;

    /**
     * Creates a physical binding without a incarnation. Authentication may associate one later.
     * @since 2.0.0
     */
    public ConnectionBinding() {
        this.playerAssociation = new AtomicReference<>();
        this.current = new AtomicReference<>(new Snapshot(null, 0));
        // Pre-authentication connections have no player incarnation.
    }

    /**
     * Returns the authenticated incarnation associated with this connection, if any.
     *
     * @return the associated incarnation or empty before authentication or after retirement
     * @since 2.0.0
     */
    public Optional<PlayerIncarnation> incarnation() {
        return playerAssociation().map(PlayerIncarnationRegistry.Binding::incarnation);
    }

    /**
     * Publishes the player-scoped incarnation and exact registry generation after authentication.
     *
     * @param association the exact logical ownership token
     * @return whether the token was installed or was already current
     * @throws NullPointerException if the association is null
     */
    public synchronized boolean associate(PlayerIncarnationRegistry.Binding association) {
        Objects.requireNonNull(association, "association");
        if (retired) {
            return false;
        }
        PlayerIncarnationRegistry.Binding previous = playerAssociation.get();
        if (previous == association) {
            return true;
        }
        // Never allow an older generation to return after clearing a newer association.
        if (association.generation() <= lastAssociatedGeneration) {
            return false;
        }
        playerAssociation.set(association);
        lastAssociatedGeneration = association.generation();
        return true;
    }

    /**
     * Retrieves the exact installed logical ownership token.
     *
     * @return the association token when present
     */
    public Optional<PlayerIncarnationRegistry.Binding> playerAssociation() {
        return Optional.ofNullable(playerAssociation.get());
    }

    /**
     * Clears only the exact supplied ownership token.
     *
     * @param expected the previously installed token
     * @return whether this token was still current and cleared
     * @throws NullPointerException if the token is null
     */
    public synchronized boolean clearAssociation(PlayerIncarnationRegistry.Binding expected) {
        return playerAssociation.compareAndSet(Objects.requireNonNull(expected, "expected"), null);
    }

    /**
     * Permanently fences this physical binding against later association and clears its token.
     * This does not close the incarnation, which is independently owned by the registry.
     * @since 2.0.0
     */
    public synchronized void retire() {
        retired = true;
        playerAssociation.set(null);
    }

    /**
     * Installs a physical connection and advances its fencing generation.
     *
     * @param connection the new physical connection
     * @return the installed immutable snapshot
     * @throws NullPointerException if the connection is null
     * @throws IllegalStateException if this binding is retired
     */
    public synchronized Snapshot bind(ClientConnection connection) {
        Objects.requireNonNull(connection, "connection");
        if (retired) {
            throw new IllegalStateException("Physical connection binding is retired");
        }
        while (true) {
            Snapshot previous = current.get();
            Snapshot next = new Snapshot(connection, previous.generation() + 1);
            if (current.compareAndSet(previous, next)) {
                return next;
            }
        }
    }

    /**
     * Detaches only the matching physical connection and generation.
     *
     * @param connection the exact previously installed physical connection
     * @param generation the generation of the owner to detach
     * @return whether the matching owner was detached
     * @throws NullPointerException if the connection is null
     */
    public boolean unbind(ClientConnection connection, long generation) {
        Objects.requireNonNull(connection, "connection");
        while (true) {
            Snapshot previous = current.get();
            if (previous.connection() != connection || previous.generation() != generation) {
                return false;
            }
            if (current.compareAndSet(previous, new Snapshot(null, previous.generation()))) {
                return true;
            }
        }
    }

    /**
     * Retrieves a consistent immutable snapshot of the physical binding.
     *
     * @return the current connection and generation snapshot
     */
    public Snapshot snapshot() {
        return current.get();
    }
    /**
     * Retrieves the current provider-independent physical connection.
     *
     * @return the physical connection, or empty when detached
     */
    public Optional<ClientConnection> clientConnection() {
        return Optional.ofNullable(current.get().connection());
    }
    /**
     * Retrieves the current raw provider connection.
     *
     * @return the raw provider connection, if present
     */
    public Optional<TransportConnection> connection() {
        return clientConnection().map(ClientConnection::transportConnection);
    }

    /**
     * Immutable physical connection and fencing generation.
     *
     * @param connection the current connection, or null when detached
     * @param generation the nonnegative generation
     * @since 2.0.0
     */
    public record Snapshot(ClientConnection connection, long generation) {
        /**
         * Validates the physical binding generation.
         *
         * @throws IllegalArgumentException if the generation is negative
         */
        public Snapshot {
            if (generation < 0) {
                throw new IllegalArgumentException("generation cannot be negative");
            }
        }
    }
}

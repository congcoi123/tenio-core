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

package com.tenio.core.transport.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe registry of live physical transport connections.
 *
 * <p>The registry deliberately owns no logical player/connection state. Callers
 * register a connection when the transport accepts it and unregister it when
 * the transport reports closure or the owning runtime detaches it. A duplicate
 * connection identifier is rejected rather than silently replacing a live
 * connection.</p>
 *
 * @since 2.0.0
 */
public final class TransportConnectionRegistry {

    private final ConcurrentMap<ConnectionId, TransportConnection> connections;

    /**
     * Creates an empty registry for physical connections.
     */
    public TransportConnectionRegistry() {
        this.connections = new ConcurrentHashMap<>();
    }

    /**
     * Registers a live physical connection under its stable identifier.
     *
     * @param connection physical connection accepted by a transport
     * @throws IllegalArgumentException if its identifier is already registered
     * @throws NullPointerException if the connection or its identifier is null
     */
    public void register(TransportConnection connection) {
        Objects.requireNonNull(connection, "connection");
        ConnectionId id = Objects.requireNonNull(connection.id(), "connection id");
        if (connections.putIfAbsent(id, connection) != null) {
            throw new IllegalArgumentException("A connection is already registered: " + id);
        }
    }

    /**
     * Looks up the currently registered physical connection.
     *
     * @param id stable connection identifier, or null if no lookup is required
     * @return the registered connection, or empty when no match exists
     */
    public Optional<TransportConnection> find(ConnectionId id) {
        return id == null ? Optional.empty() : Optional.ofNullable(connections.get(id));
    }

    /**
     * Removes a connection only if the currently registered value is the same
     * instance. This prevents a late close callback from removing a replacement.
     *
     * @param connection physical connection reporting retirement
     * @return true if the matching registered value was removed
     * @throws NullPointerException if the connection or its identifier is null
     */
    public boolean unregister(TransportConnection connection) {
        Objects.requireNonNull(connection, "connection");
        return connections.remove(connection.id(), connection);
    }

    /**
     * Copies the observed live connections into an immutable, identifier-ordered list.
     *
     * @return immutable snapshot of the current registered connections
     */
    public List<TransportConnection> snapshot() {
        var result = new ArrayList<>(connections.values());
        result.sort(Comparator.comparing(connection -> connection.id().value()));
        return List.copyOf(result);
    }

    /**
     * Counts currently registered physical connections.
     *
     * @return number of registered connections
     */
    public int size() {
        return connections.size();
    }

    /**
     * Detaches and asynchronously closes the connections present at invocation.
     * Connections registered concurrently after the snapshot are not included.
     *
     * @return completion of the asynchronous close operations for the snapshot
     */
    public CompletionStage<Void> closeAll() {
        List<TransportConnection> closing = snapshot();
        for (TransportConnection connection : closing) {
            connections.remove(connection.id(), connection);
        }
        CompletableFuture<?>[] closes = closing.stream()
                .map(connection -> connection.closeAsync().toCompletableFuture())
                .toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(closes);
    }
}

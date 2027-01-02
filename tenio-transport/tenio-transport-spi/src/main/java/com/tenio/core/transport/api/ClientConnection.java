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

import com.tenio.core.transport.capability.TransportCapabilities;

import java.net.SocketAddress;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Framework-owned physical connection facade with an idempotent close lifecycle.
 *
 * @since 2.0.0
 */
public final class ClientConnection {

    private final String providerId;
    private final TransportConnection transportConnection;
    private final Instant createdAt;
    private final AtomicReference<CompletionStage<Void>> closeStage;
    private volatile Instant closedAt;

    /**
     * Creates the physical connection facade.
     *
     * @param providerId          owning provider identifier
     * @param transportConnection underlying transport
     */
    public ClientConnection(String providerId, TransportConnection transportConnection) {
        this.providerId = Objects.requireNonNull(providerId, "providerId").trim();
        if (this.providerId.isEmpty()) {
            throw new IllegalArgumentException("Provider ID cannot be blank");
        }
        this.transportConnection = Objects.requireNonNull(transportConnection, "transportConnection");
        this.createdAt = Instant.now();
        this.closeStage = new AtomicReference<>();
    }

    /**
     * Identifies this physical connection.
     *
     * @return stable physical connection identifier
     */
    public String id() {
        return transportConnection.id().value();
    }

    /**
     * Identifies the owning transport provider.
     *
     * @return identifier of the owning transport provider
     */
    public String providerId() {
        return providerId;
    }

    /**
     * Exposes the underlying transport.
     *
     * @return underlying physical transport connection
     */
    public TransportConnection transportConnection() {
        return transportConnection;
    }

    /**
     * Describes the available transport capabilities.
     *
     * @return supported transport capabilities
     */
    public TransportCapabilities capabilities() {
        return transportConnection.capabilities();
    }

    /**
     * Looks up the remote address.
     *
     * @return remote address if reported
     */
    public Optional<SocketAddress> remoteAddress() {
        return transportConnection.remoteAddress();
    }

    /**
     * Reports the current lifecycle state.
     *
     * @return current lifecycle state
     */
    public State state() {
        if (closedAt != null) {
            return State.CLOSED;
        }
        return closeStage.get() == null ? State.OPEN : State.CLOSING;
    }

    /**
     * Records when the facade was created.
     *
     * @return creation timestamp
     */
    public Instant createdAt() {
        return createdAt;
    }

    /**
     * Records when closure completed.
     *
     * @return closure timestamp, if closed
     */
    public Optional<Instant> closedAt() {
        return Optional.ofNullable(closedAt);
    }

    /**
     * Initiates or observes closure of this physical connection.
     *
     * @return completion of the idempotent physical close operation
     */
    public CompletionStage<Void> closeAsync() {
        CompletionStage<Void> existing = closeStage.get();
        if (existing != null) {
            return existing;
        }
        CompletableFuture<Void> result = new CompletableFuture<>();
        CompletionStage<Void> observation = result.minimalCompletionStage();
        if (!closeStage.compareAndSet(null, observation)) {
            return closeStage.get();
        }
        try {
            transportConnection.closeAsync().whenComplete((ignored, failure) ->
                finishClose(result, failure));
        } catch (Throwable failure) {
            finishClose(result, failure);
        }
        return observation;
    }

    private void finishClose(CompletableFuture<Void> result, Throwable failure) {
        closedAt = Instant.now();
        if (failure == null) {
            result.complete(null);
        } else {
            result.completeExceptionally(failure);
        }
    }

    /**
     * Connection lifecycle states used to reject work after closing begins.
     */
    public enum State {

        /**
         * Accepting traffic.
         */
        OPEN,
        /**
         * Closing; new traffic is rejected.
         */
        CLOSING,
        /**
         * Close operation finished.
         */
        CLOSED
    }
}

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

package com.tenio.core.transport.staging;

import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * An explicitly constructed, one-shot pilot around the loopback staging endpoint.
 * Owns its listener, not the application executor. It never selects a production route.
 *
 * @since 2.0.0
 */
public final class LocalStagingPilot {
    private static final int MAX_CONNECTIONS = 64;
    private static final int MAX_INGRESS_CHUNKS = 256;
    private static final long MAX_ACCOUNTED_BYTES = 48L * 1024 * 1024;
    // Staged writer snapshot budget plus socket write queue and two read buffers.
    private static final int TRANSPORT_ALLOWANCE_PER_ROUTE = 528 * 1024;

    /** Coarse operator state. A failed bind is never reported as ready. */
    public enum State {
        /** No endpoint was created because the pilot was disabled. */
        DISABLED,
        /** The pilot has not started yet. */
        NEW,
        /** The provider bind is in progress. */
        STARTING,
        /** The loopback endpoint can admit routes. */
        READY,
        /** Admission has stopped and existing routes are retiring. */
        DRAINING,
        /** Transport and application cleanup completed. */
        STOPPED,
        /** A lifecycle operation completed exceptionally. */
        FAILED
    }

    /**
     * Small, conservative limits for an isolated staging run. The buffered-byte estimate
     * excludes object, executor, application, and OS socket overhead; it is not a heap cap.
     *
     * @param endpoint underlying opt-in loopback settings
     * @param drain socket drain limit, independent of application cleanup
     */
    public record Plan(StagedPlayerEndpoint.Settings endpoint,
                                        StagedTcpPacketEndpoint.DrainPolicy drain) {
        /** Rejects a plan outside the pilot resource envelope before any socket opens. */
        public Plan {
            Objects.requireNonNull(endpoint, "endpoint");
            Objects.requireNonNull(drain, "drain");
            if (endpoint.maxConnections() > MAX_CONNECTIONS
                    || endpoint.maxChunks() > MAX_INGRESS_CHUNKS
                    || accountedBytes(endpoint) > MAX_ACCOUNTED_BYTES) {
                throw new IllegalArgumentException("Local staging pilot exceeds its buffer budget");
            }
        }

        /**
         * Reports an explicit off-by-default plan.
         *
         * @return an explicit off-by-default plan
         */
        public static Plan disabled() {
            return new Plan(StagedPlayerEndpoint.Settings.disabled(),
                    StagedTcpPacketEndpoint.DrainPolicy.defaults());
        }

        /**
         * Reports estimated bytes reserved by transport payload limits across all routes.
         *
         * @return estimated bytes reserved by transport payload limits across all routes
         */
        public long accountedBufferBytes() {
            return accountedBytes(endpoint);
        }
    }

    private static long accountedBytes(StagedPlayerEndpoint.Settings settings) {
        return settings.maxConnections() * ((long) settings.maxBytes()
                + TRANSPORT_ALLOWANCE_PER_ROUTE);
    }

    /**
     * Privacy-safe pilot observations. Route and identity counters have separate sample points,
     * so use the terminal snapshot for reconciliation. The local port is reported only when ready.
     *
     * @param state current pilot lifecycle state
     * @param address bound loopback address, when available
     * @param routes aggregate physical route counters
     * @param identities aggregate logical identity retention counters
     * @param drainDeadlineRetirements routes retired because the socket drain deadline expired
     */
    public record Snapshot(State state, Optional<InetSocketAddress> address,
                        StagedTcpPacketEndpoint.RouteSnapshot routes,
                        StagedPlayerDirectory.IdentitySnapshot identities,
                        long drainDeadlineRetirements) { }

    private static final StagedTcpPacketEndpoint.RouteSnapshot EMPTY_ROUTES =
            new StagedTcpPacketEndpoint.RouteSnapshot(0, 0, 0, 0, 0, 0, 0);
    private static final StagedPlayerDirectory.IdentitySnapshot EMPTY_IDENTITIES =
            new StagedPlayerDirectory.IdentitySnapshot(0, 0, 0, 0);

    private final Object lock = new Object();
    private final Optional<StagedPlayerEndpoint> endpoint;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final CompletableFuture<Void> stopped = new CompletableFuture<>();
    private final CompletionStage<Void> readyView = ready.minimalCompletionStage();
    private final CompletionStage<Void> stoppedView = stopped.minimalCompletionStage();
    private State state;
    private boolean startRequested;
    private boolean stopRequested;
    private Throwable startFailure;

    /**
     * Creates the pilot without binding or starting the caller's executor.
     *
     * @param provider explicitly selected provider supporting bounded stream drain
     * @param plan pilot resource policy
     * @param executor asynchronous application executor retained through stop
     * @param factory caller-owned application setup including any independently approved identity
     * @param errors non-blocking staging error observer
     */
    public LocalStagingPilot(DrainableStreamTransportProvider provider, Plan plan, Executor executor,
            StagedPlayerEndpoint.ApplicationFactory factory, Consumer<Throwable> errors) {
        Objects.requireNonNull(plan, "plan");
        endpoint = StagedPlayerEndpoint.createIfEnabled(provider, plan.endpoint(), executor, factory, errors,
                plan.drain());
        state = endpoint.isPresent() ? State.NEW : State.DISABLED;
    }

    /**
     * Starts this pilot once. Disabled, draining, and terminal pilots cannot become ready.
     *
     * @return the shared startup outcome while starting or ready
     */
    public CompletionStage<Void> start() {
        CompletionStage<Void> bind;
        synchronized (lock) {
            if (state == State.STARTING
                    || (state == State.READY && endpoint.orElseThrow().localAddress().isPresent())) {
                return readyView;
            }
            if (state != State.NEW) {
                return CompletableFuture.failedStage(
                        new IllegalStateException("Local staging pilot cannot start in " + state));
            }
            startRequested = true;
            state = State.STARTING;
            bind = endpoint.orElseThrow().start();
        }
        bind.whenComplete(this::completeStart);
        return readyView;
    }

    private void completeStart(Void ignored, Throwable failure) {
        boolean publishReady;
        boolean cleanFailedStart = false;
        Throwable cause = unwrap(failure);
        synchronized (lock) {
            publishReady = cause == null && !stopRequested;
            if (publishReady) {
                state = State.READY;
            } else if (cause != null && !stopRequested) {
                startFailure = cause;
                cleanFailedStart = true;
            }
        }
        if (publishReady) {
            ready.complete(null);
        } else {
            ready.completeExceptionally(cause == null
                    ? new IllegalStateException("Local staging pilot stopped before readiness") : cause);
        }
        if (cleanFailedStart) {
            stop();
        }
    }

    /**
     * Stops this pilot permanently. Keeps waiting for the real listener and application cleanup.
     *
     * @return a shared, read-only completion for the terminal outcome
     */
    public CompletionStage<Void> stop() {
        boolean neverStarted;
        synchronized (lock) {
            if (stopRequested) {
                return stoppedView;
            }
            stopRequested = true;
            neverStarted = !startRequested;
            if (state != State.DISABLED) {
                state = State.DRAINING;
            }
        }
        if (neverStarted) {
            ready.completeExceptionally(new IllegalStateException("Local staging pilot was not started"));
        }
        if (endpoint.isEmpty()) {
            stopped.complete(null);
        } else {
            endpoint.orElseThrow().stop().whenComplete(this::completeStop);
        }
        return stoppedView;
    }

    private void completeStop(Void ignored, Throwable failure) {
        Throwable cause = unwrap(failure);
        synchronized (lock) {
            if (cause == null) {
                cause = startFailure;
            }
            state = cause == null ? State.STOPPED : State.FAILED;
        }
        if (cause == null) {
            stopped.complete(null);
        } else {
            stopped.completeExceptionally(cause);
        }
    }

    /**
     * Observes a bounded wait without cancelling the real stop.
     *
     * @param limit positive observation budget, at most one day
     * @return stop completion or this observer's timeout
     */
    public CompletionStage<Void> stopWithin(Duration limit) {
        Objects.requireNonNull(limit, "limit");
        if (limit.isZero() || limit.isNegative() || limit.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("Pilot observation limit must be positive and at most 1d");
        }
        return stop().toCompletableFuture().orTimeout(limit.toNanos(), TimeUnit.NANOSECONDS)
                .minimalCompletionStage();
    }

    /**
     * Reports aggregate lifecycle and runtime state without identifiers or payloads.
     *
     * @return aggregate lifecycle and runtime state without identifiers or payloads
     */
    public Snapshot snapshot() {
        synchronized (lock) {
            if (endpoint.isEmpty()) {
                return new Snapshot(state, Optional.empty(), EMPTY_ROUTES, EMPTY_IDENTITIES, 0);
            }
            var live = endpoint.orElseThrow();
            var address = state == State.READY ? live.localAddress() : Optional.<InetSocketAddress>empty();
            // An unexpected acceptor failure clears its bound address before notifying observers.
            State observed = state == State.READY && address.isEmpty() ? State.FAILED : state;
            return new Snapshot(observed, address, live.routeSnapshot(), live.identitySnapshot(),
                    live.retiredAfterDrainDeadline());
        }
    }

    private static Throwable unwrap(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        return failure;
    }
}

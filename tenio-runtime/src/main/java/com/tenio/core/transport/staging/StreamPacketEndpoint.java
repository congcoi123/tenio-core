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

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.DrainableTransportConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.api.TransportServer;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.TransportDrainDeadlineException;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.protocol.ReliablePacketWriter;
import com.tenio.core.transport.protocol.StagedPacketRoute;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Bounded Stream admission and ordered packet processing for current configured listeners.
 * Supports explicit loopback pilots without selecting one implicitly.
 *
 * @since 2.0.0
 */
public final class StreamPacketEndpoint {

    /**
     * Maximum permitted socket drain wait in seconds.
     */
    private static final long MAXIMUM_DRAIN_SECONDS = 5;

    private final Object lock;
    private final StagedTrafficStatistics traffic;
    private final Set<Slot> slots;
    private final TransportServer server;
    private final InetSocketAddress requestedEndpoint;
    private final boolean loopbackOnly;
    private final Executor applicationExecutor;
    private final ApplicationLifecycleFactory applicationFactory;
    private final Consumer<Throwable> errorObserver;
    private final int maxConnections;
    private final int maxChunks;
    private final int maxBytes;
    private final DrainPolicy drainPolicy;
    private final BooleanSupplier admission;
    private long admitted;
    private long rejectedCapacity;
    private long rejectedStopping;
    private long retired;
    private long failedRoutes;
    private long retiredAfterDrainDeadline;
    private int peakRoutes;
    private CompletableFuture<Void> stopping;
    private CompletionStage<Void> stopView;

    /** Creates per-connection input handling. Replies are ready once input handling begins. */
    @FunctionalInterface
    public interface ApplicationFactory {
        /**
         * Creates a binding with physical-connection-scoped delivery and close handling.
         *
         * @param id accepted connection ID
         * @param replies sends encoded replies on this connection only
         * @return receiver of arbitrary, ordered input chunks
         */
        Consumer<byte[]> open(ConnectionId id, ReliablePacketWriter replies);
    }

    /** One lifecycle-aware application binding for a physical connection. */
    @FunctionalInterface
    public interface ApplicationLifecycleFactory {
        /**
         * Creates a binding with physical-connection-scoped delivery and close handling.
         *
         * @param connection handle valid only for this physical connection
         * @return the application lifetime, or null for a policy-refused peer
         */
        ApplicationBinding open(ApplicationConnection connection);
    }

    /** Byte input and terminal cleanup for exactly one accepted connection. */
    @FunctionalInterface
    public interface ApplicationBinding {
        /**
         * Receives copied stream bytes in application order.
         *
         * @param bytes an ordered, copied stream chunk, not a decoded packet
         */
        void onBytes(byte[] bytes);

        /**
         * Runs exactly once per binding, after stream and input callbacks end.
         * Implementations must not block waiting for the endpoint's stop result.
         * @param cause null on orderly close, or the primary route failure
         */
        default void onClosed(Throwable cause) { }
    }

    /** A physical connection handle is never rebound to a replacement connection. */
    public interface ApplicationConnection extends ReliablePacketWriter {
        /**
         * Reports the unique physical connection ID.
         *
         * @return the unique physical connection ID
         */
        ConnectionId id();

        /**
         * Reports the observed remote address, when supplied by the transport.
         *
         * @return the observed remote address, when supplied by the transport
         */
        default Optional<SocketAddress> remoteAddress() {
            return Optional.empty();
        }

        /**
         * Reports shared drained-close and application-cleanup result.
         *
         * @return shared drained-close and application-cleanup result
         */
        CompletionStage<Void> closeAsync();
    }

    /**
     * Creates the endpoint. The executor remains owned by the caller.
     *
     * @param provider explicitly selected provider supporting bounded stream drain
     * @param port loopback stream port, zero for an ephemeral port
     * @param maxConnections maximum accepted simultaneous routes
     * @param maxChunks per-route input chunk budget
     * @param maxBytes per-route input byte budget
     * @param applicationExecutor asynchronous executor for application callbacks
     * @param applicationFactory creates a receiver for each physical connection
     * @param errorObserver reports listener and route failures; must not block
     */
    public StreamPacketEndpoint(DrainableStreamTransportProvider provider, int port,
            int maxConnections, int maxChunks, int maxBytes,
            Executor applicationExecutor, ApplicationFactory applicationFactory,
            Consumer<Throwable> errorObserver) {
        this(provider, port, maxConnections, maxChunks, maxBytes, applicationExecutor,
                adapt(applicationFactory), errorObserver, DrainPolicy.defaults());
    }

    /**
     * Creates a staging endpoint that delivers physical connection cleanup callbacks.
     *
     * @param provider explicitly selected provider supporting bounded stream drain
     * @param port loopback stream port, zero for an ephemeral port
     * @param maxConnections maximum accepted simultaneous routes
     * @param maxChunks per-route input chunk budget
     * @param maxBytes per-route input byte budget
     * @param applicationExecutor asynchronous executor for application callbacks
     * @param applicationFactory creates a fresh binding for each accepted connection
     * @param errorObserver reports listener and route failures; must not block
     * @return the explicit localhost staging endpoint
     */
    public static StreamPacketEndpoint withApplicationLifecycle(DrainableStreamTransportProvider provider,
            int port, int maxConnections,
            int maxChunks, int maxBytes, Executor applicationExecutor,
            ApplicationLifecycleFactory applicationFactory, Consumer<Throwable> errorObserver) {
        return withApplicationLifecycle(provider, port, maxConnections, maxChunks, maxBytes,
                applicationExecutor, applicationFactory, errorObserver, DrainPolicy.defaults());
    }

    /**
     * Creates the staged listener with a selected socket-drain limit.
     *
     * @param provider explicitly selected provider supporting bounded stream drain
     * @param port loopback stream port (zero selects an ephemeral port)
     * @param maxConnections maximum accepted routes
     * @param maxChunks input chunk limit per route
     * @param maxBytes input byte limit per route
     * @param applicationExecutor asynchronous executor retained through stop
     * @param applicationFactory application setup and cleanup
     * @param errorObserver non-blocking failure notification
     * @param drainPolicy socket drain limit; application cleanup is not cancelled
     * @return the explicit localhost staging endpoint
     */
    public static StreamPacketEndpoint withApplicationLifecycle(DrainableStreamTransportProvider provider,
            int port, int maxConnections,
            int maxChunks, int maxBytes, Executor applicationExecutor,
            ApplicationLifecycleFactory applicationFactory, Consumer<Throwable> errorObserver,
            DrainPolicy drainPolicy) {
        return new StreamPacketEndpoint(provider, port, maxConnections, maxChunks, maxBytes,
                applicationExecutor, applicationFactory, errorObserver, drainPolicy);
    }

    /**
     * Composes the same bounded stream lifecycle on an explicitly configured primary listener.
     * The separate local factory remains loopback-only, including remote admission.
     * @param provider selected bounded-drain provider
     * @param config exact configured bind endpoint and socket options
     * @param maxConnections maximum concurrent routes
     * @param maxChunks input chunk budget per route
     * @param maxBytes input byte budget per route
     * @param applicationExecutor asynchronous callback executor
     * @param applicationFactory physical application binding factory
     * @param errorObserver bounded failure observer
     * @return configured primary endpoint, not started yet
     */
    public static StreamPacketEndpoint configured(DrainableStreamTransportProvider provider,
            TransportServerConfig config, int maxConnections, int maxChunks, int maxBytes,
            Executor applicationExecutor, ApplicationLifecycleFactory applicationFactory,
            Consumer<Throwable> errorObserver) {
        return configured(provider, config, maxConnections, maxChunks, maxBytes,
                applicationExecutor, applicationFactory, errorObserver, () -> true);
    }

    /**
     * Composes a configured Stream endpoint with a shared topology admission gate.
     * @param provider selected bounded-drain provider
     * @param config exact configured bind endpoint and options
     * @param maxConnections maximum concurrent routes
     * @param maxChunks input chunk budget per route
     * @param maxBytes input byte budget per route
     * @param applicationExecutor asynchronous callback executor
     * @param applicationFactory physical application binding factory
     * @param errorObserver bounded failure observer
     * @param admission nonblocking gate that opens only after the complete topology binds
     * @return endpoint that denies pre-ready peers before creating an application route
     * @since 2.0.0
     */
    public static StreamPacketEndpoint configured(DrainableStreamTransportProvider provider,
            TransportServerConfig config, int maxConnections, int maxChunks, int maxBytes,
            Executor applicationExecutor, ApplicationLifecycleFactory applicationFactory,
            Consumer<Throwable> errorObserver, BooleanSupplier admission) {
        return new StreamPacketEndpoint(provider, config, false, maxConnections, maxChunks, maxBytes,
                applicationExecutor, applicationFactory, errorObserver, DrainPolicy.defaults(),
                admission);
    }

    /**
     * Positive transport drain limit up to five seconds.
     *
     * @param socketDrainLimit maximum time allowed for physical socket output drain
     */
    public record DrainPolicy(Duration socketDrainLimit) {
        /** Validates the limit before a listener can start. */
        public DrainPolicy {
            Objects.requireNonNull(socketDrainLimit, "socketDrainLimit");
            if (socketDrainLimit.isZero() || socketDrainLimit.isNegative()
                    || socketDrainLimit.compareTo(Duration.ofSeconds(MAXIMUM_DRAIN_SECONDS)) > 0) {
                throw new IllegalArgumentException("Socket drain limit must be positive and at most 5s");
            }
        }

        /**
         * Reports the default five-second transport drain limit.
         *
         * @return the default five-second transport drain limit
         */
        public static DrainPolicy defaults() {
            return new DrainPolicy(Duration.ofSeconds(MAXIMUM_DRAIN_SECONDS));
        }
    }

    private static ApplicationLifecycleFactory adapt(ApplicationFactory factory) {
        Objects.requireNonNull(factory, "applicationFactory");
        return connection -> {
            var receiver = Objects.requireNonNull(factory.open(connection.id(), connection),
                    "staged application consumer");
            return receiver::accept;
        };
    }

    private StreamPacketEndpoint(DrainableStreamTransportProvider provider, int port,
            int maxConnections, int maxChunks, int maxBytes,
            Executor applicationExecutor, ApplicationLifecycleFactory applicationFactory,
            Consumer<Throwable> errorObserver,
            DrainPolicy drainPolicy) {
        this(provider, new TransportServerConfig("127.0.0.1", port, Map.of()), true, maxConnections,
                maxChunks, maxBytes, applicationExecutor, applicationFactory, errorObserver,
                drainPolicy, () -> true);
    }

    private StreamPacketEndpoint(DrainableStreamTransportProvider provider, TransportServerConfig config,
            boolean loopbackOnly, int maxConnections, int maxChunks, int maxBytes,
            Executor applicationExecutor, ApplicationLifecycleFactory applicationFactory,
            Consumer<Throwable> errorObserver, DrainPolicy drainPolicy, BooleanSupplier admission) {
        this.lock = new Object();
        this.traffic = new StagedTrafficStatistics();
        this.slots = new HashSet<>();
        this.admission = Objects.requireNonNull(admission, "admission");
        this.drainPolicy = Objects.requireNonNull(drainPolicy, "drainPolicy");
        this.loopbackOnly = loopbackOnly;
        requestedEndpoint = new InetSocketAddress(config.bindAddress(), config.port());
        if (requestedEndpoint.isUnresolved() || (!loopbackOnly && config.port() == 0)) {
            throw new IllegalArgumentException("Invalid configured stream bind address or port");
        }
        if (maxConnections < 1 || maxChunks < 1 || maxBytes < 1) {
            throw new IllegalArgumentException("Positive connection and input limits are required");
        }
        this.maxConnections = maxConnections;
        this.maxChunks = maxChunks;
        this.maxBytes = maxBytes;
        this.applicationExecutor = Objects.requireNonNull(applicationExecutor, "applicationExecutor");
        this.applicationFactory = Objects.requireNonNull(applicationFactory, "applicationFactory");
        this.errorObserver = Objects.requireNonNull(errorObserver, "errorObserver");
        Objects.requireNonNull(provider, "provider");
        var capabilities = provider.capabilities();
        if (!capabilities.reliableOrderedStream() || !capabilities.bidirectionalStreams()) {
            throw new IllegalArgumentException("Staging requires reliable bidirectional byte streams");
        }
        server = Objects.requireNonNull(
                provider.createServer(new TransportServerConfig(requestedEndpoint.getAddress().getHostAddress(),
                        config.port(), config.options())),
                "staging transport server");
        server.setListener(new TransportListener() {
            @Override
            public void onConnection(TransportConnection next) {
                accept(next);
            }
            @Override
            public void onFailure(Throwable failure) {
                report(failure);
            }
        });
    }

    /**
     * Reports completion of the underlying bind.
     *
     * @return completion of the underlying bind
     */
    public CompletionStage<Void> start() {
        return server.start().thenCompose(ignored -> {
            if (localAddress().isPresent()) {
                return CompletableFuture.completedStage(null);
            }
            var failure = new IllegalStateException("Stream provider did not bind the exact requested endpoint");
            return server.stop().handle((done, stopFailure) -> {
                if (stopFailure != null && primary(stopFailure) != failure) {
                    failure.addSuppressed(primary(stopFailure));
                }
                throw failure;
            });
        });
    }

    /**
     * Reports actual loopback address while the listener is bound.
     *
     * @return actual loopback address while the listener is bound
     */
    public Optional<InetSocketAddress> localAddress() {
        return server.localAddress()
                .filter(InetSocketAddress.class::isInstance)
                .map(InetSocketAddress.class::cast)
                .filter(address -> address.getAddress() != null
                        && requestedEndpoint.getAddress().equals(address.getAddress())
                        && address.getPort() > 0 && (requestedEndpoint.getPort() == 0
                        || address.getPort() == requestedEndpoint.getPort()));
    }

    /**
     * Reports number of currently owned, not yet retired connection slots.
     *
     * @return number of currently owned, not yet retired connection slots
     */
    public int activeRoutes() {
        synchronized (lock) {
            return slots.size();
        }
    }

    /**
     * Reports aggregate staging counters, without connection or player identifiers.
     *
     * @return aggregate staging counters, without connection or player identifiers
     */
    public RouteSnapshot routeSnapshot() {
        synchronized (lock) {
            return new RouteSnapshot(slots.size(), peakRoutes, admitted, rejectedCapacity,
                    rejectedStopping, retired, failedRoutes);
        }
    }

    /**
     * All route counters are scoped to one endpoint instance.
     *
     * @param active number of active entries or routes
     * @param peak highest observed active route count
     * @param admitted total accepted route count
     * @param rejectedCapacity connections denied by the bounded route capacity
     * @param rejectedStopping connections denied during endpoint shutdown
     * @param retired routes that completed retirement
     * @param failed retired routes with an exceptional outcome
     */
    public record RouteSnapshot(int active, int peak, long admitted, long rejectedCapacity,
                              long rejectedStopping, long retired, long failed) { }

    /**
     * Returns endpoint-local transport observations. Input chunks are not decoded commands,
     * write operations are not confirmed client receipts, and callback time is not a game tick.
     * Snapshot counters are sampled independently of {@link #routeSnapshot()}.
     *
     * @return cumulative counters and bounded callback latency observations
     */
    public TrafficSnapshot trafficSnapshot() {
        return traffic.snapshot();
    }

    /**
     * Cumulative staging-only telemetry. The p99 is an upper bound from fixed power-of-two
     * buckets and is zero if no callbacks were sampled. A close rejection is separate from
     * other unsuccessful write completions; neither represents a game-level drop count.
     *
     * @param inputChunks copied stream chunks admitted to the application path
     * @param inputBytes total bytes in admitted stream chunks
     * @param failedCallbacks application callbacks that failed
     * @param callbackP99UpperNanos upper bound of the callback p99 estimate in nanoseconds
     * @param callbackMaxNanos maximum observed callback duration in nanoseconds
     * @param completedWrites locally completed write operations
     * @param completedWriteBytes bytes in locally completed writes
     * @param rejectedClosingWrites write attempts rejected because a route was closing
     * @param otherFailedWrites write operations failing for other reasons
     */
    public record TrafficSnapshot(long inputChunks, long inputBytes, long failedCallbacks,
                                long callbackP99UpperNanos, long callbackMaxNanos,
                                long completedWrites, long completedWriteBytes,
                                long rejectedClosingWrites, long otherFailedWrites) { }

    /**
     * Reports retired routes whose primary outcome was a staging socket-drain deadline.
     *
     * @return retired routes whose primary outcome was a staging socket-drain deadline
     */
    public long retiredAfterDrainDeadline() {
        synchronized (lock) {
            return retiredAfterDrainDeadline;
        }
    }

    /**
     * Stops admission and closes accepted routes. Waits for framed input work
     * to finish. A stopped staging endpoint cannot be restarted.
     *
     * @return a shared completion for the acceptor and all owned routes
     */
    public CompletionStage<Void> stop() {
        ArrayList<Slot> owned;
        synchronized (lock) {
            if (stopping != null) {
                return stopView;
            }
            stopping = new CompletableFuture<>();
            stopView = stopping.minimalCompletionStage();
            owned = new ArrayList<>(slots);
        }
        var completions = new ArrayList<CompletableFuture<Void>>();
        completions.add(server.stop().toCompletableFuture());
        for (Slot slot : owned) {
            completions.add(slot.closeAsync().toCompletableFuture());
        }
        CompletableFuture.allOf(completions.toArray(CompletableFuture<?>[]::new))
                .whenComplete((ignored, failure) -> {
                    if (failure == null) {
                        stopping.complete(null);
                    } else {
                        stopping.completeExceptionally(failure);
                    }
                });
        return stopView;
    }

    private void accept(TransportConnection connection) {
        boolean eligible = connection instanceof DrainableTransportConnection && localAddress().isPresent()
                && connection.remoteAddress().filter(InetSocketAddress.class::isInstance)
                        .map(InetSocketAddress.class::cast)
                        .filter(address -> address.getAddress() != null
                                && (!loopbackOnly || address.getAddress().isLoopbackAddress()))
                        .isPresent();
        var slot = eligible ? new Slot((DrainableTransportConnection) connection,
                drainPolicy.socketDrainLimit(), traffic) : null;
        boolean reject;
        boolean invalid = false;
        synchronized (lock) {
            // A bound socket alone is not permission to publish an application route.
            boolean ready = admission.getAsBoolean();
            reject = stopping != null || !ready || slots.size() >= maxConnections || !eligible;
            if (stopping != null) {
                rejectedStopping++;
            } else if (!ready) {
                // No route was admitted, so there is no capacity slot or cleanup callback.
            } else if (slots.size() >= maxConnections) {
                rejectedCapacity++;
            } else if (!eligible) {
                invalid = true;
            } else {
                slots.add(slot);
                admitted++;
                peakRoutes = Math.max(peakRoutes, slots.size());
            }
        }
        if (reject) {
            if (invalid) {
                report(new IllegalStateException("Staging provider delivered an ineligible connection"));
            }
            connection.closeAsync().whenComplete((ignored, failure) -> report(failure));
            return;
        }
        try {
            var streams = connection.streams().orElseThrow();
            streams.openBidirectionalStream().whenComplete((stream, failure) -> {
                if (failure != null) {
                    closeRejected(slot, failure);
                    return;
                }
                try {
                    applicationExecutor.execute(() -> openRoute(slot, stream));
                } catch (RuntimeException | Error error) {
                    closeRejected(slot, error);
                }
            });
        } catch (RuntimeException failure) {
            closeRejected(slot, failure);
        }
    }

    private void openRoute(Slot slot, ReliableStream stream) {
        try {
            if (slot.closeRequested.get()) {
                // Stop won before setup; observe the physical close without creating a binding.
                slot.connection.closeAsync().whenComplete((ignored, failure) -> {
                    slot.route.completeExceptionally(new IllegalStateException("Staged setup was stopped"));
                    retire(slot, failure);
                });
                return;
            }
            var binding = applicationFactory.open(slot);
            if (binding == null) {
                // Preserve the failed-route accounting and terminal cleanup for an unbound peer.
                closeRejected(slot, new CancellationException("Stream admission refused"));
                return;
            }
            slot.binding = binding;
            publishRoute(slot, stream, binding);
        } catch (RuntimeException | Error failure) {
            closeRejected(slot, failure);
        }
    }

    private void publishRoute(Slot slot, ReliableStream stream, ApplicationBinding binding) {
        var route = new StagedPacketRoute(stream, applicationExecutor, bytes -> {
            // The async consumer may wake before listener installation returns.
            slot.route.join();
            long started = System.nanoTime();
            boolean succeeded = false;
            try {
                binding.onBytes(bytes);
                succeeded = true;
            } finally {
                traffic.recordInput(bytes.length, System.nanoTime() - started, succeeded);
            }
        }, maxChunks, maxBytes);
        route.termination().whenComplete((ignored, routeFailure) -> retire(slot, routeFailure));
        slot.route.complete(route);
    }

    private void closeRejected(Slot slot, Throwable failure) {
        try {
            slot.connection.closeAsync().whenComplete((ignored, closeFailure) -> {
                slot.route.completeExceptionally(failure);
                retire(slot, failure);
                if (closeFailure != failure) {
                    report(closeFailure);
                }
            });
        } catch (RuntimeException closeFailure) {
            slot.route.completeExceptionally(failure);
            retire(slot, failure);
            if (closeFailure != failure) {
                report(closeFailure);
            }
        }
    }

    private void retire(Slot slot, Throwable failure) {
        if (!slot.retirementStarted.compareAndSet(false, true)) {
            return;
        }
        Throwable cause = merge(slot.drainFailure, primary(failure));
        if (slot.binding == null) {
            finishRetirement(slot, cause);
            return;
        }
        try {
            applicationExecutor.execute(() -> finishRetirement(slot, cause));
        } catch (RuntimeException rejected) {
            report(rejected);
            try {
                Thread.ofVirtual().name("tenio-staged-retirement").start(() -> finishRetirement(slot, cause));
            } catch (RuntimeException | Error fallbackFailure) {
                completeRetirement(slot, merge(cause, fallbackFailure));
            }
        }
    }

    private void finishRetirement(Slot slot, Throwable cause) {
        Throwable outcome = cause;
        try {
            if (slot.binding != null) {
                slot.binding.onClosed(cause);
            }
        } catch (RuntimeException | Error callbackFailure) {
            outcome = merge(cause, callbackFailure);
        } finally {
            completeRetirement(slot, outcome);
        }
    }

    private void completeRetirement(Slot slot, Throwable outcome) {
        synchronized (lock) {
            slots.remove(slot);
            retired++;
            if (outcome != null) {
                failedRoutes++;
            }
            if (outcome instanceof TransportDrainDeadlineException) {
                retiredAfterDrainDeadline++;
            }
        }
        if (outcome == null) {
            slot.retired.complete(null);
        } else {
            slot.retired.completeExceptionally(outcome);
        }
        report(outcome);
    }

    private static Throwable merge(Throwable first, Throwable later) {
        if (first == null) {
            return later;
        }
        if (later != null && first != later) {
            first.addSuppressed(later);
        }
        return first;
    }

    private static Throwable primary(Throwable failure) {
        while (failure instanceof CompletionException && failure.getCause() != null) {
            failure = failure.getCause();
        }
        return failure;
    }

    private void report(Throwable failure) {
        Throwable cause = primary(failure);
        if (cause != null) {
            try {
                errorObserver.accept(cause);
            } catch (RuntimeException ignoredObserverFailure) {
                // Observers cannot prevent endpoint cleanup.
            }
        }
    }

    /**
     * Owns one admitted physical connection, packet route, traffic accounting and retirement completion.
     */
    private static final class Slot implements ApplicationConnection {
        private final DrainableTransportConnection connection;
        private final Duration drainLimit;
        private final StagedTrafficStatistics traffic;
        private final CompletableFuture<StagedPacketRoute> route;
        private final CompletableFuture<Void> retired;
        private final CompletionStage<Void> retirement;
        private final AtomicBoolean closeRequested;
        private final AtomicBoolean retirementStarted;
        private volatile ApplicationBinding binding;
        private volatile Throwable drainFailure;

        private Slot(DrainableTransportConnection connection, Duration drainLimit,
                StagedTrafficStatistics traffic) {
            this.route = new CompletableFuture<>();
            this.retired = new CompletableFuture<>();
            this.retirement = retired.minimalCompletionStage();
            this.closeRequested = new AtomicBoolean();
            this.retirementStarted = new AtomicBoolean();
            this.connection = connection;
            this.drainLimit = drainLimit;
            this.traffic = traffic;
        }

        @Override
        public ConnectionId id() {
            return connection.id();
        }

        @Override
        public Optional<SocketAddress> remoteAddress() {
            return connection.remoteAddress();
        }

        @Override
        public CompletionStage<Void> write(ByteBuffer bytes) {
            if (closeRequested.get() || retirementStarted.get()) {
                var failure = new WriteAfterCloseException();
                traffic.recordWrite(0, failure);
                return CompletableFuture.failedStage(failure);
            }
            if (!route.isDone()) {
                var failure = new IllegalStateException("Staged route is not ready for writes");
                traffic.recordWrite(0, failure);
                return CompletableFuture.failedStage(failure);
            }
            int length = bytes.remaining();
            return route.thenCompose(ready -> ready.write(bytes))
                    .whenComplete((ignored, failure) -> traffic.recordWrite(length, primary(failure)));
        }

        @Override
        public CompletionStage<Void> closeAsync() {
            if (closeRequested.compareAndSet(false, true)) {
                try {
                    connection.beginDrain(drainLimit);
                } catch (RuntimeException | Error failure) {
                    // A provider violating its declared capability must not strand a route.
                    // Preserve the primary failure, request physical close, and still wait
                    // for route and application cleanup through the same retirement future.
                    drainFailure = failure;
                    try {
                        connection.closeAsync();
                    } catch (RuntimeException | Error closeFailure) {
                        merge(failure, closeFailure);
                    }
                } finally {
                    route.thenAccept(StagedPacketRoute::closeAsync);
                }
            }
            return retirement;
        }
    }
}

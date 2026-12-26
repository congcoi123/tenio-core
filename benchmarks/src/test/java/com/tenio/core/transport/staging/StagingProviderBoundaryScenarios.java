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
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamAcceptorListener;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import com.tenio.core.transport.channel.StreamManager;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dependency-free staging checks with a provider that has no concrete NIO dependency.
 */
final class StagingProviderBoundaryScenarios {

    private static final int PORT = 19099;
    private static final Duration DRAIN = Duration.ofMillis(120);
    private static final TransportCapabilities STREAMS = new TransportCapabilities(
            true, false, true, false, false, false, false, 0, 1, 0);

    private StagingProviderBoundaryScenarios() {
    }

    /**
     * Repeats the six injected-provider contract cases outside Maven.
     *
     * @param args unused
     * @throws Exception if a check fails or times out
     */
    public static void main(String[] args) throws Exception {
        for (int run = 0; run < 100; run++) {
            rejectsProviderWithoutBidirectionalStreams();
            rejectsUnexpectedBoundAddress();
            rejectsConnectionWithoutDrain();
            rejectsNonLoopbackPeer();
            dispatchesAndDrainsThroughOnlySpi();
            failedDrainStillWaitsForCleanup();
        }
        System.out.println("Six injected-provider contracts passed in 100 repetitions.");
    }

    /**
     * Rejects provider without bidirectional streams.
     */
    static void rejectsProviderWithoutBidirectionalStreams() {
        var provider = new FakeProvider(TransportCapabilities.reliableOrdered(false), loopback(PORT));
        try {
            create(provider, new AtomicInteger(), new ArrayList<>());
            throw new AssertionError("Incompatible provider was accepted");
        } catch (IllegalArgumentException expected) {
            require(provider.creates == 0, "Ineligible provider must not create a server");
        }
    }

    /**
     * Rejects unexpected bound address.
     *
     * @throws Exception if the fixture operation fails
     */
    static void rejectsUnexpectedBoundAddress() throws Exception {
        for (InetSocketAddress reported : new InetSocketAddress[]{
                new InetSocketAddress("127.0.0.2", PORT), loopback(PORT + 1), null}) {
            var provider = new FakeProvider(STREAMS, reported);
            var calls = new AtomicInteger();
            var endpoint = create(provider, calls, new ArrayList<>());
            try {
                expectFailure(endpoint.start(), IllegalStateException.class);
                require(provider.server.stops == 1, "Failed readiness must stop the selected server");
                require(endpoint.localAddress().isEmpty(), "Wrong address must not be published");
                require(provider.creates == 1, "No fallback provider or listener");
                require(calls.get() == 0, "Wrong binding must not admit application work");
                require("127.0.0.1".equals(provider.config.bindAddress())
                        && provider.config.port() == PORT, "The binding request stays exact");
            } finally {
                get(endpoint.stop());
            }
        }
    }

    /**
     * Rejects connection without drain.
     *
     * @throws Exception if the fixture operation fails
     */
    static void rejectsConnectionWithoutDrain() throws Exception {
        var provider = new FakeProvider(STREAMS, loopback(PORT));
        var calls = new AtomicInteger();
        var errors = new ArrayList<Throwable>();
        var endpoint = create(provider, calls, errors);
        try {
            get(endpoint.start());
            var connection = new FakeConnection(loopback(23456));
            provider.server.listener.onConnection(connection);
            require(connection.closeCount() == 1 && calls.get() == 0, "Non-drainable connection retires before setup");
            require(endpoint.routeSnapshot().active() == 0 && endpoint.routeSnapshot().admitted() == 0,
                    "Rejected connection does not own application admission");
            require(errors.size() == 1, "Provider contract violation is reported");
        } finally {
            get(endpoint.stop());
        }
    }

    /**
     * Rejects non loopback peer.
     *
     * @throws Exception if the fixture operation fails
     */
    static void rejectsNonLoopbackPeer() throws Exception {
        var provider = new FakeProvider(STREAMS, loopback(PORT));
        var calls = new AtomicInteger();
        var errors = new ArrayList<Throwable>();
        var endpoint = create(provider, calls, errors);
        try {
            get(endpoint.start());
            var connection = new FakeDrainableConnection(new InetSocketAddress("192.0.2.1", 23456));
            provider.server.listener.onConnection(connection);
            require(connection.closeCount() == 1 && calls.get() == 0, "Non-loopback peer retires before setup");
            require(connection.armed == null && errors.size() == 1, "Rejected peer never starts a route");
        } finally {
            get(endpoint.stop());
        }
    }

    /**
     * Dispatches and drains through only spi.
     *
     * @throws Exception if the fixture operation fails
     */
    static void dispatchesAndDrainsThroughOnlySpi() throws Exception {
        var provider = new FakeProvider(STREAMS, loopback(PORT));
        var handle = new AtomicReference<StreamPacketEndpoint.ApplicationConnection>();
        var input = new AtomicReference<byte[]>();
        var cleanups = new AtomicInteger();
        var errors = new ArrayList<Throwable>();
        var endpoint = StreamPacketEndpoint.withApplicationLifecycle(provider, PORT, 1, 8, 1024,
                Runnable::run, connection -> {
                    handle.set(connection);
                    return new StreamPacketEndpoint.ApplicationBinding() {
                        @Override
                        public void onBytes(byte[] bytes) {
                            input.set(bytes);
                        }

                        @Override
                        public void onClosed(Throwable cause) {
                            require(cause == null, "Fake route must close cleanly");
                            cleanups.incrementAndGet();
                        }
                    };
                }, errors::add, new StreamPacketEndpoint.DrainPolicy(DRAIN));
        try {
            get(endpoint.start());
            var connection = new FakeDrainableConnection(loopback(23456));
            provider.server.listener.onConnection(connection);
            require(handle.get() != null && endpoint.activeRoutes() == 1, "SPI provider reaches application setup");
            connection.stream.listener.onData(ByteBuffer.wrap(new byte[]{1, 2, 3}));
            require(Arrays.equals(input.get(), new byte[]{1, 2, 3}), "Ordered bytes reach application");
            get(handle.get().write(ByteBuffer.wrap(new byte[]{4, 5})));
            require(Arrays.equals(connection.stream.written, new byte[]{4, 5}), "Application writes through SPI");
            get(handle.get().closeAsync());
            require(DRAIN.equals(connection.armed) && connection.closeCount() == 1,
                    "Drain reaches provider before closing the stream");
            get(endpoint.stop());
            require(cleanups.get() == 1 && endpoint.activeRoutes() == 0 && errors.isEmpty(),
                    "Application cleanup remains part of terminal completion");
        } finally {
            get(endpoint.stop());
        }
    }

    /**
     * Failed drain still waits for cleanup.
     *
     * @throws Exception if the fixture operation fails
     */
    static void failedDrainStillWaitsForCleanup() throws Exception {
        var provider = new FakeProvider(STREAMS, loopback(PORT));
        var cleanup = new AtomicReference<Throwable>();
        var errors = new ArrayList<Throwable>();
        var endpoint = StreamPacketEndpoint.withApplicationLifecycle(provider, PORT, 1, 8, 1024,
                Runnable::run, connection -> new StreamPacketEndpoint.ApplicationBinding() {
                    @Override
                    public void onBytes(byte[] bytes) {
                    }

                    @Override
                    public void onClosed(Throwable cause) {
                        cleanup.set(cause);
                    }
                }, errors::add, new StreamPacketEndpoint.DrainPolicy(DRAIN));
        get(endpoint.start());
        var connection = new FakeDrainableConnection(loopback(23456));
        connection.failDrain = true;
        provider.server.listener.onConnection(connection);
        expectFailure(endpoint.stop(), IllegalStateException.class);
        require(connection.closeCount() == 1 && endpoint.activeRoutes() == 0,
                "Failed drain still requests physical close and retires the route");
        require(cleanup.get() == connection.drainError && errors.equals(List.of(connection.drainError)),
                "Application cleanup and observer see the original provider failure");
    }

    private static StreamPacketEndpoint create(FakeProvider provider, AtomicInteger calls,
            List<Throwable> errors) {
        return StreamPacketEndpoint.withApplicationLifecycle(provider, PORT, 1, 8, 1024,
                Runnable::run, connection -> {
                    calls.incrementAndGet();
                    return bytes -> {
                    };
                }, errors::add, new StreamPacketEndpoint.DrainPolicy(DRAIN));
    }

    private static InetSocketAddress loopback(int port) {
        return new InetSocketAddress("127.0.0.1", port);
    }

    private static <T> T get(CompletionStage<T> stage) throws Exception {
        return stage.toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private static void expectFailure(CompletionStage<?> stage, Class<? extends Throwable> expected)
            throws Exception {
        try {
            get(stage);
            throw new AssertionError("Expected failed completion");
        } catch (ExecutionException failure) {
            require(expected.isInstance(failure.getCause()), "Wrong failure: " + failure.getCause());
        }
    }

    private static void require(boolean condition, String reason) {
        if (!condition) {
            throw new AssertionError(reason);
        }
    }

    /**
     * Test fake provider used by {@code StagingProviderBoundaryScenarios}, with {@code id}, {@code capabilities},
     * {@code createServer} operations.
     */
    private static final class FakeProvider implements DrainableStreamTransportProvider {
        private final TransportCapabilities capabilities;
        private final FakeServer server;
        private int creates;
        private TransportServerConfig config;

        private FakeProvider(TransportCapabilities capabilities, InetSocketAddress address) {
            this.capabilities = capabilities;
            server = new FakeServer(address);
        }

        @Override
        public String id() {
            return "test-provider";
        }

        @Override
        public TransportCapabilities capabilities() {
            return capabilities;
        }

        @Override
        public TransportServer createServer(TransportServerConfig requested) {
            config = requested;
            creates++;
            return server;
        }
    }

    /**
     * Test fake server used by {@code StagingProviderBoundaryScenarios}, with {@code setListener}, {@code start},
     * {@code localAddress} operations.
     */
    private static final class FakeServer implements TransportServer {
        private final InetSocketAddress reportedAddress;
        private TransportListener listener;
        private boolean running;
        private int stops;

        private FakeServer(InetSocketAddress reportedAddress) {
            this.reportedAddress = reportedAddress;
        }

        @Override
        public void setListener(TransportListener listener) {
            this.listener = listener;
        }

        @Override
        public CompletionStage<Void> start() {
            running = true;
            return CompletableFuture.completedStage(null);
        }

        @Override
        public Optional<InetSocketAddress> localAddress() {
            return running ? Optional.ofNullable(reportedAddress) : Optional.empty();
        }

        @Override
        public CompletionStage<Void> stop() {
            if (running) {
                running = false;
                stops++;
            }
            return CompletableFuture.completedStage(null);
        }
    }

    /**
     * Test fake connection used by {@code StagingProviderBoundaryScenarios}, with {@code id}, {@code capabilities},
     * {@code streams} operations.
     */
    private static class FakeConnection implements TransportConnection {
        private final InetSocketAddress peer;
        private int closes;

        private FakeConnection(InetSocketAddress peer) {
            this.peer = peer;
        }

        @Override
        public ConnectionId id() {
            return new ConnectionId("fake-connection");
        }

        @Override
        public TransportCapabilities capabilities() {
            return STREAMS;
        }

        @Override
        public Optional<StreamManager> streams() {
            return Optional.empty();
        }

        @Override
        public Optional<DatagramChannel> datagrams() {
            return Optional.empty();
        }

        @Override
        public Optional<SocketAddress> remoteAddress() {
            return Optional.of(peer);
        }

        final int closeCount() {
            return closes;
        }

        @Override
        public CompletionStage<Void> closeAsync() {
            if (closes == 0) {
                closes++;
            }
            return CompletableFuture.completedStage(null);
        }
    }

    /**
     * Test fake drainable connection used by {@code StagingProviderBoundaryScenarios}, with {@code streams}, {@code
     * beginDrain} operations.
     */
    private static final class FakeDrainableConnection extends FakeConnection implements DrainableTransportConnection {
        private Duration armed;
        private boolean failDrain;
        private final IllegalStateException drainError = new IllegalStateException("Injected drain failure");
        private final FakeStream stream = new FakeStream();

        private FakeDrainableConnection(InetSocketAddress peer) {
            super(peer);
        }

        @Override
        public Optional<StreamManager> streams() {
            return Optional.of(new StreamManager() {
                @Override
                public CompletionStage<ReliableStream> openBidirectionalStream() {
                    return CompletableFuture.completedStage(stream);
                }

                @Override
                public CompletionStage<ReliableStream> openUnidirectionalStream() {
                    return CompletableFuture.failedStage(new UnsupportedOperationException());
                }

                @Override
                public void setListener(StreamAcceptorListener listener) {
                }
            });
        }

        @Override
        public void beginDrain(Duration maximumWait) {
            if (failDrain) {
                throw drainError;
            }
            if (armed == null) {
                armed = maximumWait;
            }
        }

        /**
         * Test fake stream used by {@code FakeDrainableConnection}, with {@code id}, {@code setListener}, {@code
         * write} operations.
         */
        private final class FakeStream implements ReliableStream {
            private StreamListener listener;
            private byte[] written;
            private boolean closed;

            @Override
            public StreamId id() {
                return new StreamId(1);
            }

            @Override
            public void setListener(StreamListener listener) {
                this.listener = listener;
            }

            @Override
            public CompletionStage<Void> write(ByteBuffer data) {
                written = new byte[data.remaining()];
                data.asReadOnlyBuffer().get(written);
                return CompletableFuture.completedStage(null);
            }

            @Override
            public CompletionStage<Void> closeAsync() {
                if (!closed) {
                    closed = true;
                    require(armed != null || failDrain, "Physical drain should be armed first");
                    FakeDrainableConnection.super.closeAsync();
                    listener.onClosed(null);
                }
                return CompletableFuture.completedStage(null);
            }
        }
    }
}

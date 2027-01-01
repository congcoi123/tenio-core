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

package example.tenio.canary;

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.DrainableTransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.api.TransportServer;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamAcceptorListener;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import com.tenio.core.transport.channel.StreamManager;
import com.tenio.core.transport.channel.TransportDrainDeadlineException;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A deliberately small, independent JDK-socket provider for loopback acceptance only.
 * It compiles against the transport SPI and JDK, never NIO provider or runtime classes.
 * It is not a production provider or a capacity benchmark.
 *
 * @since 2.0.0
 */
public final class ProbeProvider implements DrainableStreamTransportProvider {

    /**
     * Maximum configured canary stream chunk length.
     */
    private static final int MAX_CHUNK_BYTES = 8192;

    /**
     * Maximum permitted stream drain wait.
     */
    private static final long MAX_DRAIN_SECONDS = 5;

    /**
     * Socket read timeout milliseconds for this fixture.
     */
    private static final int SOCKET_READ_TIMEOUT_MILLISECONDS = 50;

    /**
     * Retry pause milliseconds for this fixture.
     */
    private static final int RETRY_PAUSE_MILLISECONDS = 10;

    private static final TransportCapabilities CAPABILITIES = new TransportCapabilities(
            true, false, true, false, false, false, false, 0, 1, 0);

    /** Creates the external provider without opening sockets. */
    public ProbeProvider() {
    }

    @Override
    public String id() {
        return "external-stream-probe";
    }

    @Override
    public TransportCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public TransportServer createServer(TransportServerConfig config) {
        if (!"127.0.0.1".equals(config.bindAddress()) || config.port() == 0
                || !config.options().keySet().equals(Set.of("receive-chunk"))) {
            throw new IllegalArgumentException("Probe requires exact loopback and its own option");
        }
        int chunk = Integer.parseInt(config.options().get("receive-chunk"));
        if (chunk < 1 || chunk > MAX_CHUNK_BYTES) {
            throw new IllegalArgumentException("Invalid receive chunk");
        }
        System.out.println("EXTERNAL_PROBE_RECEIVE_CHUNK=" + chunk);
        return new ProbeServer(config, chunk);
    }

    /**
     * Deliberately conflicting provider identity for the duplicate registration negative control.
     *
     * @since 2.0.0
     */
    public static final class Duplicate implements DrainableStreamTransportProvider {
        /** Creates the conflicting provider without opening any listener. */
        public Duplicate() {
        }

        @Override
        public String id() {
            return "external-stream-probe";
        }

        @Override
        public TransportCapabilities capabilities() {
            return CAPABILITIES;
        }

        @Override
        public TransportServer createServer(TransportServerConfig config) {
            throw new AssertionError("A duplicate provider must never start");
        }
    }

    /**
     * Owns only the accepting socket; the shared Core lifecycle retires accepted peers.
     */
    private static final class ProbeServer implements TransportServer {
        private final TransportServerConfig config;
        private final int chunk;
        private final CompletableFuture<Void> stopped;
        private volatile ServerSocket listenerSocket;
        private TransportListener listener;
        private boolean requestedStop;

        private ProbeServer(TransportServerConfig config, int chunk) {
            this.stopped = new CompletableFuture<>();
            this.config = config;
            this.chunk = chunk;
        }

        @Override
        public synchronized void setListener(TransportListener next) {
            if (listener != null || listenerSocket != null) {
                throw new IllegalStateException("Listener already installed");
            }
            listener = Objects.requireNonNull(next);
        }

        @Override
        public synchronized CompletionStage<Void> start() {
            if (requestedStop || listener == null || listenerSocket != null) {
                return CompletableFuture.failedFuture(new IllegalStateException("Invalid probe start"));
            }
            try {
                var socket = new ServerSocket();
                listenerSocket = socket;
                socket.bind(new InetSocketAddress(config.bindAddress(), config.port()));
                Thread.ofVirtual().name("external-probe-acceptor").start(this::accept);
                return CompletableFuture.completedFuture(null);
            } catch (IOException failure) {
                stop();
                stopped.complete(null);
                return CompletableFuture.failedFuture(failure);
            }
        }

        private void accept() {
            try {
                while (!listenerSocket.isClosed()) {
                    Socket socket = listenerSocket.accept();
                    try {
                        socket.setTcpNoDelay(true);
                        socket.setSoTimeout(SOCKET_READ_TIMEOUT_MILLISECONDS);
                        listener.onConnection(new Peer(socket, chunk));
                    } catch (RuntimeException | IOException failure) {
                        socket.close();
                        listener.onFailure(failure);
                    }
                }
            } catch (IOException failure) {
                if (!listenerSocket.isClosed()) {
                    listener.onFailure(failure);
                }
            } finally {
                stopped.complete(null);
            }
        }

        @Override
        public Optional<SocketAddress> localAddress() {
            var socket = listenerSocket;
            return socket != null && socket.isBound() && !socket.isClosed()
                    ? Optional.of(socket.getLocalSocketAddress()) : Optional.empty();
        }

        @Override
        public synchronized CompletionStage<Void> stop() {
            requestedStop = true;
            if (listenerSocket == null) {
                stopped.complete(null);
            } else {
                try {
                    listenerSocket.close();
                } catch (IOException failure) {
                    stopped.completeExceptionally(failure);
                }
            }
            return stopped.minimalCompletionStage();
        }
    }

    /** Single-stream physical peer with a bounded drain deadline and idempotent close. */
    private static final class Peer implements DrainableTransportConnection, StreamManager {
        private final ConnectionId id;
        private final Socket socket;
        private final int chunk;
        private final ProbeStream stream;
        private final AtomicBoolean draining;
        private final AtomicBoolean opened;
        private volatile boolean closed;
        private volatile Throwable cause;

        private Peer(Socket socket, int chunk) {
            this.id = new ConnectionId(UUID.randomUUID().toString());
            this.stream = new ProbeStream();
            this.draining = new AtomicBoolean();
            this.opened = new AtomicBoolean();
            this.socket = socket;
            this.chunk = chunk;
        }

        @Override
        public ConnectionId id() {
            return id;
        }

        @Override
        public TransportCapabilities capabilities() {
            return CAPABILITIES;
        }

        @Override
        public Optional<StreamManager> streams() {
            return Optional.of(this);
        }

        @Override
        public Optional<DatagramChannel> datagrams() {
            return Optional.empty();
        }

        @Override
        public Optional<SocketAddress> remoteAddress() {
            return Optional.of(socket.getRemoteSocketAddress());
        }

        @Override
        public CompletionStage<ReliableStream> openBidirectionalStream() {
            return opened.compareAndSet(false, true) && !closed
                    ? CompletableFuture.completedFuture(stream)
                    : CompletableFuture.failedFuture(new IllegalStateException("Only one stream"));
        }

        @Override
        public CompletionStage<ReliableStream> openUnidirectionalStream() {
            return CompletableFuture.failedFuture(new UnsupportedOperationException("Bidirectional only"));
        }

        @Override
        public void setListener(StreamAcceptorListener listener) {
            // TCP-like single stream has no independent remotely opened streams.
        }

        @Override
        public void beginDrain(Duration maximumWait) {
            if (maximumWait.isZero() || maximumWait.isNegative()
                    || maximumWait.compareTo(Duration.ofSeconds(MAX_DRAIN_SECONDS)) > 0) {
                throw new IllegalArgumentException("Invalid drain duration");
            }
            if (draining.compareAndSet(false, true) && !closed) {
                Thread.ofVirtual().name("external-probe-drain").start(() -> {
                    try {
                        Thread.sleep(maximumWait);
                        closeWith(new TransportDrainDeadlineException());
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        closeWith(interrupted);
                    }
                });
            }
        }

        @Override
        public CompletionStage<Void> closeAsync() {
            closeWith(null);
            return CompletableFuture.completedFuture(null);
        }

        private synchronized void closeWith(Throwable failure) {
            if (closed) {
                return;
            }
            cause = failure;
            closed = true;
            try {
                socket.close();
            } catch (IOException closeFailure) {
                if (cause == null) {
                    cause = closeFailure;
                }
            }
        }

        /** Delivers bounded read chunks and serializes local writes to the JDK socket. */
        private final class ProbeStream implements ReliableStream {
            private final AtomicBoolean listenerInstalled;
            private final Object writeLock;

            /** Creates the listener installation fence and write lock for the probe stream. */
            private ProbeStream() {
                this.listenerInstalled = new AtomicBoolean();
                this.writeLock = new Object();
            }

            @Override
            public StreamId id() {
                return new StreamId(0);
            }

            @Override
            public void setListener(StreamListener listener) {
                if (!listenerInstalled.compareAndSet(false, true)) {
                    throw new IllegalStateException("Stream listener already installed");
                }
                Thread.ofVirtual().name("external-probe-read").start(() -> read(listener));
            }

            private void read(StreamListener listener) {
                byte[] buffer = new byte[chunk];
                try {
                    while (!closed) {
                        if (draining.get()) {
                            Thread.sleep(RETRY_PAUSE_MILLISECONDS);
                            continue;
                        }
                        int count;
                        try {
                            count = socket.getInputStream().read(buffer);
                        } catch (SocketTimeoutException timeout) {
                            continue;
                        }
                        if (count < 0) {
                            closeWith(null);
                            break;
                        }
                        if (count > 0 && !draining.get()) {
                            listener.onData(ByteBuffer.wrap(buffer, 0, count).asReadOnlyBuffer());
                        }
                    }
                } catch (IOException | RuntimeException failure) {
                    closeWith(failure);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    closeWith(interrupted);
                } finally {
                    listener.onClosed(cause);
                }
            }

            @Override
            public CompletionStage<Void> write(ByteBuffer data) {
                synchronized (writeLock) {
                    if (closed) {
                        return CompletableFuture.failedFuture(new WriteAfterCloseException());
                    }
                    var copy = data.asReadOnlyBuffer();
                    byte[] bytes = new byte[copy.remaining()];
                    copy.get(bytes);
                    try {
                        socket.getOutputStream().write(bytes);
                        return CompletableFuture.completedFuture(null);
                    } catch (IOException failure) {
                        closeWith(failure);
                        return CompletableFuture.failedFuture(failure);
                    }
                }
            }

            @Override
            public CompletionStage<Void> closeAsync() {
                return Peer.this.closeAsync();
            }
        }
    }
}

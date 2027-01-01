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

import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.ProviderClientConnection;
import com.tenio.core.transport.api.MessageListenerProvider;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.MessageListener;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.channel.StreamManager;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SPI-only test provider for a bounded, length-delimited reliable message connection.
 * Its test wire envelope is intentionally different from WebSocket and from Core framing.
 *
 * @since 2.0.0
 */
public class ProbeMessageProvider implements MessageListenerProvider {

    /**
     * Minimum accepted message limit.
     */
    private static final int MIN_PAYLOAD_BYTES = 64;

    /**
     * Maximum accepted message limit.
     */
    private static final int MAX_PAYLOAD_BYTES = 8192;

    /**
     * Maximum simultaneously accepted canary peers.
     */
    private static final int MAX_PEERS = 16;

    /**
     * Maximum time to join a canary peer or acceptor.
     */
    private static final long SHUTDOWN_WAIT_SECONDS = 5;

    /** Creates the independent test provider. */
    public ProbeMessageProvider() {
    }

    @Override
    public String id() {
        return "external-message-probe";
    }

    @Override
    public void validate(TransportServerConfig config) {
        if (!config.options().keySet().equals(Set.of("message-ceiling"))) {
            throw new IllegalArgumentException("Expected message-ceiling");
        }
        int limit = Integer.parseInt(config.options().get("message-ceiling"));
        if (limit < MIN_PAYLOAD_BYTES || limit > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Invalid independent message-ceiling");
        }
    }

    @Override
    public BoundMessageListener bind(TransportServerConfig config, BoundMessageListener.Listener listener)
            throws IOException {
        validate(config);
        int limit = Integer.parseInt(config.options().get("message-ceiling"));
        System.out.println("EXTERNAL_MESSAGE_CEILING=" + limit);
        return new Endpoint(config, limit, listener, id());
    }

    /** Deliberately conflicting discovery registration used by the negative control. */
    public static final class Duplicate extends ProbeMessageProvider {
        /** Creates a second provider with the same ID. */
        public Duplicate() {
        }
    }

    /** Owns the listener and tracks every accepted test peer. */
    private static final class Endpoint implements BoundMessageListener {
        private final ServerSocket server;
        private final int limit;
        private final Listener listener;
        private final String provider;
        private final Map<Socket, Thread> peers;
        private volatile boolean closing;
        private Thread acceptor;

        private Endpoint(TransportServerConfig config, int limit, Listener listener, String provider)
                throws IOException {
            this.server = new ServerSocket();
            this.peers = new ConcurrentHashMap<>();
            this.limit = limit;
            this.listener = listener;
            this.provider = provider;
            try {
                server.bind(new InetSocketAddress(config.bindAddress(), config.port()));
            } catch (IOException failure) {
                server.close();
                throw failure;
            }
        }

        @Override public SocketAddress localAddress() {
            return server.getLocalSocketAddress();
        }

        @Override public synchronized void activate() {
            if (closing || acceptor != null) {
                throw new IllegalStateException("Message fixture is not inactive");
            }
            acceptor = Thread.startVirtualThread(this::accept);
        }

        private void accept() {
            try {
                while (!closing) {
                    Socket socket = server.accept();
                    synchronized (this) {
                        if (closing || peers.size() >= MAX_PEERS) {
                            socket.close();
                            continue;
                        }
                        var thread = Thread.ofVirtual().unstarted(() -> serve(socket));
                        peers.put(socket, thread);
                        thread.start();
                    }
                }
            } catch (IOException failure) {
                if (!closing) {
                    throw new IllegalStateException("External message accept failed", failure);
                }
            }
        }

        private void serve(Socket socket) {
            ClientConnection connection = new ProviderClientConnection(provider, new Peer(socket, limit));
            Throwable failure = null;
            boolean observed = false;
            try {
                var input = new DataInputStream(socket.getInputStream());
                while (!closing && !socket.isClosed()) {
                    int length = input.readInt();
                    if (length < 1 || length > limit) {
                        throw new IOException("Invalid test message length");
                    }
                    byte[] message = input.readNBytes(length);
                    if (message.length != length) {
                        throw new EOFException("Incomplete message");
                    }
                    observed = true;
                    listener.received(connection, message);
                }
            } catch (IOException | RuntimeException error) {
                failure = error;
            } finally {
                try {
                    if (observed) {
                        listener.closed(connection, false, failure);
                    }
                } finally {
                    connection.closeAsync();
                    peers.remove(socket);
                }
            }
        }

        @Override public void close() throws IOException {
            synchronized (this) {
                closing = true;
                server.close();
            }
            for (Socket socket : peers.keySet()) {
                socket.close();
            }
            try {
                if (acceptor != null && !acceptor.join(Duration.ofSeconds(SHUTDOWN_WAIT_SECONDS))) {
                    throw new IOException("External message acceptor did not retire");
                }
                for (Thread peer : peers.values()) {
                    if (!peer.join(Duration.ofSeconds(SHUTDOWN_WAIT_SECONDS))) {
                        throw new IOException("External message peer did not retire");
                    }
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            }
        }
    }

    /** A physical test connection exposing one reliable message channel. */
    private static final class Peer implements TransportConnection, ReliableMessageChannel {
        private final ConnectionId id;
        private final Socket socket;
        private final int limit;

        private Peer(Socket socket, int limit) {
            this.id = new ConnectionId(UUID.randomUUID().toString());
            this.socket = socket;
            this.limit = limit;
        }

        @Override public ConnectionId id() { return id; }
        @Override public TransportCapabilities capabilities() {
            return new TransportCapabilities(false, false, false, false, false, false, false, 0, 0, 0);
        }
        @Override public Optional<StreamManager> streams() { return Optional.empty(); }
        @Override public Optional<DatagramChannel> datagrams() { return Optional.empty(); }
        @Override public Optional<ReliableMessageChannel> messages() { return Optional.of(this); }
        @Override public Optional<SocketAddress> remoteAddress() {
            return Optional.ofNullable(socket.getRemoteSocketAddress());
        }
        @Override public void setListener(MessageListener listener) {
            throw new UnsupportedOperationException("The listener endpoint owns ingress");
        }
        @Override public boolean isWritable() { return !socket.isClosed(); }
        @Override public synchronized CompletionStage<Void> send(ByteBuffer message) {
            try {
                if (message.remaining() < 1 || message.remaining() > limit) {
                    throw new IOException("Invalid test outbound message length");
                }
                byte[] bytes = new byte[message.remaining()];
                message.asReadOnlyBuffer().get(bytes);
                var output = new DataOutputStream(socket.getOutputStream());
                output.writeInt(bytes.length);
                output.write(bytes);
                output.flush();
                return CompletableFuture.completedFuture(null);
            } catch (IOException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }
        @Override public CompletionStage<Void> closeAsync() {
            try {
                socket.close();
                return CompletableFuture.completedFuture(null);
            } catch (IOException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }
    }
}

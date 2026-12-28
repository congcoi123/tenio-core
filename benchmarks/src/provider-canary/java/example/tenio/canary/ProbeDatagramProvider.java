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

import com.tenio.core.transport.api.BoundDatagramListener;
import com.tenio.core.transport.api.DatagramListenerProvider;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.Selector;
import java.nio.channels.SelectionKey;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Independent test-only JDK datagram provider compiled exclusively against the SPI.
 *
 * @since 2.0.0
 */
public class ProbeDatagramProvider implements DatagramListenerProvider {

    /**
     * Maximum datagram payload permitted by this canary provider.
     */
    private static final int MAX_PAYLOAD_BYTES = 8192;

    /**
     * Maximum datagrams read per iteration.
     */
    private static final int RECEIVE_BATCH_LIMIT = 256;

    /**
     * Maximum time to join the canary worker.
     */
    private static final long SHUTDOWN_WAIT_SECONDS = 5;

    /** Creates a provider without allocating resources. */
    public ProbeDatagramProvider() {
    }

    @Override
    public String id() {
        return "external-datagram-probe";
    }

    @Override
    public void validate(TransportServerConfig config, int maxPayloadBytes) {
        if (!config.options().keySet().equals(Map.of("receive-ceiling", "").keySet())
                || ceiling(config) < maxPayloadBytes || ceiling(config) > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Invalid independent datagram receive-ceiling");
        }
    }

    @Override
    public BoundDatagramListener bind(TransportServerConfig config, int maxPayloadBytes,
            BoundDatagramListener.Listener listener) throws IOException {
        validate(config, maxPayloadBytes);
        var channel = DatagramChannel.open();
        Selector selector = null;
        try {
            channel.setOption(StandardSocketOptions.SO_REUSEADDR, false);
            channel.configureBlocking(false);
            channel.bind(new InetSocketAddress(config.bindAddress(), config.port()));
            selector = Selector.open();
            channel.register(selector, SelectionKey.OP_READ);
            System.out.println("EXTERNAL_DATAGRAM_RECEIVE_CEILING=" + ceiling(config));
            return new Endpoint(channel, selector, maxPayloadBytes, listener);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                channel.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            if (selector != null) {
                try {
                    selector.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    private static int ceiling(TransportServerConfig config) {
        return Integer.parseInt(config.options().get("receive-ceiling"));
    }

    /**
     * Deliberately conflicting external provider for the startup rejection check.
     *
     * @since 2.0.0
     */
    public static final class Duplicate extends ProbeDatagramProvider {
        /** Creates the duplicate provider. */
        public Duplicate() {
        }
    }

    /**
     * One bound endpoint with an independent receive worker and borrowed send route.
     *
     * @since 2.0.0
     */
    private static final class Endpoint implements BoundDatagramListener, DatagramSender {
        private final DatagramChannel channel;
        private final Selector selector;
        private final int limit;
        private final Listener listener;
        private final Thread worker;
        private volatile boolean closed;
        private boolean activated;

        private Endpoint(DatagramChannel channel, Selector selector, int limit, Listener listener) {
            this.channel = channel;
            this.selector = selector;
            this.limit = limit;
            this.listener = listener;
            worker = Thread.ofVirtual().unstarted(this::receive);
        }

        @Override
        public SocketAddress localAddress() throws IOException {
            return channel.getLocalAddress();
        }

        @Override
        public int channelCount() {
            return 1;
        }

        @Override
        public synchronized void activate() {
            if (closed || activated) {
                throw new IllegalStateException("Endpoint must be bound and inactive");
            }
            activated = true;
            worker.start();
        }

        private void receive() {
            ByteBuffer buffer = ByteBuffer.allocate(limit + 1);
            while (!closed) {
                try {
                    selector.select();
                    selector.selectedKeys().clear();
                    for (int count = 0; count < RECEIVE_BATCH_LIMIT && !closed; count++) {
                        buffer.clear();
                        var peer = channel.receive(buffer);
                        if (peer == null) {
                            break;
                        }
                        int bytes = buffer.position();
                        listener.received(bytes);
                        if (bytes > limit) {
                            listener.dropped();
                            continue;
                        }
                        buffer.flip();
                        var payload = new byte[bytes];
                        buffer.get(payload);
                        listener.packet(this, peer, payload);
                    }
                } catch (IOException | RuntimeException failure) {
                    if (!closed) {
                        listener.failed(failure);
                    }
                }
            }
        }

        @Override
        public boolean isAvailable() {
            return !closed && channel.isOpen();
        }

        @Override
        public int send(ByteBuffer payload, SocketAddress peer) throws IOException {
            if (!isAvailable() || !payload.hasRemaining() || payload.remaining() > MAX_PAYLOAD_BYTES) {
                return 0;
            }
            return channel.send(payload.asReadOnlyBuffer(), peer);
        }

        @Override
        public void close() throws IOException {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
            }
            try {
                channel.close();
            } finally {
                selector.close();
            }
            if (worker != Thread.currentThread() && worker.isAlive()) {
                try {
                    worker.join(TimeUnit.SECONDS.toMillis(SHUTDOWN_WAIT_SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Datagram probe shutdown interrupted", interrupted);
                }
                if (worker.isAlive()) {
                    throw new IOException("Datagram probe worker did not retire");
                }
            }
        }
    }
}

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

package com.tenio.core.transport.nio;

import com.tenio.core.transport.api.BoundDatagramListener;
import java.io.IOException;
import java.net.SocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Owns an independent configured UDP listener group and its bounded ingress workers.
 * Binding and activation are separate so runtime subscriptions can be ready before dispatch.
 * Application decoding and authenticated association remain outside the transport module.
 *
 * @since 2.0.0
 */
public final class NioDatagramServer implements BoundDatagramListener {
    /**
     * Requested send and receive socket buffer size in bytes.
     */
    private static final int BUFFER_BYTES = 1024 * 1024;
    /**
     * Maximum pending entries held by the bounded queue.
     */
    private static final int QUEUE_CAPACITY = 256;
    /**
     * Maximum datagram packets handled per I/O cycle.
     */
    private static final int MAX_PACKETS_PER_CYCLE = 256;
    /**
     * Maximum wait for datagram engine shutdown, in seconds.
     */
    private static final long STOP_TIMEOUT_SECONDS = 5;

    /** Receives transport observations and complete packets, without framework dependencies. */
    public interface Listener {
        /**
         * Accounts for a datagram observed by the reader, even if subsequently dropped.
         * @param bytes bytes observed in the receive buffer
         */
        void received(int bytes);

        /** Accounts for an oversized or capacity-rejected datagram. */
        void dropped();

        /**
         * Dispatches one owned byte array on the reader's separate dispatch worker.
         * @param channel bound channel that received the datagram; do not close it
         * @param remote observed UDP peer
         * @param bytes complete datagram
         */
        void packet(DatagramChannel channel, SocketAddress remote, byte[] bytes);

        /**
         * Reports a failed receive or dispatch without exposing packet contents.
         * @param failure observed exception
         */
        void failed(Exception failure);
    }

    private final List<DatagramChannel> channels;
    private final List<Reader> readers;
    private final Listener listener;
    private volatile boolean closed;
    private boolean started;

    private NioDatagramServer(List<DatagramChannel> channels, int readerCount,
            int channelsPerReader, int maxPayloadBytes, Listener listener) throws IOException {
        this.channels = channels;
        this.listener = listener;
        var allocated = new ArrayList<Reader>(readerCount);
        try {
            for (int index = 0; index < readerCount; index++) {
                int from = index * channelsPerReader;
                allocated.add(new Reader(channels.subList(from, from + channelsPerReader),
                        maxPayloadBytes, index));
            }
        } catch (IOException | RuntimeException | Error failure) {
            for (var reader : allocated) {
                try {
                    reader.selector.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
        readers = List.copyOf(allocated);
    }

    /**
     * Binds the exact configured endpoint and allocates selectors without starting workers.
     * @param address configured bind address
     * @param port configured UDP port
     * @param readerCount independent selectors
     * @param channelsPerReader assigned channels per selector
     * @param maxPayloadBytes maximum accepted datagram length
     * @param listener transport observer and dispatcher
     * @return bound but inactive server
     * @throws IOException if binding or selector registration fails
     */
    public static NioDatagramServer bind(String address, int port, int readerCount,
            int channelsPerReader, int maxPayloadBytes, Listener listener) throws IOException {
        Objects.requireNonNull(listener, "listener");
        if (maxPayloadBytes < 1 || maxPayloadBytes > LocalDatagramDelivery.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Invalid bounded UDP receive buffer");
        }
        int count = LocalDatagramDelivery.configuredChannelCount(readerCount, channelsPerReader);
        var channels = LocalDatagramDelivery.bindConfiguredGroup(address, port, count);
        try {
            return new NioDatagramServer(channels, readerCount, channelsPerReader,
                    maxPayloadBytes, listener);
        } catch (IOException | RuntimeException | Error failure) {
            for (var channel : channels) {
                try {
                    channel.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    @Override
    public SocketAddress localAddress() throws IOException {
        return channels.getFirst().getLocalAddress();
    }

    /** Starts the bounded receive and dispatch workers once. */
    public synchronized void activate() {
        if (closed || started) {
            throw new IllegalStateException("UDP server must be bound and inactive");
        }
        started = true;
        for (var reader : readers) {
            reader.dispatchThread.start();
            reader.readThread.start();
        }
    }

    /**
     * Reports how many physical bound channels this server owns.
     * @return number of configured channels
     */
    public int channelCount() {
        return channels.size();
    }

    /**
     * Closes every socket and selector and waits for worker shutdown within a shared deadline.
     * A callback initiating its own shutdown is not joined by itself.
     * @throws IOException if any resource cannot close or workers fail to terminate
     */
    @Override
    public void close() throws IOException {
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
        }
        IOException failure = null;
        for (var reader : readers) {
            reader.readThread.interrupt();
            reader.dispatchThread.interrupt();
            reader.queue.clear();
        }
        for (var channel : channels) {
            try {
                channel.close();
            } catch (IOException cause) {
                failure = accumulate(failure, cause);
            }
        }
        for (var reader : readers) {
            try {
                reader.selector.close();
            } catch (IOException cause) {
                failure = accumulate(failure, cause);
            }
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(STOP_TIMEOUT_SECONDS);
        try {
            for (var reader : readers) {
                await(reader.readThread, deadline);
                await(reader.dispatchThread, deadline);
            }
        } catch (IOException cause) {
            failure = accumulate(failure, cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            failure = accumulate(failure, new IOException("UDP shutdown interrupted", interrupted));
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static IOException accumulate(IOException previous, IOException cause) {
        if (previous == null) {
            return cause;
        }
        previous.addSuppressed(cause);
        return previous;
    }

    private static void await(Thread worker, long deadline) throws IOException, InterruptedException {
        if (worker == Thread.currentThread() || !worker.isAlive()) {
            return;
        }
        long remaining = deadline - System.nanoTime();
        if (remaining > 0) {
            worker.join(Duration.ofNanos(remaining));
        }
        if (worker.isAlive()) {
            throw new IOException("UDP worker failed to stop: " + worker.getName());
        }
    }

    /** Reader and dispatch queue assigned to a fixed subset of the bound socket group. */
    private final class Reader {
        private final Selector selector;
        private final ByteBuffer buffer;
        private final int maxPayloadBytes;
        private final ArrayBlockingQueue<Datagram> queue;
        private final Thread readThread;
        private final Thread dispatchThread;

        private Reader(List<DatagramChannel> assigned, int maxPayloadBytes, int index)
                throws IOException {
            this.queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
            this.maxPayloadBytes = maxPayloadBytes;
            buffer = ByteBuffer.allocateDirect(maxPayloadBytes + 1);
            selector = Selector.open();
            try {
                for (var channel : assigned) {
                    channel.setOption(StandardSocketOptions.SO_RCVBUF, BUFFER_BYTES);
                    channel.setOption(StandardSocketOptions.SO_SNDBUF, BUFFER_BYTES);
                    channel.register(selector, SelectionKey.OP_READ);
                }
            } catch (IOException | RuntimeException | Error failure) {
                try {
                    selector.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
            readThread = Thread.ofVirtual().name("nio-udp-reader-" + index).unstarted(this::read);
            dispatchThread = Thread.ofVirtual().name("nio-udp-dispatch-" + index)
                    .unstarted(this::dispatch);
        }

        private void read() {
            while (!closed && !Thread.currentThread().isInterrupted()) {
                try {
                    selector.select();
                    var iterator = selector.selectedKeys().iterator();
                    while (!closed && iterator.hasNext()) {
                        var key = iterator.next();
                        iterator.remove();
                        if (key.isValid() && key.isReadable()) {
                            receive((DatagramChannel) key.channel());
                        }
                    }
                } catch (IOException | RuntimeException failure) {
                    if (!closed) {
                        listener.failed(failure);
                    }
                }
            }
        }

        private void receive(DatagramChannel channel) throws IOException {
            for (int index = 0; index < MAX_PACKETS_PER_CYCLE && !closed; index++) {
                buffer.clear();
                var remote = channel.receive(buffer);
                if (remote == null) {
                    return;
                }
                int bytes = buffer.position();
                listener.received(bytes);
                if (bytes > maxPayloadBytes) {
                    listener.dropped();
                    continue;
                }
                buffer.flip();
                byte[] payload = new byte[bytes];
                buffer.get(payload);
                if (!queue.offer(new Datagram(channel, remote, payload))) {
                    listener.dropped();
                }
            }
        }

        private void dispatch() {
            while (!closed && !Thread.currentThread().isInterrupted()) {
                try {
                    var packet = queue.take();
                    if (!closed) {
                        listener.packet(packet.channel(), packet.remote(), packet.bytes());
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (RuntimeException failure) {
                    if (!closed) {
                        listener.failed(failure);
                    }
                }
            }
        }
    }

    /** One complete datagram and its observed source, owned by a bounded dispatch queue. */
    private record Datagram(DatagramChannel channel, SocketAddress remote, byte[] bytes) { }
}

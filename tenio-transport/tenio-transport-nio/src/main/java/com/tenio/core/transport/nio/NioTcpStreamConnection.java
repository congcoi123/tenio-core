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

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.DrainableTransportConnection;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamAcceptorListener;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import com.tenio.core.transport.channel.StreamManager;
import com.tenio.core.transport.channel.TransportDrainDeadlineException;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Opt-in single-stream TCP transport. The I/O worker owns reads, writes and socket
 * shutdown. The connection has no dependency on legacy decoding or game connections.
 *
 * @since 2.0.0
 */
final class NioTcpStreamConnection implements DrainableTransportConnection {

    /**
     * Maximum permitted connection drain deadline.
     */
    private static final long MAX_DRAIN_SECONDS = 5;

    private static final AtomicLong IDS = new AtomicLong();
    private static final TransportCapabilities CAPABILITIES = new TransportCapabilities(
            true, false, true, false, false, false, false, 0, 1, 0);
    /**
     * Size of a stream read buffer in bytes.
     */
    private static final int READ_BYTES = 8192;
    /**
     * Maximum pending stream output bytes.
     */
    private static final int WRITE_BYTES = 256 * 1024;
    /**
     * Maximum pending stream output writes.
     */
    private static final int WRITE_COUNT = 128;
    /**
     * Default stream drain deadline in nanoseconds.
     */
    private static final long DEFAULT_DRAIN_NANOS = TimeUnit.SECONDS.toNanos(5);

    private final ConnectionId id;
    private final SocketChannel channel;
    private final Selector selector;
    private final SelectionKey key;
    private final SocketAddress peer;
    private final long drainNanos;
    private final Deque<Pending> pending;
    private final CompletableFuture<Void> closed;
    private final CompletionStage<Void> closeView;
    private final ReliableStream stream;
    private final StreamManager streams;
    private StreamListener listener;
    private int pendingBytes;
    private boolean closing;
    private long deadline;
    private boolean stagedDraining;
    private long stagedDrainDeadline;
    private boolean terminal;
    private Throwable terminalCause;
    private Throwable abortCause;

    NioTcpStreamConnection(SocketChannel channel) throws IOException {
        this(channel, DEFAULT_DRAIN_NANOS);
    }

    NioTcpStreamConnection(SocketChannel channel, long drainNanos) throws IOException {
        this.id = new ConnectionId("nio-tcp-stream-" + IDS.incrementAndGet());
        this.pending = new ArrayDeque<>();
        this.closed = new CompletableFuture<>();
        this.closeView = closed.minimalCompletionStage();
        this.stream = new SocketStream();
        this.streams = new SingleStreamManager();
        this.channel = Objects.requireNonNull(channel, "channel");
        if (drainNanos <= 0 || drainNanos > DEFAULT_DRAIN_NANOS) {
            throw new IllegalArgumentException("Invalid close drain timeout");
        }
        this.drainNanos = drainNanos;
        peer = channel.getRemoteAddress();
        channel.configureBlocking(false);
        selector = Selector.open();
        try {
            key = channel.register(selector, 0);
            Thread.ofVirtual().name("tenio-nio-tcp-stream").start(this::run);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                selector.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    static TransportCapabilities byteStreamCapabilities() {
        return CAPABILITIES;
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
        return Optional.of(streams);
    }
    @Override
    public Optional<DatagramChannel> datagrams() {
        return Optional.empty();
    }
    @Override
    public Optional<SocketAddress> remoteAddress() {
        return Optional.ofNullable(peer);
    }

    @Override
    public CompletionStage<Void> closeAsync() {
        synchronized (this) {
            beginClose();
        }
        selector.wakeup();
        return closeView;
    }

    @Override
    public void beginDrain(Duration maximumWait) {
        Objects.requireNonNull(maximumWait, "maximumWait");
        if (maximumWait.isZero() || maximumWait.isNegative()
                || maximumWait.compareTo(Duration.ofSeconds(MAX_DRAIN_SECONDS)) > 0) {
            throw new IllegalArgumentException("Invalid transport drain duration");
        }
        long maximumNanos = maximumWait.toNanos();
        synchronized (this) {
            if (!terminal && !stagedDraining) {
                stagedDraining = true;
                stagedDrainDeadline = System.nanoTime() + maximumNanos;
            }
        }
        selector.wakeup();
    }

    void abort(Throwable cause) {
        synchronized (this) {
            if (!terminal && abortCause == null) {
                abortCause = Objects.requireNonNull(cause, "cause");
                beginClose();
            }
        }
        selector.wakeup();
    }

    private void beginClose() {
        if (!closing && !terminal) {
            closing = true;
            deadline = System.nanoTime() + drainNanos;
        }
    }

    private synchronized CompletionStage<Void> queue(ByteBuffer source) {
        Objects.requireNonNull(source, "source");
        if (closing || terminal) {
            Throwable failure = terminalCause != null ? terminalCause : abortCause;
            return CompletableFuture.failedStage(
                    failure != null ? failure : new WriteAfterCloseException());
        }
        int length = source.remaining();
        if (length == 0) {
            return CompletableFuture.completedStage(null);
        }
        if (pending.size() >= WRITE_COUNT || length > WRITE_BYTES - pendingBytes) {
            return CompletableFuture.failedStage(new IOException("TCP stream write queue is full"));
        }
        ByteBuffer copy = ByteBuffer.allocate(length);
        copy.put(source.asReadOnlyBuffer()).flip();
        CompletableFuture<Void> result = new CompletableFuture<>();
        pending.addLast(new Pending(copy, length, result));
        pendingBytes += length;
        selector.wakeup();
        return result.minimalCompletionStage();
    }

    private void install(StreamListener next) {
        Objects.requireNonNull(next, "listener");
        Throwable cause;
        synchronized (this) {
            if (listener != null && !terminal) {
                throw new IllegalStateException("TCP stream already has a listener");
            }
            if (!terminal) {
                listener = next;
                selector.wakeup();
                return;
            }
            cause = terminalCause;
        }
        next.onClosed(cause);
    }

    private void run() {
        Throwable failure = null;
        ByteBuffer inbound = ByteBuffer.allocate(READ_BYTES);
        try {
            while (true) {
                int interests;
                long waitMillis = 0;
                synchronized (this) {
                    if (abortCause != null) {
                        failure = abortCause;
                        break;
                    }
                    if (closing && pending.isEmpty()) {
                        break;
                    }
                    if (closing || stagedDraining) {
                        long now = System.nanoTime();
                        long normalRemaining = closing ? deadline - now : Long.MAX_VALUE;
                        long stagedRemaining = stagedDraining ? stagedDrainDeadline - now : Long.MAX_VALUE;
                        if (stagedRemaining <= 0 && stagedRemaining <= normalRemaining) {
                            throw new TransportDrainDeadlineException();
                        }
                        if (normalRemaining <= 0) {
                            throw new IOException("TCP stream did not drain before close deadline");
                        }
                        long remaining = Math.min(stagedRemaining, normalRemaining);
                        waitMillis = Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining));
                    }
                    interests = (listener != null && !closing && !stagedDraining ? SelectionKey.OP_READ : 0)
                            | (pending.isEmpty() ? 0 : SelectionKey.OP_WRITE);
                }
                key.interestOps(interests);
                int ready = waitMillis == 0 ? selector.select() : selector.select(waitMillis);
                selector.selectedKeys().clear();
                if (ready != 0 && key.isValid()) {
                    if (key.isReadable()) {
                        readOnce(inbound);
                    }
                    if (key.isValid() && key.isWritable()) {
                        writeOnce();
                    }
                }
                if (!key.isValid()) {
                    throw new EOFException("TCP stream registration ended");
                }
            }
        } catch (IOException | RuntimeException | Error issue) {
            failure = issue;
        } finally {
            finish(failure);
        }
    }

    private void readOnce(ByteBuffer inbound) throws IOException {
        StreamListener receiving;
        synchronized (this) {
            receiving = closing || stagedDraining ? null : listener;
        }
        if (receiving == null) {
            return;
        }
        inbound.clear();
        int count = channel.read(inbound);
        if (count < 0) {
            synchronized (this) {
                beginClose();
            }
        } else if (count > 0) {
            inbound.flip();
            receiving.onData(inbound.asReadOnlyBuffer());
        }
    }

    private void writeOnce() throws IOException {
        Pending item;
        synchronized (this) {
            item = abortCause == null ? pending.peekFirst() : null;
        }
        if (item == null) {
            return;
        }
        channel.write(item.data());
        if (!item.data().hasRemaining()) {
            synchronized (this) {
                pending.removeFirst();
                pendingBytes -= item.size();
            }
            item.result().complete(null);
        }
    }

    private void finish(Throwable failure) {
        List<Pending> rejected;
        StreamListener receiving;
        synchronized (this) {
            closing = true;
            if (failure == null) {
                failure = abortCause;
            }
        }
        failure = closeResource(channel, failure);
        failure = closeResource(selector, failure);
        synchronized (this) {
            terminal = true;
            terminalCause = failure;
            rejected = new ArrayList<>(pending);
            pending.clear();
            pendingBytes = 0;
            receiving = listener;
        }
        if (!rejected.isEmpty()) {
            Throwable writeFailure = failure == null
                    ? new EOFException("TCP stream ended before all writes completed") : failure;
            for (Pending item : rejected) {
                item.result().completeExceptionally(writeFailure);
            }
        }
        if (failure == null) {
            closed.complete(null);
        } else {
            closed.completeExceptionally(failure);
        }
        if (receiving != null) {
            receiving.onClosed(failure);
        }
    }

    private static Throwable closeResource(Closeable resource, Throwable failure) {
        try {
            resource.close();
        } catch (IOException | RuntimeException closeFailure) {
            if (failure == null) {
                return closeFailure;
            }
            if (failure != closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
        return failure;
    }

    /**
     * Adapts the connection-owned ordered socket stream to the reliable stream contract.
     */
    private final class SocketStream implements ReliableStream {
        @Override
        public StreamId id() {
            return new StreamId(0);
        }
        @Override
        public void setListener(StreamListener next) {
            install(next);
        }
        @Override
        public CompletionStage<Void> write(ByteBuffer data) {
            return queue(data);
        }
        @Override
        public CompletionStage<Void> closeAsync() {
            return NioTcpStreamConnection.this.closeAsync();
        }
    }

    /**
     * Exposes the one bidirectional stream supported by this TCP connection.
     */
    private final class SingleStreamManager implements StreamManager {
        @Override
        public CompletionStage<ReliableStream> openBidirectionalStream() {
            synchronized (NioTcpStreamConnection.this) {
                if (closing || terminal) {
                    return CompletableFuture.failedStage(new IllegalStateException("TCP stream is closing"));
                }
                return CompletableFuture.completedStage(stream);
            }
        }

        @Override
        public CompletionStage<ReliableStream> openUnidirectionalStream() {
            return CompletableFuture.failedStage(
                    new UnsupportedOperationException("Plain TCP has no independent streams"));
        }

        @Override
        public void setListener(StreamAcceptorListener acceptor) {
            // Plain TCP already supplies the single connection stream; it cannot start another.
            Objects.requireNonNull(acceptor, "listener");
        }
    }

    /**
     * Holds a copied pending write, its byte count and local completion stage.
     */
    private record Pending(ByteBuffer data, int size, CompletableFuture<Void> result) { }
}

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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Single-stream TCP connection. The listener-owned reactor owns socket I/O while
 * this connection owns its bounded output queue, serial callback lane and lifecycle.
 * No per-connection selector or idle transport thread is created.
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
    private final NioTcpStreamReactor reactor;
    private final SocketAddress peer;
    private final long drainNanos;
    private final Deque<Pending> pending;
    private final CompletableFuture<Void> closed;
    private final CompletionStage<Void> closeView;
    private final ReliableStream stream;
    private final StreamManager streams;
    private final AtomicBoolean updateQueued;
    private final ByteBuffer inbound;
    private final Consumer<Runnable> callbackLauncher;
    private SelectionKey key;
    private StreamListener listener;
    private int pendingBytes;
    private boolean closing;
    private long deadline;
    private boolean stagedDraining;
    private long stagedDrainDeadline;
    private boolean terminal;
    private Throwable terminalCause;
    private Throwable abortCause;
    private boolean callbackRunning;
    private boolean terminalNotificationScheduled;
    private boolean preferWrite;
    private List<Pending> rejectedWrites;
    private Pending failedCompletion;

    /**
     * Creates and registers a stream on the listener's shared reactor.
     *
     * @param channel accepted socket
     * @param reactor owning shared selector
     * @throws IOException if the channel cannot be registered
     */
    NioTcpStreamConnection(SocketChannel channel, NioTcpStreamReactor reactor) throws IOException {
        this(channel, reactor, DEFAULT_DRAIN_NANOS);
    }

    /**
     * Creates a stream with a specified bounded drain duration.
     *
     * @param channel accepted socket
     * @param reactor owning shared selector
     * @param drainNanos maximum write drain duration
     * @throws IOException if the channel cannot be registered
     */
    NioTcpStreamConnection(SocketChannel channel, NioTcpStreamReactor reactor, long drainNanos)
            throws IOException {
        this(channel, reactor, drainNanos,
                task -> Thread.ofVirtual().name("tenio-nio-tcp-callback").start(task));
    }

    /**
     * Creates a stream using an injectable callback launcher for deterministic launch-failure verification.
     *
     * @param channel accepted socket
     * @param reactor owning shared selector
     * @param drainNanos maximum write drain duration
     * @param callbackLauncher asynchronous callback launcher
     * @throws IOException if the channel cannot be registered
     */
    NioTcpStreamConnection(SocketChannel channel, NioTcpStreamReactor reactor, long drainNanos,
            Consumer<Runnable> callbackLauncher) throws IOException {
        this.id = new ConnectionId("nio-tcp-stream-" + IDS.incrementAndGet());
        this.pending = new ArrayDeque<>();
        this.closed = new CompletableFuture<>();
        this.closeView = closed.minimalCompletionStage();
        this.stream = new SocketStream();
        this.streams = new SingleStreamManager();
        this.channel = Objects.requireNonNull(channel, "channel");
        this.reactor = Objects.requireNonNull(reactor, "reactor");
        this.updateQueued = new AtomicBoolean();
        this.inbound = ByteBuffer.allocate(READ_BYTES);
        this.callbackLauncher = Objects.requireNonNull(callbackLauncher, "callbackLauncher");
        this.rejectedWrites = List.of();
        if (drainNanos <= 0 || drainNanos > DEFAULT_DRAIN_NANOS) {
            throw new IllegalArgumentException("Invalid close drain timeout");
        }
        this.drainNanos = drainNanos;
        peer = channel.getRemoteAddress();
        channel.configureBlocking(false);
        reactor.register(this);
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
        reactor.request(this);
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
        reactor.request(this);
    }

    void abort(Throwable cause) {
        synchronized (this) {
            if (!terminal && abortCause == null) {
                abortCause = Objects.requireNonNull(cause, "cause");
                beginClose();
            }
        }
        reactor.request(this);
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
        reactor.request(this);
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
                reactor.request(this);
                return;
            }
            cause = terminalCause;
        }
        next.onClosed(cause);
    }

    /**
     * Claims the single coalesced state-update token.
     *
     * @return true if no update was already queued
     */
    boolean markUpdate() {
        return updateQueued.compareAndSet(false, true);
    }

    /**
     * Releases a queued update before the reactor refreshes socket state.
     */
    void clearUpdate() {
        updateQueued.set(false);
    }

    /**
     * Reports the earliest active drain deadline using monotonic time.
     *
     * @return next deadline or the reactor's sentinel
     */
    synchronized long nextDeadline() {
        if (terminal || (!closing && !stagedDraining)) {
            return NioTcpStreamReactor.NO_DEADLINE;
        }
        if (stagedDraining && (!closing || stagedDrainDeadline - deadline <= 0)) {
            return stagedDrainDeadline;
        }
        return deadline;
    }

    /**
     * Registers or refreshes the connection's interest set on the reactor only.
     * Physical deadlines are observed even while a callback is blocked.
     *
     * @param selector shared selector
     * @param now monotonic observation timestamp
     * @throws IOException if the socket registration fails
     */
    void refresh(Selector selector, long now) throws IOException {
        Throwable failure = null;
        synchronized (this) {
            if (terminal) {
                return;
            }
            if (abortCause != null) {
                failure = abortCause;
            } else if (closing && pending.isEmpty()) {
                // All admitted socket writes completed locally.
            } else if (stagedDraining && stagedDrainDeadline - now <= 0
                    && (!closing || stagedDrainDeadline - deadline <= 0)) {
                failure = new TransportDrainDeadlineException();
            } else if (closing && deadline - now <= 0) {
                failure = new IOException("TCP stream did not drain before close deadline");
            } else {
                int interests = callbackRunning ? 0
                        : (listener != null && !closing && !stagedDraining
                            ? SelectionKey.OP_READ : 0)
                            | (pending.isEmpty() ? 0 : SelectionKey.OP_WRITE);
                if (key == null) {
                    key = channel.register(selector, interests, this);
                } else if (key.isValid()) {
                    if (key.interestOps() != interests) {
                        key.interestOps(interests);
                    }
                } else {
                    throw new EOFException("TCP stream registration ended");
                }
                return;
            }
        }
        finish(failure);
    }

    /**
     * Performs one nonblocking socket operation for this selected connection.
     * Alternates read and write preference when both are ready.
     *
     * @param selected readiness notification
     * @throws IOException if the socket operation fails
     */
    void ready(SelectionKey selected) throws IOException {
        boolean writable = selected.isWritable();
        boolean readable = selected.isReadable();
        boolean writeFirst = preferWrite;
        preferWrite = !preferWrite;
        if (writable && (writeFirst || !readable)) {
            writeOnce();
        } else if (readable) {
            readOnce();
        }
    }

    private void readOnce() throws IOException {
        StreamListener receiving;
        synchronized (this) {
            receiving = closing || stagedDraining || callbackRunning ? null : listener;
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
            // The read-only view is valid until the serial callback returns. No
            // other read can use this buffer while that callback owns it.
            dispatch(() -> receiving.onData(inbound.asReadOnlyBuffer()));
        }
    }

    private void writeOnce() throws IOException {
        Pending item;
        synchronized (this) {
            item = abortCause == null && !callbackRunning ? pending.peekFirst() : null;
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
            // Dependent completion actions may execute synchronously; never invoke
            // them from the shared selector thread.
            try {
                dispatch(() -> item.result().complete(null));
            } catch (RuntimeException | Error failure) {
                // The bytes have already been written. Retain only the completion for terminal failure,
                // never return the buffer to the pending write queue or send it again.
                synchronized (this) {
                    failedCompletion = item;
                    beginClose();
                }
                throw failure;
            }
        }
    }

    /**
     * Runs exactly one callback at a time for the connection on a virtual task.
     * While it runs, the reactor temporarily removes both socket interests.
     *
     * @param callback read or local-write completion callback
     */
    private void dispatch(Runnable callback) {
        synchronized (this) {
            if (callbackRunning) {
                throw new IllegalStateException("TCP callback already running");
            }
            callbackRunning = true;
        }
        try {
            callbackLauncher.accept(() -> {
                try {
                    callback.run();
                } catch (RuntimeException | Error failure) {
                    abort(failure);
                } finally {
                    callbackFinished();
                }
            });
        } catch (RuntimeException | Error failure) {
            synchronized (this) {
                callbackRunning = false;
            }
            throw failure;
        }
    }

    /**
     * Releases the callback lane and wakes the reactor, or publishes a deferred
     * terminal notification after the in-progress callback ends.
     */
    private void callbackFinished() {
        boolean closedNow;
        synchronized (this) {
            callbackRunning = false;
            closedNow = terminal;
        }
        if (closedNow) {
            scheduleTerminal();
        } else {
            reactor.request(this);
        }
    }

    /**
     * Retires the physical socket on the reactor, then publishes completions
     * outside it once any in-progress callback has finished.
     *
     * @param failure terminal cause, null for orderly closure
     */
    void finish(Throwable failure) {
        synchronized (this) {
            if (terminal) {
                return;
            }
            closing = true;
            if (failure == null) {
                failure = abortCause;
            }
        }
        if (key != null) {
            key.cancel();
        }
        try {
            channel.close();
        } catch (IOException | RuntimeException closeFailure) {
            if (failure == null) {
                failure = closeFailure;
            } else if (failure != closeFailure) {
                failure.addSuppressed(closeFailure);
            }
        }
        synchronized (this) {
            if (failure == null) {
                failure = abortCause;
            }
            terminal = true;
            terminalCause = failure;
            rejectedWrites = new ArrayList<>(pending);
            if (failedCompletion != null) {
                rejectedWrites.addFirst(failedCompletion);
                failedCompletion = null;
            }
            pending.clear();
            pendingBytes = 0;
        }
        reactor.detach(this);
        scheduleTerminal();
    }

    /**
     * Schedules terminal callbacks once, after the serial callback lane drains.
     */
    private void scheduleTerminal() {
        synchronized (this) {
            if (!terminal || callbackRunning || terminalNotificationScheduled) {
                return;
            }
            terminalNotificationScheduled = true;
        }
        try {
            Thread.ofVirtual().name("tenio-nio-tcp-terminal").start(this::notifyTerminal);
        } catch (RuntimeException | Error failure) {
            // Escalate a task-launch failure in the close outcome rather than
            // silently abandoning the futures when the JVM cannot start a task.
            synchronized (this) {
                if (terminalCause == null) {
                    terminalCause = failure;
                } else if (terminalCause != failure) {
                    terminalCause.addSuppressed(failure);
                }
            }
            notifyTerminal();
        }
    }

    /**
     * Completes every pending write and close notification outside selector I/O.
     */
    private void notifyTerminal() {
        List<Pending> rejected;
        StreamListener receiving;
        Throwable failure;
        synchronized (this) {
            rejected = rejectedWrites;
            rejectedWrites = List.of();
            receiving = listener;
            failure = terminalCause;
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

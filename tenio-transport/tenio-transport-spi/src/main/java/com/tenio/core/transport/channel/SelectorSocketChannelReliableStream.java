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

package com.tenio.core.transport.channel;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Non-blocking SocketChannel-backed reliable stream.
 *
 * <p>The selector owner must call {@link #onWritable()} for OP_WRITE readiness and may
 * forward bytes from its existing OP_READ path using {@link #onData(ByteBuffer)}.
 * This adapter deliberately does not own a selector thread or replace the legacy writer.</p>
 *
 * @since 2.0.0
 */
public final class SelectorSocketChannelReliableStream implements ReliableStream {
    private final StreamId id;
    private final SocketChannel channel;
    private final SelectionKey selectionKey;
    private final Selector selector;
    private final Queue<PendingWrite> pendingWrites = new ArrayDeque<>();
    private StreamListener listener;
    private boolean closing;
    private boolean closed;
    private Throwable closeCause;
    private CompletableFuture<Void> closeResult;

    /**
     * Adapts a nonblocking socket and its exact selector registration to a reliable stream.
     *
     * @param id stream or connection identifier
     * @param channel underlying accepted socket channel
     * @param selectionKey selector key belonging to the supplied socket
     * @param selector owner selector for writable notifications
     */
    public SelectorSocketChannelReliableStream(StreamId id, SocketChannel channel,
            SelectionKey selectionKey, Selector selector) {
        this.id = Objects.requireNonNull(id, "id");
        this.channel = Objects.requireNonNull(channel, "channel");
        this.selectionKey = Objects.requireNonNull(selectionKey, "selectionKey");
        this.selector = Objects.requireNonNull(selector, "selector");
        if (channel.isBlocking()) {
            throw new IllegalArgumentException("SocketChannel must be configured non-blocking");
        }
        if (selectionKey.channel() != channel) {
            throw new IllegalArgumentException("SelectionKey must belong to the supplied channel");
        }
    }

    SocketChannel channel() {
        return channel;
    }

    @Override
    public StreamId id() {
        return id;
    }

    @Override
    public synchronized void setListener(StreamListener listener) {
        this.listener = Objects.requireNonNull(listener, "listener");
        if (closed) {
            listener.onClosed(closeCause);
        }
    }

    @Override
    public synchronized CompletionStage<Void> write(ByteBuffer data) {
        Objects.requireNonNull(data, "data");
        if (closing || closed) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Socket stream is closing or closed"));
        }
        ByteBuffer copy = ByteBuffer.allocate(data.remaining());
        copy.put(data.asReadOnlyBuffer()).flip();
        CompletableFuture<Void> result = new CompletableFuture<>();
        if (!copy.hasRemaining()) {
            result.complete(null);
            return result;
        }
        pendingWrites.add(new PendingWrite(copy, result));
        drainWrites();
        return result;
    }

    /** Called by the owning selector when this channel is writable. */
    public synchronized void onWritable() {
        if (!closed && closeCause == null) {
            drainWrites();
        }
    }

    /**
     * Forwards bytes read by the owning selector's existing OP_READ path.
     *
     * @param data received bytes delivered to the stream listener
     */
    public synchronized void onData(ByteBuffer data) {
        if (!closed && closeCause == null && listener != null && data.hasRemaining()) {
            listener.onData(data.asReadOnlyBuffer());
        }
    }

    @Override
    public synchronized CompletionStage<Void> closeAsync() {
        if (closeResult != null) {
            return closeResult;
        }
        closing = true;
        closeResult = new CompletableFuture<>();
        if (closed) {
            completeCloseResult();
        } else if (closeCause == null) {
            if (pendingWrites.isEmpty()) {
                finishClose(null);
            } else {
                updateWriteInterest(true);
            }
        }
        return closeResult;
    }

    private void drainWrites() {
        try {
            while (!pendingWrites.isEmpty()) {
                PendingWrite pending = pendingWrites.peek();
                channel.write(pending.data());
                if (pending.data().hasRemaining()) {
                    updateWriteInterest(true);
                    return;
                }
                pendingWrites.remove();
                pending.completion().complete(null);
                if (closed || closeCause != null) {
                    return;
                }
            }
            updateWriteInterest(false);
            if (closing) {
                finishClose(null);
            }
        } catch (IOException | RuntimeException exception) {
            failStream(exception);
        }
    }

    private void updateWriteInterest(boolean enabled) {
        if (!selectionKey.isValid()) {
            failStream(new IOException("Socket selection key is no longer valid"));
            return;
        }
        try {
            int operations = selectionKey.interestOps();
            int updated = enabled ? operations | SelectionKey.OP_WRITE
                    : operations & ~SelectionKey.OP_WRITE;
            if (updated != operations) {
                selectionKey.interestOps(updated);
                selector.wakeup();
            }
        } catch (RuntimeException exception) {
            failStream(exception);
        }
    }

    private void failStream(Throwable cause) {
        if (closed || closeCause != null) {
            return;
        }
        // Completion callbacks may run inline and reenter this stream.
        closing = true;
        closeCause = cause;
        while (!pendingWrites.isEmpty()) {
            pendingWrites.remove().completion().completeExceptionally(cause);
        }
        finishClose(cause);
    }

    private void finishClose(Throwable cause) {
        if (closed) {
            return;
        }
        closed = true;
        closeCause = cause;
        try {
            channel.close();
        } catch (IOException closeException) {
            if (closeCause == null) {
                closeCause = closeException;
            } else if (closeCause != closeException) {
                closeCause.addSuppressed(closeException);
            }
        }
        // A close completion callback can register a listener and receive the event immediately.
        StreamListener listenerAtClose = listener;
        completeCloseResult();
        if (listenerAtClose != null) {
            listenerAtClose.onClosed(closeCause);
        }
    }

    private void completeCloseResult() {
        if (closeResult != null) {
            if (closeCause == null) {
                closeResult.complete(null);
            } else {
                closeResult.completeExceptionally(closeCause);
            }
        }
    }

    /**
     * Retains the outstanding byte buffer and completion for a partial nonblocking write.
     */
    private record PendingWrite(ByteBuffer data, CompletableFuture<Void> completion) {
    }
}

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
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.StreamManager;
import java.io.IOException;
import java.net.SocketAddress;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Transport-neutral lifecycle adapter for one legacy NIO TCP socket.
 *
 * @since 2.0.0
 */
public final class NioTcpTransportConnection implements TransportConnection {
    private static final AtomicLong IDS = new AtomicLong();
    // TCP is reliable, but this particular binding exposes lifecycle only.
    private static final TransportCapabilities CAPABILITIES =
            new TransportCapabilities(false, false, false, false, false, false, false, 0, 0, 0);

    private final ConnectionId id;
    private final SocketChannel channel;
    private final SelectionKey selectionKey;
    private final AtomicReference<CompletionStage<Void>> closeStage;

    /**
     * Creates the metadata-only connection adapter for the accepted socket.
     *
     * @param channel underlying accepted socket channel
     * @param selectionKey selector key belonging to the supplied socket
     */
    public NioTcpTransportConnection(SocketChannel channel, SelectionKey selectionKey) {
        this.id = new ConnectionId("nio-tcp-" + IDS.incrementAndGet());
        this.closeStage = new AtomicReference<>();
        this.channel = Objects.requireNonNull(channel, "channel");
        if (selectionKey != null && selectionKey.channel() != channel) {
            throw new IllegalArgumentException("SelectionKey must belong to the supplied channel");
        }
        this.selectionKey = selectionKey;
    }

    @Override
    public ConnectionId id() {
        return id;
    }
    @Override
    public TransportCapabilities capabilities() {
        return lifecycleCapabilities();
    }

    static TransportCapabilities lifecycleCapabilities() {
        return CAPABILITIES;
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
        try {
            return Optional.ofNullable(channel.getRemoteAddress());
        } catch (IOException ignored) {
            return Optional.empty();
        }
    }

    @Override
    public CompletionStage<Void> closeAsync() {
        CompletionStage<Void> existing = closeStage.get();
        if (existing != null) {
            return existing;
        }
        CompletableFuture<Void> result = new CompletableFuture<>();
        CompletionStage<Void> observation = result.minimalCompletionStage();
        if (!closeStage.compareAndSet(null, observation)) {
            return closeStage.get();
        }

        Throwable failure = null;
        if (selectionKey != null) {
            try {
                selectionKey.cancel();
            } catch (RuntimeException cancellationFailure) {
                failure = cancellationFailure;
            }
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
        if (failure == null) {
            result.complete(null);
        } else {
            result.completeExceptionally(failure);
        }
        return observation;
    }
}

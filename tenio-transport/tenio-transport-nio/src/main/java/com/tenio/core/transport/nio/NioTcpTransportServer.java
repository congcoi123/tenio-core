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

import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.api.TransportServer;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * A single-use selector-driven TCP acceptor. One worker owns the listening socket
 * and selector; a second provider-owned selector multiplexes all accepted sockets.
 * The listener owns an accepted connection after its callback returns normally;
 * stopping the acceptor does not close handed-off sockets.
 * Callbacks run on the acceptor worker and must not wait for that worker to stop.
 *
 * @since 2.0.0
 */
public final class NioTcpTransportServer implements TransportServer {

    private final TransportServerConfig config;
    private final int backlog;
    private final int acceptorBuffer;
    private final int readerBuffer;
    private final int writerBuffer;
    private final CompletableFuture<Void> started;
    private final CompletableFuture<Void> stopped;
    private final CompletionStage<Void> startView;
    private final CompletionStage<Void> stopView;
    private TransportListener listener;
    private Selector acceptSelector;
    private InetSocketAddress localAddress;
    private boolean startRequested;
    private boolean stopRequested;
    private boolean terminated;
    private Throwable reactorFailure;

    NioTcpTransportServer(TransportServerConfig config) {
        this.started = new CompletableFuture<>();
        this.stopped = new CompletableFuture<>();
        this.startView = started.minimalCompletionStage();
        this.stopView = stopped.minimalCompletionStage();
        this.config = config;
        this.backlog = parseBacklog(config);
        acceptorBuffer = positiveOption(config, "acceptor-buffer-size");
        readerBuffer = positiveOption(config, "reader-buffer-size");
        writerBuffer = positiveOption(config, "writer-buffer-size");
    }

    @Override
    public synchronized void setListener(TransportListener listener) {
        if (startRequested || stopRequested || terminated) {
            throw new IllegalStateException("Listener cannot change after startup or shutdown");
        }
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    /**
     * Returns the bound address while the listener is available.
     *
     * @return the actual local socket address, including any OS-selected port
     */
    @Override
    public synchronized Optional<InetSocketAddress> localAddress() {
        return Optional.ofNullable(localAddress);
    }

    @Override
    public CompletionStage<Void> start() {
        TransportListener selected;
        synchronized (this) {
            if (stopRequested || terminated) {
                return CompletableFuture.failedStage(
                        new IllegalStateException("TCP acceptor cannot restart after shutdown"));
            }
            if (startRequested) {
                return startView;
            }
            if (listener == null) {
                return CompletableFuture.failedStage(
                        new IllegalStateException("Install a listener before starting the TCP acceptor"));
            }
            startRequested = true;
            selected = listener;
        }
        try {
            Thread.ofPlatform().daemon().name("tenio-nio-tcp-accept").start(() -> serve(selected));
        } catch (RuntimeException | Error failure) {
            terminate(selected, false, failure);
        }
        return startView;
    }

    @Override
    public CompletionStage<Void> stop() {
        Selector selector;
        boolean neverStarted;
        synchronized (this) {
            if (stopRequested || terminated) {
                return stopView;
            }
            stopRequested = true;
            localAddress = null;
            selector = acceptSelector;
            neverStarted = !startRequested;
        }
        if (selector != null) {
            selector.wakeup();
        }
        if (neverStarted) {
            terminate(null, false, null);
        }
        return stopView;
    }

    private void serve(TransportListener selected) {
        boolean ready = false;
        Throwable failure = null;
        NioTcpStreamReactor reactor = null;
        var bind = new InetSocketAddress(config.bindAddress(), config.port());
        if (bind.isUnresolved()) {
            terminate(selected, false, new IllegalArgumentException("Unresolved NIO TCP bind address"));
            return;
        }
        var family = bind.getAddress() instanceof Inet6Address ? StandardProtocolFamily.INET6
                : StandardProtocolFamily.INET;
        try (Selector selector = Selector.open();
                ServerSocketChannel server = ServerSocketChannel.open(family)) {
            synchronized (this) {
                if (stopRequested) {
                    return;
                }
                acceptSelector = selector;
            }
            server.configureBlocking(false);
            if (acceptorBuffer > 0) {
                server.setOption(StandardSocketOptions.SO_RCVBUF, acceptorBuffer);
            }
            server.bind(bind, backlog);
            server.register(selector, SelectionKey.OP_ACCEPT);
            reactor = new NioTcpStreamReactor(this::reactorFailed);
            InetSocketAddress bound = (InetSocketAddress) server.getLocalAddress();
            synchronized (this) {
                if (stopRequested) {
                    return;
                }
                localAddress = bound;
                ready = true;
            }
            started.complete(null);

            while (!stopping()) {
                int selectedCount = selector.select();
                selector.selectedKeys().clear();
                if (selectedCount != 0 && !stopping()) {
                    handOff(server.accept(), selected, reactor);
                }
            }
        } catch (IOException | RuntimeException | Error error) {
            failure = error;
        } finally {
            if (reactor != null) {
                reactor.retire();
            }
            terminate(selected, ready, failure);
        }
    }

    private void handOff(SocketChannel candidate, TransportListener selected,
                         NioTcpStreamReactor reactor) throws IOException {
        if (candidate == null) {
            return;
        }
        NioTcpStreamConnection connection = null;
        try {
            if (stopping()) {
                candidate.close();
                return;
            }
            if (readerBuffer > 0) {
                candidate.setOption(StandardSocketOptions.SO_RCVBUF, readerBuffer);
            }
            if (writerBuffer > 0) {
                candidate.setOption(StandardSocketOptions.SO_SNDBUF, writerBuffer);
            }
            connection = new NioTcpStreamConnection(candidate, reactor);
            selected.onConnection(connection);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                if (connection != null) {
                    connection.abort(failure);
                } else {
                    candidate.close();
                }
            } catch (IOException closeFailure) {
                if (failure != closeFailure) {
                    failure.addSuppressed(closeFailure);
                }
            }
            throw failure;
        }
    }

    /**
     * Stops admission and wakes the acceptor after a fatal data-plane failure.
     *
     * @param cause reactor failure
     */
    private void reactorFailed(Throwable cause) {
        Selector selector;
        synchronized (this) {
            if (terminated) {
                return;
            }
            reactorFailure = cause;
            stopRequested = true;
            localAddress = null;
            selector = acceptSelector;
        }
        if (selector != null) {
            selector.wakeup();
        }
    }

    private synchronized boolean stopping() {
        return stopRequested;
    }

    private void terminate(TransportListener selected, boolean ready, Throwable failure) {
        synchronized (this) {
            terminated = true;
            acceptSelector = null;
            localAddress = null;
            if (failure == null) {
                failure = reactorFailure;
            } else if (reactorFailure != null && failure != reactorFailure) {
                failure.addSuppressed(reactorFailure);
            }
        }
        if (!ready) {
            started.completeExceptionally(failure == null
                    ? new CancellationException("TCP acceptor stopped before readiness") : failure);
            // A startup failure is reported by start(); its resources are already closed.
            stopped.complete(null);
            return;
        }
        if (failure == null) {
            stopped.complete(null);
        } else {
            try {
                selected.onFailure(failure);
            } catch (RuntimeException | Error callbackFailure) {
                if (failure != callbackFailure) {
                    failure.addSuppressed(callbackFailure);
                }
            } finally {
                stopped.completeExceptionally(failure);
            }
        }
    }

    private static int parseBacklog(TransportServerConfig config) {
        for (String name : config.options().keySet()) {
            if (!Set.of("backlog", "acceptor-buffer-size", "reader-buffer-size",
                    "writer-buffer-size").contains(name)) {
                throw new IllegalArgumentException("Unsupported NIO TCP option: " + name);
            }
        }
        return positiveOption(config, "backlog");
    }

    private static int positiveOption(TransportServerConfig config, String name) {
        String raw = config.options().get(name);
        if (raw == null) {
            return 0;
        }
        var rule = new NioTcpConfigurationSchema().options().get(name);
        if (rule != null) {
            return Integer.parseInt(rule.normalize(raw));
        }
        try {
            int value = Integer.parseInt(raw);
            if (value > 0) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // Report the same validation message for all invalid values.
        }
        throw new IllegalArgumentException("NIO TCP " + name + " must be a positive integer");
    }
}

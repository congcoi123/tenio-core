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

package com.tenio.core.transport.netty;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.util.concurrent.DefaultThreadFactory;
import io.netty.util.concurrent.Future;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Owns Netty listener sockets and event loops independently of game runtime services.
 *
 * @since 2.0.0
 */
public final class NettyWebSocketServer {

    /**
     * Requested WebSocket server socket accept backlog.
     */
    private static final int ACCEPT_BACKLOG = 5;

    /**
     * Graceful event loop termination timeout in seconds.
     */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 10;

    private ServerBootstrap bootstrap;
    private EventLoopGroup webSocketAcceptors;
    private EventLoopGroup webSocketWorkers;
    private final List<Channel> serverWebSockets;

    /** Creates an unbound server resource owner. */
    public NettyWebSocketServer() {
        this.serverWebSockets = new ArrayList<>();
    }

    /**
     * Configures the listener without binding a port. The owner serializes lifecycle calls.
     *
     * @param acceptors number of accepting threads
     * @param workers number of processing threads
     * @param senderBufferSize socket send buffer
     * @param receiverBufferSize socket receive buffer
     * @param initializer application-provided Netty pipeline
     */
    public void prepare(int acceptors, int workers, int senderBufferSize,
                        int receiverBufferSize, ChannelHandler initializer) {
        var factory = new DefaultThreadFactory("websocket", true, Thread.NORM_PRIORITY);
        webSocketAcceptors = new NioEventLoopGroup(acceptors, factory);
        webSocketWorkers = new NioEventLoopGroup(workers, factory);
        bootstrap = new ServerBootstrap();
        bootstrap.group(webSocketAcceptors, webSocketWorkers).channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, ACCEPT_BACKLOG)
                .childOption(ChannelOption.SO_SNDBUF, senderBufferSize)
                .childOption(ChannelOption.SO_RCVBUF, receiverBufferSize)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childHandler(initializer);
    }

    /**
     * Binds the listener once.
     *
     * @param address configured bind address
     * @param port configured port
     * @throws InterruptedException if binding is interrupted
     */
    public void bind(String address, int port) throws InterruptedException {
        if (serverWebSockets.isEmpty()) {
            var binding = bootstrap.bind(address, port);
            serverWebSockets.add(binding.channel());
            binding.sync();
        }
    }

    /**
     * Binds a server socket with accepting disabled until explicit activation.
     * @param address configured bind address
     * @param port configured port
     * @throws InterruptedException if binding is interrupted
     */
    public void bindInactive(String address, int port) throws InterruptedException {
        bootstrap.option(ChannelOption.AUTO_READ, false);
        bind(address, port);
    }

    /** Enables acceptance on the bound listener. */
    public void activate() {
        for (Channel socket : serverWebSockets) {
            socket.config().setAutoRead(true);
        }
    }

    /**
     * Reports the bound address.
     * @return bound address, or null before binding
     */
    public SocketAddress localAddress() {
        return serverWebSockets.isEmpty() ? null : serverWebSockets.getFirst().localAddress();
    }

    /** Stops acceptance before child connections are retired. */
    public void stopAccepting() {
        if (!stopAccepting(shutdownDeadline())) {
            throw new IllegalStateException("WebSocket listener close exceeded its deadline");
        }
    }

    boolean stopAccepting(long deadline) {
        boolean stopped = true;
        for (Channel socket : serverWebSockets) {
            stopped &= await(socket.close(), deadline);
        }
        serverWebSockets.clear();
        return stopped;
    }

    /**
     * Reports whether this resource owner has bound a listener.
     *
     * @return whether the listener has already bound a socket
     */
    public boolean isBound() {
        return !serverWebSockets.isEmpty();
    }

    /** Closes listener sockets and both event-loop groups. */
    public void shutdown() {
        long deadline = shutdownDeadline();
        boolean listenerStopped = stopAccepting(deadline);
        boolean groupsStopped = shutdownGroups(deadline);
        if (!listenerStopped || !groupsStopped) {
            throw new IllegalStateException("WebSocket shutdown exceeded its deadline");
        }
    }

    boolean shutdownGroups(long deadline) {
        var acceptors = initiateShutdown(webSocketAcceptors, deadline);
        var workers = initiateShutdown(webSocketWorkers, deadline);
        boolean acceptorsStopped = await(acceptors, deadline);
        return await(workers, deadline) && acceptorsStopped;
    }

    private static Future<?> initiateShutdown(EventLoopGroup group, long deadline) {
        return group == null ? null : group.shutdownGracefully(0, remaining(deadline), TimeUnit.NANOSECONDS);
    }

    static long shutdownDeadline() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(SHUTDOWN_TIMEOUT_SECONDS);
    }

    static boolean await(Future<?> operation, long deadline) {
        return operation == null || operation.awaitUninterruptibly(remaining(deadline), TimeUnit.NANOSECONDS)
                && operation.isSuccess();
    }

    private static long remaining(long deadline) {
        return Math.max(0, deadline - System.nanoTime());
    }
}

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

import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.MessageListenerProvider;
import com.tenio.core.transport.configuration.TransportServerConfig;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
import io.netty.handler.codec.http.websocketx.WebSocketServerHandshakerFactory;
import io.netty.handler.ssl.SslHandler;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ImmediateEventExecutor;
import java.io.IOException;
import java.net.SocketAddress;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;

/**
 * WebSocket implementation of the reliable message listener SPI. Handshake, TLS,
 * control frames, fragmentation and physical closure remain within this provider.
 *
 * @since 2.0.0
 */
public final class NettyMessageListenerProvider implements MessageListenerProvider {


    /** Identifier of the registered message listener provider. */
    private static final String PROVIDER_ID = "netty-websocket";

    /**
     * WebSocket close status for an unsupported data type.
     */
    private static final int UNSUPPORTED_DATA_CLOSE_CODE = 1003;

    /**
     * WebSocket close status for a protocol violation.
     */
    private static final int PROTOCOL_ERROR_CLOSE_CODE = 1002;

    /**
     * Maximum HTTP handshake aggregation size in bytes.
     */
    private static final int MAX_HTTP = 16 * 1024;
    /**
     * Maximum WebSocket frame length in bytes.
     */
    private static final int MAX_FRAME = 64 * 1024;
    /**
     * Maximum complete WebSocket message length in bytes.
     */
    private static final int MAX_MESSAGE = 1024 * 1024;

    /**
     * Required byte length of a decoded WebSocket handshake key.
     */
    private static final int WEBSOCKET_KEY_BYTES = 16;

    /** Service-loader constructor. */
    public NettyMessageListenerProvider() {
    }

    /** Owns the pre-admission deadlines on one channel's event loop. */
    private static final class Negotiation {
        private final SocketChannel channel;
        private final int firstMessageSeconds;
        private ScheduledFuture<?> timer;
        private long deadline;
        private boolean upgraded;

        private Negotiation(SocketChannel channel, int handshakeSeconds, int firstMessageSeconds) {
            this.channel = channel;
            this.firstMessageSeconds = firstMessageSeconds;
            arm(handshakeSeconds);
            channel.closeFuture().addListener(ignored -> cancel());
        }

        private void arm(int seconds) {
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
            timer = channel.eventLoop().schedule(() -> channel.close(), seconds, TimeUnit.SECONDS);
        }

        private void cancel() {
            if (timer != null) {
                timer.cancel(false);
                timer = null;
            }
        }

        private boolean prospective() {
            if (timer == null || !channel.isActive() || System.nanoTime() - deadline >= 0) {
                channel.close();
                return false;
            }
            return true;
        }

        private void upgraded() {
            if (prospective()) {
                cancel();
                upgraded = true;
                arm(firstMessageSeconds);
            }
        }

        private boolean firstMessage() {
            if (!prospective() || !upgraded) {
                channel.close();
                return false;
            }
            cancel();
            return true;
        }
    }

    @Override
    public String id() {
        return PROVIDER_ID;
    }

    @Override
    public void validate(TransportServerConfig config) {
        var options = new WebSocketConfigurationSchema().options();
        if (!options.keySet().equals(config.options().keySet())) {
            throw new IllegalArgumentException("Expected normalized message provider options: " + options.keySet());
        }
        options.forEach((key, rule) -> {
            String raw = config.options().get(key);
            if (!rule.normalize(raw).equals(raw)) {
                throw new IllegalArgumentException("Expected canonical message provider option: " + key);
            }
        });
    }

    @Override
    public BoundMessageListener bind(TransportServerConfig config, BoundMessageListener.Listener listener)
            throws IOException {
        validate(config);
        Objects.requireNonNull(listener, "listener");
        var options = config.options();
        int physicalLimit = Integer.parseInt(options.get(WebSocketConfigurationSchema.MAX_CONNECTIONS));
        int handshakeSeconds = Integer.parseInt(options.get(WebSocketConfigurationSchema.HANDSHAKE_TIMEOUT));
        int firstMessageSeconds = Integer.parseInt(options.get(WebSocketConfigurationSchema.FIRST_MESSAGE_TIMEOUT));
        var endpoint = new Endpoint(physicalLimit);
        try {

            SSLContext tls = Boolean.parseBoolean(options.get("ssl"))
                    ? new WebSocketSslContext().getServerContext() : null;
            endpoint.server.prepare(Integer.parseInt(options.get("producer-workers")),
                    Integer.parseInt(options.get("consumer-workers")),
                    Integer.parseInt(options.get("sender-buffer-size")),
                    Integer.parseInt(options.get("receiver-buffer-size")),
                    new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel channel) {
                            if (!endpoint.reserve(channel)) {
                                channel.close();
                                return;
                            }
                            var negotiation = new Negotiation(channel, handshakeSeconds, firstMessageSeconds);
                            var pipeline = channel.pipeline();
                            if (tls != null) {
                                var engine = tls.createSSLEngine();
                                engine.setUseClientMode(false);
                                pipeline.addLast("ssl", new SslHandler(engine));
                            }

                            pipeline.addLast("httpServerCodec", new HttpServerCodec());
                            pipeline.addLast("http-aggregator", new HttpObjectAggregator(MAX_HTTP));
                            pipeline.addLast("frame-aggregator", new WebSocketFrameAggregator(MAX_MESSAGE));
                            pipeline.addLast("http-handshake", new Handshake(listener, negotiation));
                        }
                    });
            endpoint.server.bindInactive(config.bindAddress(), config.port());
            return endpoint;
        } catch (InterruptedException failure) {
            closeFailedBind(endpoint, failure);
            Thread.currentThread().interrupt();
            throw new IOException("Message listener binding interrupted", failure);
        } catch (RuntimeException | Error failure) {
            closeFailedBind(endpoint, failure);
            throw failure;
        }
    }

    private static void closeFailedBind(Endpoint endpoint, Throwable failure) {
        try {
            endpoint.close();
        } catch (RuntimeException | Error cleanup) {
            if (cleanup != failure) {
                failure.addSuppressed(cleanup);
            }
        }
    }

    /** Owns the listener and every accepted child until shutdown. */
    private static final class Endpoint implements BoundMessageListener {
        private final NettyWebSocketServer server;
        private final ChannelGroup children;
        private boolean closed;

        /** Initializes the listener server and tracks accepted child connections. */
        private final int maximumChildren;
        private int physicalChildren;

        private Endpoint(int maximumChildren) {
            this.server = new NettyWebSocketServer();
            this.children = new DefaultChannelGroup(ImmediateEventExecutor.INSTANCE, true);
            this.maximumChildren = maximumChildren;
        }

        private synchronized boolean reserve(SocketChannel channel) {
            if (closed || physicalChildren >= maximumChildren) {
                return false;
            }
            physicalChildren++;
            channel.closeFuture().addListener(ignored -> release());
            children.add(channel);
            return true;
        }

        private synchronized void release() {
            physicalChildren--;
        }

        @Override
        public SocketAddress localAddress() {
            return server.localAddress();
        }

        @Override
        public synchronized void activate() {
            if (closed) {
                throw new IllegalStateException("Message listener is closed");
            }
            server.activate();
        }

        @Override
        public void close() {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
            }
            long deadline = NettyWebSocketServer.shutdownDeadline();
            boolean stopped;
            boolean groupsStopped;
            try {
                stopped = server.stopAccepting(deadline);
                stopped = NettyWebSocketServer.await(children.close(), deadline) && stopped;
            } finally {
                groupsStopped = server.shutdownGroups(deadline);
            }
            if (!stopped || !groupsStopped) {
                throw new IllegalStateException("WebSocket listener shutdown did not finish within its deadline");
            }
        }
    }

    /** Validates the HTTP upgrade before replacing itself with a binary-message handler. */
    private static final class Handshake extends ChannelInboundHandlerAdapter {
        private final BoundMessageListener.Listener listener;

        private final Negotiation negotiation;

        private Handshake(BoundMessageListener.Listener listener, Negotiation negotiation) {
            this.negotiation = negotiation;
            this.listener = listener;
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object raw) {
            try {
                if (!(raw instanceof HttpRequest request)) {
                    return;
                }
                var headers = request.headers();
                boolean valid = request.decoderResult().isSuccess()
                        && request.method().equals(HttpMethod.GET)
                        && request.protocolVersion().equals(HttpVersion.HTTP_1_1)
                        && headers.containsValue(HttpHeaderNames.CONNECTION, HttpHeaderValues.UPGRADE, true)
                        && headers.contains(HttpHeaderNames.UPGRADE, HttpHeaderValues.WEBSOCKET, true)
                        && headers.contains(HttpHeaderNames.HOST)
                        && validKey(headers.get(HttpHeaderNames.SEC_WEBSOCKET_KEY));
                if (!valid) {
                    context.writeAndFlush(new DefaultFullHttpResponse(HttpVersion.HTTP_1_1,
                            HttpResponseStatus.BAD_REQUEST)).addListener(ChannelFutureListener.CLOSE);
                    return;
                }
                String scheme = context.pipeline().get(SslHandler.class) == null ? "ws://" : "wss://";
                var factory = new WebSocketServerHandshakerFactory(
                        scheme + headers.get(HttpHeaderNames.HOST) + request.uri(), null, false, MAX_FRAME);
                var handshake = factory.newHandshaker(request);
                if (handshake == null) {
                    WebSocketServerHandshakerFactory.sendUnsupportedVersionResponse(context.channel())
                            .addListener(ChannelFutureListener.CLOSE);
                    return;
                }
                context.pipeline().replace(this, "handler", new Frames(listener, negotiation));
                handshake.handshake(context.channel(), request).addListener(future -> {
                    if (!future.isSuccess()) {
                        context.close();
                    } else {
                        negotiation.upgraded();
                    }
                });
            } finally {
                ReferenceCountUtil.release(raw);
            }
        }

        private boolean validKey(String key) {
            try {
                return key != null && Base64.getDecoder().decode(key).length == WEBSOCKET_KEY_BYTES;
            } catch (IllegalArgumentException invalid) {
                return false;
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext context, Throwable failure) {
            context.close();
        }
    }

    /** Processes complete binary messages after the provider's frame aggregator. */
    private static final class Frames extends ChannelInboundHandlerAdapter {
        private final BoundMessageListener.Listener listener;
        private ClientConnection connection;
        private boolean orderly;
        private Throwable cause;

        private final Negotiation negotiation;
        private boolean pongPending;

        private Frames(BoundMessageListener.Listener listener, Negotiation negotiation) {
            this.negotiation = negotiation;
            this.listener = listener;
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object raw) {
            try {
                if (orderly) {
                    return;
                }
                if (raw instanceof PingWebSocketFrame ping) {
                    if (pongPending || !context.channel().isWritable()) {
                        context.close();
                        return;
                    }
                    pongPending = true;
                    context.writeAndFlush(new PongWebSocketFrame(ping.content().retain())).addListener(result -> {
                        pongPending = false;
                        if (!result.isSuccess()) {
                            context.close();
                        }
                    });
                } else if (raw instanceof CloseWebSocketFrame close) {
                    orderly = true;
                    context.writeAndFlush(close.retain()).addListener(ChannelFutureListener.CLOSE);
                } else if (raw instanceof TextWebSocketFrame) {
                    context.writeAndFlush(new CloseWebSocketFrame(UNSUPPORTED_DATA_CLOSE_CODE, "Binary TenIO messages required"))
                            .addListener(ChannelFutureListener.CLOSE);
                } else if (raw instanceof BinaryWebSocketFrame frame && !orderly) {
                    var buffer = frame.content();
                    if (buffer.readableBytes() == 0) {
                        context.writeAndFlush(new CloseWebSocketFrame(PROTOCOL_ERROR_CLOSE_CODE, "Empty TenIO packet"))
                                .addListener(ChannelFutureListener.CLOSE);
                        return;
                    }
                    if (connection == null) {
                        if (!negotiation.firstMessage()) {
                            return;
                        }
                        connection = new ClientConnection(PROVIDER_ID,
                                new NettyWebSocketTransportConnection(context.channel()));
                    }
                    byte[] message = new byte[buffer.readableBytes()];
                    buffer.getBytes(buffer.readerIndex(), message);
                    listener.received(connection, message);
                }
            } finally {
                ReferenceCountUtil.release(raw);
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext context) {
            var retired = connection;
            connection = null;
            if (retired != null) {
                try {
                    listener.closed(retired, orderly, cause);
                } finally {
                    retired.closeAsync();
                }
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext context, Throwable failure) {
            cause = failure;
            context.close();
        }
    }
}

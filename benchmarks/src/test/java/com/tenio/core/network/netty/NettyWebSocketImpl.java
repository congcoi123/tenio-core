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

package com.tenio.core.network.netty;

import java.util.function.Function;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ServiceRuntimeException;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.netty.websocket.NettyWsInitializer;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.netty.WebSocketSslContext;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.netty.NettyWebSocketServer;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;

import java.io.IOException;

/**
 * The implementation for the Netty's websockets services.
 */
public final class NettyWebSocketImpl extends AbstractManager implements NettyWebSocket {

    private static final int DEFAULT_SENDER_BUFFER_SIZE = 1024;
    private static final int DEFAULT_RECEIVER_BUFFER_SIZE = 1024;
    private static final int DEFAULT_PRODUCER_WORKER_SIZE = 2;
    private static final int DEFAULT_CONSUMER_WORKER_SIZE = Runtime.getRuntime().availableProcessors() * 2;

    private final Object lifecycleLock;
    private String serverAddress = "0.0.0.0";
    private final NettyWebSocketServer listener = new NettyWebSocketServer();

    private int senderBufferSize;
    private int receiverBufferSize;
    private int producerWorkerSize;
    private int consumerWorkerSize;

    private ConnectionFilter connectionFilter;
    private HistoricalWebSocketConnections connectionManager;
    private Function<Connection, Channel> channelLookup = connection -> null;
    private BinaryPacketEncoder binaryPacketEncoder;
    private BinaryPacketDecoder binaryPacketDecoder;
    private NetworkReaderStatistic networkReaderStatistic;
    private NetworkWriterStatistic networkWriterStatistic;
    private SocketConfiguration socketConfiguration;
    private boolean usingSsl;

    private boolean initialized;
    private boolean started;

    private NettyWebSocketImpl(EventManager eventManager) {
        super(eventManager);

        senderBufferSize = DEFAULT_SENDER_BUFFER_SIZE;
        receiverBufferSize = DEFAULT_RECEIVER_BUFFER_SIZE;
        producerWorkerSize = DEFAULT_PRODUCER_WORKER_SIZE;
        consumerWorkerSize = DEFAULT_CONSUMER_WORKER_SIZE;

        lifecycleLock = new Object();
        initialized = false;
        started = false;
    }

    /**
     * Creates a new instance of WebSocket engine.
     *
     * @param eventManager the instance of {@link EventManager}
     * @return a new instance of {@link NettyWebSocket}
     */
    public static NettyWebSocket newInstance(EventManager eventManager) {
        return new NettyWebSocketImpl(eventManager);
    }

    private void attemptToStart() throws InterruptedException {
        if (isInfoEnabled()) {
            info("START ENGINE", buildgen(getName(), " (", producerWorkerSize + consumerWorkerSize, ")"));
        }

        WebSocketSslContext sslContext = null;
        if (usingSsl) {
            sslContext = new WebSocketSslContext();
        }

        listener.prepare(producerWorkerSize, consumerWorkerSize, senderBufferSize, receiverBufferSize,
                NettyWsInitializer.newInstance(eventManager, connectionManager, connectionFilter,
                        binaryPacketDecoder, networkReaderStatistic, sslContext, usingSsl));
    }

    private void attemptToShutdown() {
        listener.shutdown();

        if (isInfoEnabled()) {
            info("STOPPED ENGINE", buildgen(getName(), " (", producerWorkerSize + consumerWorkerSize, ")"));
        }
    }

    @Override
    public void initialize() {
        synchronized (lifecycleLock) {
            initialized = true;
        }
    }

    @Override
    public void start() {
        synchronized (lifecycleLock) {
            if (!initialized || started) {
                return;
            }
            try {
                attemptToStart();
                started = true;
            } catch (InterruptedException exception) {
                attemptToShutdown();
                Thread.currentThread().interrupt();
                throw new ServiceRuntimeException(exception.getMessage());
            } catch (RuntimeException exception) {
                attemptToShutdown();
                throw exception;
            }
        }
    }

    @Override
    public void shutdown() {
        synchronized (lifecycleLock) {
            if (!initialized) {
                return;
            }
            attemptToShutdown();
            started = false;
            initialized = false;
        }
    }

    @Override
    public void activate() {
        synchronized (lifecycleLock) {
            if (!initialized || !started) {
                return;
            }

            if (listener.isBound()) {
                return;
            }
            try {
                listener.bind(serverAddress, socketConfiguration.port());
                if (isInfoEnabled()) {
                    info("WEB SOCKET", buildgen("Started at address: ", serverAddress,
                            ", port: ", socketConfiguration.port()));
                }
            } catch (InterruptedException exception) {
                attemptToShutdown();
                started = false;
                Thread.currentThread().interrupt();
                throw new RuntimeException(exception);
            } catch (Exception exception) {
                attemptToShutdown();
                started = false;
                throw new IllegalStateException("Unable to bind WebSocket listener", exception);
            }
        }
    }

    @Override
    public String getName() {
        return "netty-websocket";
    }

    @Override
    public void setName(String name) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int getMaximumStartingTimeInMilliseconds() {
        return 0;
    }

    @Override
    public boolean isActivated() {
        throw new UnsupportedOperationException();
    }

    @Override
    public void setServerAddress(String serverAddress) {
        this.serverAddress = serverAddress;
    }

    @Override
    public void setSenderBufferSize(int bufferSize) {
        senderBufferSize = bufferSize;
    }

    @Override
    public void setReceiverBufferSize(int bufferSize) {
        receiverBufferSize = bufferSize;
    }

    @Override
    public void setProducerWorkerSize(int workerSize) {
        producerWorkerSize = workerSize;
    }

    @Override
    public void setConsumerWorkerSize(int workerSize) {
        consumerWorkerSize = workerSize;
    }

    @Override
    public void setConnectionFilter(ConnectionFilter connectionFilter) {
        this.connectionFilter = connectionFilter;
    }

    @Override
    public void setPacketEncoder(BinaryPacketEncoder packetEncoder) {
        this.binaryPacketEncoder = packetEncoder;
    }

    @Override
    public void setPacketDecoder(BinaryPacketDecoder packetDecoder) {
        this.binaryPacketDecoder = packetDecoder;
    }

    @Override
    public void setConnectionManager(HistoricalWebSocketConnections connectionManager) {
        this.connectionManager = connectionManager;
    }

    @Override
    public void setNetworkReaderStatistic(NetworkReaderStatistic networkReaderStatistic) {
        this.networkReaderStatistic = networkReaderStatistic;
    }

    @Override
    public void setNetworkWriterStatistic(NetworkWriterStatistic networkWriterStatistic) {
        this.networkWriterStatistic = networkWriterStatistic;
    }

    @Override
    public void setWebSocketConfiguration(SocketConfiguration socketConfiguration) {
        this.socketConfiguration = socketConfiguration;
    }

    @Override
    public void setUsingSsl(boolean usingSsl) {
        this.usingSsl = usingSsl;
    }

    @Override
    public void setChannelLookup(Function<Connection, Channel> lookup) {
        channelLookup = lookup;
    }

    @Override
    public void write(Packet packet) {
        int originalSize = packet.getOriginalSize();
        byte[] encodedData = null;
        var iterator = packet.getRecipients().iterator();
        while (iterator.hasNext()) {
            var connection = iterator.next();
            if (connection.isActivated()) {
                boolean scheduled = false;
                try {
                    Channel channel = channelLookup.apply(connection);
                    if (!channel.isWritable()) {
                        ConnectionContext.require(connection).addDroppedPackets(1);
                        networkWriterStatistic.updateWrittenDroppedPacketsByFull(1);
                        if (isWarnEnabled() && ConnectionContext.require(connection).pollOutboundQueueFullWarning()) {
                            warn("[Outbound Queue Full] Rejected WebSocket packet; channel is not writable; "
                                    + "connectionId: ", connection.getId());
                        }
                        continue;
                    }
                    if (encodedData == null) {
                        Packet encodedPacket = binaryPacketEncoder.encode(packet.deepCopy());
                        encodedData = encodedPacket.getData();
                    }
                    ChannelFuture writeFuture = channel
                            .writeAndFlush(new BinaryWebSocketFrame(Unpooled.wrappedBuffer(encodedData)));
                    ConnectionContext.require(connection).addWrittenBytes(originalSize);
                    networkWriterStatistic.updateWrittenBytes(originalSize);
                    networkWriterStatistic.updateWrittenPackets(1);
                    if (packet.isMarkedAsLast()) {
                        writeFuture.addListener(future -> closeAfterFinalWrite(connection));
                    }
                    scheduled = true;
                } finally {
                    if (!scheduled && packet.isMarkedAsLast()) {
                        closeAfterFinalWrite(connection);
                    }
                }
            } else {
                if (isDebugEnabled()) {
                    debug("WRITE WEBSOCKET CHANNEL", "Connection is inactivated: ", connection.toString());
                }
            }
        }
    }

    private void closeAfterFinalWrite(Connection connection) {
        try {
            if (connection.isActivated()) {
                connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
            }
        } catch (IOException | RuntimeException closeFailure) {
            if (isErrorEnabled()) {
                error(closeFailure, "Unable to close WebSocket connection after final write: ", connection.getId());
            }
        }
    }

}

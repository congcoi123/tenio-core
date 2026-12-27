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

package com.tenio.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.netty.NettyWebSocketImpl;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.implement.ZeroWriterImpl;
import com.tenio.core.network.zero.engine.writer.WriterHandler;
import com.tenio.core.network.zero.engine.writer.implement.SocketWriterHandler;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import com.tenio.core.server.Server;
import com.tenio.core.server.ServerImpl;
import io.netty.channel.Channel;
import io.netty.channel.DefaultChannelPromise;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ImmediateEventExecutor;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.channels.SocketChannel;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

/**
 * Exercises final write failure behavior through {@code rejectedFinalPacketsCloseAtPacketAndByteBounds}, {@code
 * unexpectedAdmissionFailureClosesOnlyFinalWritesAndStillPropagates}, {@code admittedFinalPacketWaitsForTheWriter}
 * and related scenarios.
 */
class FinalWriteFailureTest {

    /**
     * Creates a test instance for JUnit.
     */
    FinalWriteFailureTest() {
    }

    private Connection connection() {
        Connection connection = mock(HistoricalConnectionContext.class);
        when(connection.isActivated()).thenReturn(true);
        return connection;
    }

    private Packet packet(Connection connection, boolean finalPacket) {
        var packet = PacketImpl.newInstance();
        packet.setRecipients(List.of(connection));
        packet.setMarkedAsLast(finalPacket);
        packet.setData(new byte[]{1, 2});
        return packet;
    }

    /**
     * Tests rejected final packets close at packet and byte bounds.
     *
     * @param byteBound fixture byte bound
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectedFinalPacketsCloseAtPacketAndByteBounds(boolean byteBound) throws Exception {
        var connection = connection();
        var queue = OutboundQueueImpl.newInstance();
        queue.configureMaxSize(1);
        queue.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
        if (byteBound) {
            queue.configureDeliveryByteLimit(1);
        } else {
            queue.put(PacketImpl.newInstance());
        }
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class));
        var statistics = mock(NetworkWriterStatistic.class);
        writer.setNetworkWriterStatistic(statistics);
        writer.enqueuePacket(packet(connection, true));
        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        verify(ConnectionContext.require(connection)).addDroppedPackets(1);
        verify(statistics).updateWrittenDroppedPacketsByFull(1);
    }

    /**
     * Tests unexpected admission failure closes only final writes and still propagates.
     *
     * @param finalPacket fixture final packet
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unexpectedAdmissionFailureClosesOnlyFinalWritesAndStillPropagates(boolean finalPacket) throws Exception {
        var connection = connection();
        var queue = mock(OutboundQueue.class);
        var failure = new IllegalStateException("queue failure");
        when(queue.put(any())).thenThrow(failure);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class));
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> writer.enqueuePacket(packet(connection, finalPacket))));
        verify(connection, finalPacket ? Mockito.times(1) : never())
                .close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }

    /**
     * Tests admitted final packet waits for the writer.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void admittedFinalPacketWaitsForTheWriter() throws Exception {
        var connection = connection();
        var queue = mock(OutboundQueue.class);
        when(queue.put(any())).thenReturn(OutboundQueue.Admission.ENQUEUED);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setThreadPoolSize(1);
        writer.onInitialized();
        writer.enqueuePacket(packet(connection, true));
        verify(connection, never()).close(any(), any());
        writer.onShutdown();
    }

    /**
     * Tests tcp encoding failure closes the final connection and remains visible to the writer.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void tcpEncodingFailureClosesTheFinalConnectionAndRemainsVisibleToTheWriter() throws Exception {
        var connection = connection();
        var queue = mock(OutboundQueue.class);
        var packet = packet(connection, true);
        packet.setTransportKind(TransportKind.STREAM);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.peek()).thenReturn(packet);
        var socketWriter = mock(WriterHandler.class);
        var failure = new IllegalArgumentException("encoding failure");
        doThrow(failure).when(socketWriter).send(queue, connection, packet);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class));
        var method = ZeroWriterImpl.class.getDeclaredMethod("processConnectionQueue", Connection.class, WriterHandler.class, WriterHandler.class);
        method.setAccessible(true);
        var thrown = assertThrows(InvocationTargetException.class,
                () -> method.invoke(writer, connection, socketWriter, mock(WriterHandler.class)));
        assertSame(failure, thrown.getCause());
        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }

    /**
     * Tests empty encoded final packet still closes the tcp connection.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void emptyEncodedFinalPacketStillClosesTheTcpConnection() throws Exception {
        var connection = connection();
        var channel = mock(SocketChannel.class);
        when(channel.isOpen()).thenReturn(true);
        when(channel.isConnected()).thenReturn(true);
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
        var packet = packet(connection, true);
        packet.setData(new byte[0]);
        var encoder = mock(BinaryPacketEncoder.class);
        when(encoder.encode(packet)).thenReturn(packet);
        var handler = SocketWriterHandler.newInstance();
        handler.setPacketEncoder(encoder);
        var queue = mock(OutboundQueue.class);
        handler.send(queue, connection, packet);
        verify(queue).take();
        verify(queue).clear();
        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }

    /**
     * Tests response failure closes all marked recipients and preserves the original failure.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void responseFailureClosesAllMarkedRecipientsAndPreservesTheOriginalFailure() throws Exception {
        var tcp = connection();
        var ws = connection();
        when(tcp.hasReliableRoute()).thenReturn(true);
        when(ws.hasReliableRoute()).thenReturn(true);
        var response = ResponseImpl.newInstance().setRecipientConnections(List.of(tcp, ws));
        var server = mock(Server.class);
        var failure = new IllegalArgumentException("serialization failure");
        var closeFailure = new IOException("close failure");
        doThrow(failure).when(server).write(response, true);
        doThrow(closeFailure).when(tcp).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        try (var access = mockStatic(ServerImpl.class)) {
            access.when(ServerImpl::getInstance).thenReturn(server);
            assertSame(failure, assertThrows(IllegalArgumentException.class, response::writeThenClose));
        }
        verify(ConnectionContext.require(tcp)).markCloseAfterPendingWrite();
        verify(ConnectionContext.require(ws)).markCloseAfterPendingWrite();
        verify(tcp).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        verify(ws).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        assertEquals(List.of(closeFailure), List.of(failure.getSuppressed()));
    }

    /**
     * Tests web socket backpressure closes only final writes.
     *
     * @param finalPacket fixture final packet
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void webSocketBackpressureClosesOnlyFinalWrites(boolean finalPacket) throws Exception {
        var connection = connection();
        var webSocket = NettyWebSocketImpl.newInstance(mock(EventManager.class));
        webSocket.setChannelLookup(ignored -> mock(Channel.class));
        var statistics = mock(NetworkWriterStatistic.class);
        webSocket.setNetworkWriterStatistic(statistics);
        webSocket.write(packet(connection, finalPacket));
        verify(statistics).updateWrittenDroppedPacketsByFull(1);
        verify(connection, finalPacket ? Mockito.times(1) : never())
                .close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }

    /**
     * Tests synchronous web socket failures close only final writes and still propagate.
     *
     * @param finalPacket fixture final packet
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void synchronousWebSocketFailuresCloseOnlyFinalWritesAndStillPropagate(boolean finalPacket) throws Exception {
        for (boolean encodingFailure : new boolean[]{false, true}) {
            var connection = connection();
            var channel = mock(Channel.class);
            when(channel.isWritable()).thenReturn(true);
            var encoder = mock(BinaryPacketEncoder.class);
            var failure = new IllegalArgumentException("WebSocket write failure");
            if (encodingFailure) {
                when(encoder.encode(any())).thenThrow(failure);
            } else {
                when(encoder.encode(any())).thenReturn(packet(connection, finalPacket));
                doAnswer(call -> {
                    ReferenceCountUtil.release(call.getArgument(0));
                    throw failure;
                }).when(channel).writeAndFlush(any());
            }
            var webSocket = NettyWebSocketImpl.newInstance(mock(EventManager.class));
            webSocket.setChannelLookup(ignored -> channel);
            webSocket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
            webSocket.setPacketEncoder(encoder);
            assertSame(failure, assertThrows(IllegalArgumentException.class,
                    () -> webSocket.write(packet(connection, finalPacket))));
            verify(connection, finalPacket ? Mockito.times(1) : never())
                    .close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        }
    }

    /**
     * Tests final web socket write closes after either future outcome.
     *
     * @param success fixture success
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void finalWebSocketWriteClosesAfterEitherFutureOutcome(boolean success) throws Exception {
        var connection = connection();
        var channel = mock(Channel.class);
        when(channel.isWritable()).thenReturn(true);
        var promise = new DefaultChannelPromise(channel, ImmediateEventExecutor.INSTANCE);
        doAnswer(call -> {
            ReferenceCountUtil.release(call.getArgument(0));
            return promise;
        }).when(channel).writeAndFlush(any());
        var encoder = mock(BinaryPacketEncoder.class);
        when(encoder.encode(any())).thenReturn(packet(connection, true));
        var webSocket = NettyWebSocketImpl.newInstance(mock(EventManager.class));
        webSocket.setChannelLookup(ignored -> channel);
        webSocket.setPacketEncoder(encoder);
        webSocket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
        webSocket.write(packet(connection, true));
        verify(connection, never()).close(any(), any());
        if (success) {
            promise.setSuccess();
        } else {
            promise.setFailure(new IOException("asynchronous failure"));
        }
        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }
}

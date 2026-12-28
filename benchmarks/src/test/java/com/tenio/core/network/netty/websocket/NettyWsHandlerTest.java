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

package com.tenio.core.network.netty.websocket;

import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import static com.tenio.core.network.fixture.NettyChannelFixture.newChannel;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.implement.ConnectionImpl;
import com.tenio.core.network.netty.HistoricalWebSocketConnections;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import com.tenio.core.transport.netty.NettyClientConnectionBridge;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelFuture;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import java.io.IOException;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises netty ws handler behavior through {@code testChannelInactiveWithNoConnectionClosesChannel}, {@code
 * testChannelInactiveWithInactiveConnectionClosesChannel}, {@code testChannelReadWithNonBinaryFrameDoesNothing} and
 * related scenarios.
 */
@DisplayName("Unit Test Cases For NettyWsHandler")
class NettyWsHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    NettyWsHandlerTest() {
    }

  private NettyWsHandler handler;
  private EventManager eventManager;
  private HistoricalWebSocketConnections connectionManager;
  private BinaryPacketDecoder binaryPacketDecoder;
  private NetworkReaderStatistic networkReaderStatistic;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    eventManager = mock(EventManager.class);
    connectionManager = mock(HistoricalWebSocketConnections.class);
    binaryPacketDecoder = mock(BinaryPacketDecoder.class);
    networkReaderStatistic = mock(NetworkReaderStatistic.class);
    handler = NettyWsHandler.newInstance(
        eventManager, connectionManager, new DefaultConnectionFilter(),
        binaryPacketDecoder, networkReaderStatistic);
  }

  /**
   * Tests channelInactive with no connection closes the channel directly.
   */
  @Test
  @DisplayName("channelInactive with no connection closes the channel directly")
  void testChannelInactiveWithNoConnectionClosesChannel() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(null);

    assertDoesNotThrow(() -> handler.channelInactive(ctx));

    verify(channel).close();
  }

  /**
   * Tests channelInactive with inactive connection closes the channel directly.
   */
  @Test
  @DisplayName("channelInactive with inactive connection closes the channel directly")
  void testChannelInactiveWithInactiveConnectionClosesChannel() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    Connection connection = mock(ConnectionContext.class);
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.channelInactive(ctx));

    verify(channel).close();
  }

  /**
   * Tests channelRead with a non-BinaryWebSocketFrame object does nothing.
   */
  @Test
  @DisplayName("channelRead with a non-BinaryWebSocketFrame object does nothing")
  void testChannelReadWithNonBinaryFrameDoesNothing() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);

    Channel channel = newChannel();
    when(ctx.channel()).thenReturn(channel);
    assertDoesNotThrow(() -> handler.channelRead(ctx, "not a frame"));

    verify(eventManager, never()).emit(any(), any());
  }

  /**
   * Tests channelInactive with activated connection closes the connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("channelInactive with activated connection closes the connection")
  void testChannelInactiveWithActivatedConnectionClosesConnection() throws IOException {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    Connection connection = mock(ConnectionContext.class);
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);

    assertDoesNotThrow(() -> handler.channelInactive(ctx));

    verify(connection).close(ConnectionDisconnectMode.LOST_IN_READ, PlayerDisconnectMode.CONNECTION_LOST);
  }

  /**
   * Tests exceptionCaught with connection found closes connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("exceptionCaught with connection found closes connection")
  void testExceptionCaughtWithConnectionClosesConnection() throws IOException {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    Connection connection = mock(ConnectionContext.class);
    Throwable cause = new RuntimeException("ws error");
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);

    handler.exceptionCaught(ctx, cause);

    verify(connection).close();
  }

  /**
   * Tests exceptionCaught with no connection does not throw.
   */
  @Test
  @DisplayName("exceptionCaught with no connection does not throw")
  void testExceptionCaughtWithNoConnectionDoesNotThrow() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(null);

    assertDoesNotThrow(() -> handler.exceptionCaught(ctx, new RuntimeException("no connection")));
  }

  /**
   * Tests channelRead with BinaryWebSocketFrame and activated DONE connection enqueues message.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("channelRead with BinaryWebSocketFrame and activated DONE connection enqueues message")
  void testChannelReadWithBinaryFrameActivatedDoneConnectionEnqueuesMessage() throws Exception {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);

    when(ctx.channel()).thenReturn(channel);
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(binaryPacketDecoder.decode(any(byte[].class))).thenReturn(message);

    assertDoesNotThrow(() -> handler.channelRead(ctx, frame));

    verify(ConnectionContext.require(connection)).setLastReliableReadTime(anyLong());
    verify(eventManager).emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message);
    verify(networkReaderStatistic).updateReadBytes(3);
    verify(networkReaderStatistic).updateReadPackets(1);
  }

  /**
   * Tests channelRead with BinaryWebSocketFrame and activated NONE connection emits connection request.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("channelRead with BinaryWebSocketFrame and activated NONE connection emits connection request")
  void testChannelReadWithBinaryFrameActivatedNoneConnectionEmitsConnectionRequest() throws Exception {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);

    when(ctx.channel()).thenReturn(channel);
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(true);
    when(ConnectionContext.require(connection).tryQueueInitialConnectionRequest()).thenReturn(true);
    when(binaryPacketDecoder.decode(any(byte[].class))).thenReturn(message);

    assertDoesNotThrow(() -> handler.channelRead(ctx, frame));

    verify(eventManager).emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
  }

  /**
   * Tests only the first pre-admission WebSocket message is dispatched.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Only the first pre-admission WebSocket message is dispatched")
  void onlyFirstPreAdmissionFrameIsDispatched() throws Exception {
    var ctx = mock(ChannelHandlerContext.class);
    var channel = newChannel();
    var connection = spy(ConnectionImpl.newInstance());
    doReturn(true).when(connection).isActivated();
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);

    var first = mock(DataCollection.class);
    var early = mock(DataCollection.class);
    when(binaryPacketDecoder.decode(any(byte[].class))).thenReturn(null, first, early);
    for (int i = 0; i < 3; i++) {
      var frame = mock(BinaryWebSocketFrame.class);
      var buffer = mock(ByteBuf.class);
      when(frame.content()).thenReturn(buffer);
      when(buffer.readableBytes()).thenReturn(3);
      when(buffer.readerIndex()).thenReturn(0);
      handler.channelRead(ctx, frame);
    }
    verify(eventManager).emit(ServerEvent.CONNECTION_REQUESTED, connection, first);
    verify(eventManager, never()).emit(ServerEvent.CONNECTION_REQUESTED, connection, early);
    verify(eventManager, never()).emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, early);
  }

  /**
   * Tests channelRead with BinaryWebSocketFrame and inactive connection returns early.
   */
  @Test
  @DisplayName("channelRead with BinaryWebSocketFrame and inactive connection returns early")
  void testChannelReadWithBinaryFrameInactiveConnectionReturnsEarly() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    Connection connection = mock(ConnectionContext.class);

    when(ctx.channel()).thenReturn(channel);
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.channelRead(ctx, frame));

    verify(eventManager, never()).emit(any(), any());
  }

  /**
   * Tests channelRead with no existing connection creates a new connection.
   */
  @Test
  @DisplayName("channelRead with no existing connection creates a new connection")
  void testChannelReadWithNoExistingConnectionCreatesNewConnection() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    Connection connection = mock(ConnectionContext.class);

    when(ctx.channel()).thenReturn(channel);
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 1234));
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(null);
    when(connectionManager.createWebSocketConnection(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(true);

    assertDoesNotThrow(() -> handler.channelRead(ctx, frame));

    verify(connectionManager).createWebSocketConnection(channel);
  }

  /**
   * Tests channelRead with connection in DOING state returns early without emitting events.
   */
  @Test
  @DisplayName("channelRead with connection in DOING state returns early without emitting events")
  void testChannelReadWithDOINGConnectionReturnsEarly() {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    Connection connection = mock(ConnectionContext.class);

    when(ctx.channel()).thenReturn(channel);
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(true);

    assertDoesNotThrow(() -> handler.channelRead(ctx, frame));

    verify(eventManager, never()).emit(any(), any());
  }

  /**
   * Tests channelInactive with activated connection that throws IOException on close does not propagate.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("channelInactive with activated connection that throws IOException on close does not propagate")
  void testChannelInactiveWithConnectionCloseIOExceptionDoesNotPropagate() throws IOException {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    Connection connection = mock(ConnectionContext.class);
    when(ctx.channel()).thenReturn(channel);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    doThrow(new IOException("close failed")).when(connection).close(any(), any());

    assertDoesNotThrow(() -> handler.channelInactive(ctx));
  }

  /**
   * Tests exceptionCaught with connection that throws IOException on close does not propagate.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("exceptionCaught with connection that throws IOException on close does not propagate")
  void testExceptionCaughtWithConnectionCloseIOExceptionDoesNotPropagate() throws IOException {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    Connection connection = mock(ConnectionContext.class);
    when(ctx.channel()).thenReturn(channel);
    when(channel.toString()).thenReturn("MockChannel");
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    doThrow(new IOException("close failed")).when(connection).close();

    assertDoesNotThrow(() -> handler.exceptionCaught(ctx, new RuntimeException("err")));
  }

  /**
   * Tests channelRead with null connection and refused connection emits CONNECTION_ESTABLISHED_RESULT and closes channel.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("channelRead with null connection and refused connection emits CONNECTION_ESTABLISHED_RESULT and closes channel")
  void testChannelReadWithRefusedConnectionEmitsEventAndClosesChannel() throws Exception {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    ChannelFuture future = mock(ChannelFuture.class);
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    ConnectionFilter filter = mock(ConnectionFilter.class);
    Connection newConnection = mock(ConnectionContext.class);

    NettyWsHandler localHandler = NettyWsHandler.newInstance(
        eventManager, connectionManager, filter, binaryPacketDecoder, networkReaderStatistic);

    when(ctx.channel()).thenReturn(channel);
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 9999));
    when(channel.close()).thenReturn(future);
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(null);
    // Refused admission must never create a connection.
    when(connectionManager.createWebSocketConnection(channel)).thenReturn(newConnection);
    when(newConnection.isActivated()).thenReturn(false);
    when(filter.validateAndAddAddress(any())).thenReturn(ConnectionEstablishedResult.ADDRESS_BANNED);

    assertDoesNotThrow(() -> localHandler.channelRead(ctx, frame));

    var provider = new NettyClientConnectionBridge().attach(channel);
    verify(eventManager).emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, ConnectionAdmission.refused(
        new ConnectionRefusal(provider.id(), provider.providerId(), provider.remoteAddress()),
        ConnectionEstablishedResult.ADDRESS_BANNED));
    verify(channel).close();
    verify(connectionManager, never()).createWebSocketConnection(channel);
  }

  /**
   * Tests channelRead with InboundQueueFullException increments dropped packets statistic.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("channelRead with InboundQueueFullException increments dropped packets statistic")
  void testChannelReadWithInboundQueueFullExceptionUpdatesDroppedStats() throws Exception {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    Channel channel = newChannel();
    BinaryWebSocketFrame frame = mock(BinaryWebSocketFrame.class);
    ByteBuf byteBuf = mock(ByteBuf.class);
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);

    when(ctx.channel()).thenReturn(channel);
    when(frame.content()).thenReturn(byteBuf);
    when(byteBuf.readableBytes()).thenReturn(3);
    when(byteBuf.readerIndex()).thenReturn(0);
    when(connectionManager.getConnectionByWebSocket(channel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(binaryPacketDecoder.decode(any(byte[].class))).thenReturn(message);
    when(eventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message)).thenReturn(false);

    assertDoesNotThrow(() -> handler.channelRead(ctx, frame));

    verify(networkReaderStatistic).updateReadDroppedPackets(1);
    verify(connection, never()).close();
  }
}

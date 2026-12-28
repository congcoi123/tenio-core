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

package com.tenio.core.network.zero.handler.implement;

import static org.mockito.ArgumentMatchers.eq;
import java.util.Optional;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.zero.fixture.HistoricalAddressRejection;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.transport.api.ClientConnection;
import java.io.IOException;
import java.net.Socket;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises socket io handler impl behavior through {@code testNewInstanceCreatesHandler}, {@code
 * testSetAndGetPacketDecoder}, {@code testChannelActiveCreatesSocketConnection} and related scenarios.
 */
@DisplayName("Unit Test Cases For SocketIoHandlerImpl")
class SocketIoHandlerImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketIoHandlerImplTest() {
    }

  private SocketIoHandlerImpl handler;
  private EventManager eventManager;
  private ConnectionManager connectionManager;
  private NetworkReaderStatistic readerStatistic;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    eventManager = mock(EventManager.class);
    connectionManager = mock(HistoricalSocketConnections.Manager.class);
    readerStatistic = mock(NetworkReaderStatistic.class);
    handler = (SocketIoHandlerImpl) SocketIoHandlerImpl.newInstance(eventManager);
    handler.setConnectionManager(connectionManager);
    handler.setNetworkReaderStatistic(readerStatistic);
    handler.setPacketDecoder(mock(BinaryPacketDecoder.class));
  }

  /**
   * Tests newInstance creates a non-null handler.
   */
  @Test
  @DisplayName("newInstance creates a non-null handler")
  void testNewInstanceCreatesHandler() {
    assertNotNull(handler);
  }

  /**
   * Tests getPacketDecoder returns the decoder after setPacketDecoder.
   */
  @Test
  @DisplayName("getPacketDecoder returns the decoder after setPacketDecoder")
  void testSetAndGetPacketDecoder() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    handler.setPacketDecoder(decoder);
    assertNotNull(handler.getPacketDecoder());
  }

  /**
   * Tests channelActive delegates to connectionManager.createSocketConnection.
   */
  @Test
  @DisplayName("channelActive delegates to connectionManager.createSocketConnection")
  void testChannelActiveCreatesSocketConnection() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);

    handler.channelActive(socketChannel, selectionKey);

    verify(HistoricalSocketConnections.forManager(connectionManager)).createSocketConnection(socketChannel, selectionKey);
  }

  /**
   * Tests connectionException with historical address refusal emits CONNECTION_ESTABLISHED_RESULT.
   */
  @Test
  @DisplayName("connectionException with historical address refusal emits CONNECTION_ESTABLISHED_RESULT")
  void testChannelExceptionWithRefusedConnectionEmitsEvent() {
    ClientConnection connection = mock(ClientConnection.class);
    when(connection.id()).thenReturn("peer");
    when(connection.providerId()).thenReturn("historical-zero");
    when(connection.remoteAddress()).thenReturn(Optional.empty());
    var exception = new HistoricalAddressRejection(ConnectionEstablishedResult.ADDRESS_BANNED);

    handler.connectionException(connection, exception);

    verify(eventManager).emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, ConnectionAdmission.refused(
        new ConnectionRefusal("peer", "historical-zero", Optional.empty()), ConnectionEstablishedResult.ADDRESS_BANNED));
  }

  /**
   * Tests connectionException with generic exception does not emit any event.
   */
  @Test
  @DisplayName("connectionException with generic exception does not emit any event")
  void testChannelExceptionWithGenericExceptionDoesNotEmitEvent() {
    ClientConnection connection = mock(ClientConnection.class);
    RuntimeException exception = new RuntimeException("generic error");

    handler.connectionException(connection, exception);

    verify(eventManager, never()).emit(
        eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT), any());
  }

  /**
   * Tests onFramedResult with null message does not update statistics or emit events.
   */
  @Test
  @DisplayName("onFramedResult with null message does not update statistics or emit events")
  void testOnFramedResultWithNullMessageDoesNothing() {
    Connection connection = mock(ConnectionContext.class);

    handler.onFramedResult(connection, null);

    verify(readerStatistic, never()).updateReadPackets(1);
    verify(eventManager, never()).emit(ServerEvent.CONNECTION_REQUESTED, connection, null);
  }

  /**
   * Tests onFramedResult with NONE state emits CONNECTION_REQUESTED.
   */
  @Test
  @DisplayName("onFramedResult with NONE state emits CONNECTION_REQUESTED")
  void testOnFramedResultWithNoneStateEmitsConnectionRequestConnection() {
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(true);
    when(ConnectionContext.require(connection).tryQueueInitialConnectionRequest()).thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(false);

    handler.onFramedResult(connection, message);

    verify(readerStatistic).updateReadPackets(1);
    verify(eventManager).emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
  }

  /**
   * Tests onFramedResult with DONE state emits CONNECTION_READ_MESSAGE.
   */
  @Test
  @DisplayName("onFramedResult with DONE state emits CONNECTION_READ_MESSAGE")
  void testOnFramedResultWithDoneStateEmitsConnectionReadMessage() {
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);

    handler.onFramedResult(connection, message);

    verify(readerStatistic).updateReadPackets(1);
    verify(eventManager).emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message);
  }

  /**
   * Tests onFramedResult with DOING state rejects the message without emitting an event.
   */
  @Test
  @DisplayName("onFramedResult with DOING state rejects the message without emitting an event")
  void testOnFramedResultWithDoingStateRejectsMessage() {
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(true);

    handler.onFramedResult(connection, message);

    verify(readerStatistic).updateReadPackets(1);
    verify(eventManager, never()).emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
    verify(eventManager, never()).emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message);
  }

  /**
   * Tests connectionException closes connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("connectionException closes connection")
  void testConnectionExceptionClosesConnection() throws IOException {
    Connection connection = mock(ConnectionContext.class);
    Exception exception = new RuntimeException("test error");

    handler.connectionException(connection, exception);

    verify(connection).close();
  }

  /**
   * Tests channelInactive with no connection found closes the socket directly.
   */
  @Test
  @DisplayName("channelInactive with no connection found closes the socket directly")
  void testChannelInactiveWithNoConnectionClosesSocket() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel)).thenReturn(null);

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN));
  }

  /**
   * Tests channelInactive with inactive connection closes the socket directly.
   */
  @Test
  @DisplayName("channelInactive with inactive connection closes the socket directly")
  void testChannelInactiveWithInactiveConnectionClosesSocket() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Connection connection = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN));
  }

  /**
   * Tests channelInactive with active connection delegates close to the connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("channelInactive with active connection delegates close to the connection")
  void testChannelInactiveWithActiveConnectionCallsConnectionClose() throws IOException {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Connection connection = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey,
            ConnectionDisconnectMode.CLIENT_REQUEST));

    verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CONNECTION_LOST);
  }

  /**
   * Tests that a full execution mailbox counts the Stream drop without closing the connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("onFramedResult with DONE state and full inbound queue updates dropped packets")
  void testOnFramedResultWithDoneStateAndFullQueueUpdatesDroppedPackets() throws IOException {
    Connection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(false);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(eventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message)).thenReturn(false);

    handler.onFramedResult(connection, message);

    verify(readerStatistic).updateReadDroppedPackets(1);
    verify(connection, never()).close();
  }

  /**
   * Tests connectionRead delegates framing to the packet framer.
   */
  @Test
  @DisplayName("connectionRead delegates framing to the packet framer")
  void testConnectionReadDelegatesToPacketFramer() {
    Connection connection = mock(ConnectionContext.class);
    when(ConnectionContext.require(connection).getPacketReadState()).thenReturn(
        PacketReadState.WAIT_NEW_PACKET);

    assertDoesNotThrow(() -> handler.connectionRead(connection, new byte[]{(byte) 0x80, 0x00, 0x00}));
    verify(ConnectionContext.require(connection)).setLastReliableReadTime(anyLong());
  }

  /**
   * Tests channelInactive with active connection that throws IOException on close does not propagate.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("channelInactive with active connection that throws IOException on close does not propagate")
  void testChannelInactiveWithActiveConnectionIOExceptionDoesNotPropagate() throws Exception {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Connection connection = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    doThrow(new IOException("close failed")).when(connection).close(any(), any());

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey,
            ConnectionDisconnectMode.SERVER_DOWN));
  }

  /**
   * Tests connectionException when connection.close() throws IOException does not propagate.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("connectionException when connection.close() throws IOException does not propagate")
  void testConnectionExceptionWithIOExceptionDoesNotPropagate() throws Exception {
    Connection connection = mock(ConnectionContext.class);
    doThrow(new IOException("close error")).when(connection).close();

    assertDoesNotThrow(() -> handler.connectionException(connection, new RuntimeException("err")));
  }

  /**
   * Tests channelInactive with no connection and closeSocket IOException is caught without propagating.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("channelInactive with no connection and closeSocket IOException is caught without propagating")
  void testChannelInactiveWithNoConnectionCloseSocketIOException() throws Exception {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Socket mockSocket = mock(Socket.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel)).thenReturn(null);
    when(socketChannel.isOpen()).thenReturn(true);
    when(socketChannel.socket()).thenReturn(mockSocket);
    doThrow(new IOException("shutdown failed")).when(mockSocket).shutdownInput();

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN));
  }
}

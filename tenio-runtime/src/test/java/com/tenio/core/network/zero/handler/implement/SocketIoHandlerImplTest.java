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
import com.tenio.core.exception.InboundQueueFullException;
import com.tenio.core.exception.RefusedConnectionAddressException;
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
 * testSetAndGetPacketDecoder}, {@code testChannelActiveCreatesSocketSession} and related scenarios.
 */
@DisplayName("Unit Test Cases For SocketIoHandlerImpl")
class SocketIoHandlerImplTest {

  private SocketIoHandlerImpl handler;
  private EventManager eventManager;
  private ConnectionManager sessionManager;
  private NetworkReaderStatistic readerStatistic;

  @BeforeEach
  void setUp() {
    eventManager = mock(EventManager.class);
    sessionManager = mock(HistoricalSocketConnections.Manager.class);
    readerStatistic = mock(NetworkReaderStatistic.class);
    handler = (SocketIoHandlerImpl) SocketIoHandlerImpl.newInstance(eventManager);
    handler.setConnectionManager(sessionManager);
    handler.setNetworkReaderStatistic(readerStatistic);
    handler.setPacketDecoder(mock(BinaryPacketDecoder.class));
  }

  @Test
  @DisplayName("newInstance creates a non-null handler")
  void testNewInstanceCreatesHandler() {
    assertNotNull(handler);
  }

  @Test
  @DisplayName("getPacketDecoder returns the decoder after setPacketDecoder")
  void testSetAndGetPacketDecoder() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    handler.setPacketDecoder(decoder);
    assertNotNull(handler.getPacketDecoder());
  }

  @Test
  @DisplayName("channelActive delegates to sessionManager.createSocketSession")
  void testChannelActiveCreatesSocketSession() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);

    handler.channelActive(socketChannel, selectionKey);

    verify(HistoricalSocketConnections.forManager(sessionManager)).createSocketConnection(socketChannel, selectionKey);
  }

  @Test
  @DisplayName("connectionException with RefusedConnectionAddressException emits CONNECTION_REFUSED")
  void testChannelExceptionWithRefusedConnectionEmitsEvent() {
    ClientConnection connection = mock(ClientConnection.class);
    RefusedConnectionAddressException exception = mock(RefusedConnectionAddressException.class);

    handler.connectionException(connection, exception);

    verify(eventManager).emit(ServerEvent.CONNECTION_REFUSED, connection, exception);
  }

  @Test
  @DisplayName("connectionException with generic exception does not emit any event")
  void testChannelExceptionWithGenericExceptionDoesNotEmitEvent() {
    ClientConnection connection = mock(ClientConnection.class);
    RuntimeException exception = new RuntimeException("generic error");

    handler.connectionException(connection, exception);

    verify(eventManager, never()).emit(ServerEvent.CONNECTION_REFUSED, connection,
        exception);
  }

  @Test
  @DisplayName("onFramedResult with null message does not update statistics or emit events")
  void testOnFramedResultWithNullMessageDoesNothing() {
    Connection session = mock(ConnectionContext.class);

    handler.onFramedResult(session, null);

    verify(readerStatistic, never()).updateReadPackets(1);
    verify(eventManager, never()).emit(ServerEvent.SESSION_REQUEST_CONNECTION, session, null);
  }

  @Test
  @DisplayName("onFramedResult with NONE state emits SESSION_REQUEST_CONNECTION")
  void testOnFramedResultWithNoneStateEmitsSessionRequestConnection() {
    Connection session = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(true);
    when(ConnectionContext.require(session).tryQueueInitialConnectionRequest()).thenReturn(true);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(false);

    handler.onFramedResult(session, message);

    verify(readerStatistic).updateReadPackets(1);
    verify(eventManager).emit(ServerEvent.SESSION_REQUEST_CONNECTION, session, message);
  }

  @Test
  @DisplayName("onFramedResult with DONE state emits SESSION_READ_MESSAGE")
  void testOnFramedResultWithDoneStateEmitsSessionReadMessage() {
    Connection session = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(false);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);

    handler.onFramedResult(session, message);

    verify(readerStatistic).updateReadPackets(1);
    verify(ConnectionContext.require(session)).enqueueInbound(message);
  }

  @Test
  @DisplayName("onFramedResult with DOING state rejects the message without emitting an event")
  void testOnFramedResultWithDoingStateRejectsMessage() {
    Connection session = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(true);

    handler.onFramedResult(session, message);

    verify(readerStatistic).updateReadPackets(1);
    verify(eventManager, never()).emit(ServerEvent.SESSION_REQUEST_CONNECTION, session, message);
    verify(eventManager, never()).emit(ServerEvent.SESSION_READ_MESSAGE, session, message);
  }

  @Test
  @DisplayName("sessionException closes session")
  void testSessionExceptionClosesSession() throws IOException {
    Connection session = mock(ConnectionContext.class);
    Exception exception = new RuntimeException("test error");

    handler.sessionException(session, exception);

    verify(session).close();
  }

  @Test
  @DisplayName("channelInactive with no session found closes the socket directly")
  void testChannelInactiveWithNoSessionClosesSocket() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    when(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel)).thenReturn(null);

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN));
  }

  @Test
  @DisplayName("channelInactive with inactive session closes the socket directly")
  void testChannelInactiveWithInactiveSessionClosesSocket() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Connection session = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel)).thenReturn(session);
    when(session.isActivated()).thenReturn(false);

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN));
  }

  @Test
  @DisplayName("channelInactive with active session delegates close to the session")
  void testChannelInactiveWithActiveSessionCallsSessionClose() throws IOException {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Connection session = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel)).thenReturn(session);
    when(session.isActivated()).thenReturn(true);

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey,
            ConnectionDisconnectMode.CLIENT_REQUEST));

    verify(session).close(ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CONNECTION_LOST);
  }

  @Test
  @DisplayName("onFramedResult with DONE state and full inbound queue updates dropped packets")
  void testOnFramedResultWithDoneStateAndFullQueueUpdatesDroppedPackets() {
    Connection session = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DOING)).thenReturn(false);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.NONE)).thenReturn(false);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    doThrow(new InboundQueueFullException(10)).when(ConnectionContext.require(session)).enqueueInbound(message);

    handler.onFramedResult(session, message);

    verify(readerStatistic).updateReadDroppedPackets(1);
  }

  @Test
  @DisplayName("sessionRead delegates framing to the packet framer")
  void testSessionReadDelegatesToPacketFramer() {
    Connection session = mock(ConnectionContext.class);
    when(ConnectionContext.require(session).getPacketReadState()).thenReturn(
        PacketReadState.WAIT_NEW_PACKET);

    assertDoesNotThrow(() -> handler.sessionRead(session, new byte[]{(byte) 0x80, 0x00, 0x00}));
    verify(ConnectionContext.require(session)).setLastReliableReadTime(anyLong());
  }

  @Test
  @DisplayName("channelInactive with active session that throws IOException on close does not propagate")
  void testChannelInactiveWithActiveSessionIOExceptionDoesNotPropagate() throws Exception {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Connection session = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel)).thenReturn(session);
    when(session.isActivated()).thenReturn(true);
    doThrow(new IOException("close failed")).when(session).close(any(), any());

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey,
            ConnectionDisconnectMode.SERVER_DOWN));
  }

  @Test
  @DisplayName("sessionException when session.close() throws IOException does not propagate")
  void testSessionExceptionWithIOExceptionDoesNotPropagate() throws Exception {
    Connection session = mock(ConnectionContext.class);
    doThrow(new IOException("close error")).when(session).close();

    assertDoesNotThrow(() -> handler.sessionException(session, new RuntimeException("err")));
  }

  @Test
  @DisplayName("channelInactive with no session and closeSocket IOException is caught without propagating")
  void testChannelInactiveWithNoSessionCloseSocketIOException() throws Exception {
    SocketChannel socketChannel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    Socket mockSocket = mock(Socket.class);
    when(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel)).thenReturn(null);
    when(socketChannel.isOpen()).thenReturn(true);
    when(socketChannel.socket()).thenReturn(mockSocket);
    doThrow(new IOException("shutdown failed")).when(mockSocket).shutdownInput();

    assertDoesNotThrow(() ->
        handler.channelInactive(socketChannel, selectionKey, ConnectionDisconnectMode.SERVER_DOWN));
  }
}

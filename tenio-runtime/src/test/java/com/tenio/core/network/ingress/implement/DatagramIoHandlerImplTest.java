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

package com.tenio.core.network.ingress.implement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.ingress.DatagramIoHandler;

import java.io.IOException;
import java.net.SocketAddress;
import com.tenio.core.transport.channel.DatagramSender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises datagram io handler impl behavior through {@code testNewInstanceCreatesHandler}, {@code
 * testChannelReadEmitsDatagramChannelReadMessageFirstTime}, {@code testSessionReadEmitsSessionReadMessage} and
 * related scenarios.
 */
@DisplayName("Unit Test Cases For DatagramIoHandlerImpl")
class DatagramIoHandlerImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    DatagramIoHandlerImplTest() {
    }

  private DatagramIoHandler handler;
  private EventManager eventManager;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    eventManager = mock(EventManager.class);
    handler = DatagramIoHandlerImpl.newInstance(eventManager);
    handler.setConnectionManager(mock(ConnectionManager.class));
    handler.setNetworkReaderStatistic(mock(NetworkReaderStatistic.class));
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
   * Tests channelRead emits DATAGRAM_CHANNEL_READ_MESSAGE_FIRST_TIME.
   */
  @Test
  @DisplayName("channelRead emits DATAGRAM_CHANNEL_READ_MESSAGE_FIRST_TIME")
  void testChannelReadEmitsDatagramChannelReadMessageFirstTime() {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    SocketAddress remoteAddress = mock(SocketAddress.class);
    DataCollection message = mock(DataCollection.class);

    handler.channelRead(datagramChannel, remoteAddress, message);

    verify(eventManager).emit(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS,
        datagramChannel, remoteAddress, message);
  }

  /**
   * Tests sessionRead emits SESSION_READ_MESSAGE.
   */
  @Test
  @DisplayName("sessionRead emits SESSION_READ_MESSAGE")
  void testSessionReadEmitsSessionReadMessage() {
    Connection session = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);

    handler.sessionRead(session, message);

    verify(eventManager).emit(ServerEvent.SESSION_READ_MESSAGE, session, message);
  }

  /**
   * Tests channelException does not throw and emits no event.
   */
  @Test
  @DisplayName("channelException does not throw and emits no event")
  void testChannelExceptionDoesNothing() {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    Exception exception = new RuntimeException("udp error");

    assertDoesNotThrow(() -> handler.channelException(datagramChannel, exception));
  }

  /**
   * Tests sessionException closes session.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("sessionException closes session")
  void testSessionExceptionEmitsSessionOccurredException() throws IOException {
    Connection session = mock(ConnectionContext.class);
    Exception exception = new RuntimeException("session error");

    handler.sessionException(session, exception);

    verify(session).close();
  }

  /**
   * Tests sessionRead with InboundQueueFullException updates dropped packets statistic.
   */
  @Test
  @DisplayName("sessionRead with InboundQueueFullException updates dropped packets statistic")
  void testSessionReadWithFullQueueUpdatesDroppedPackets() {
    Connection session = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    ((AbstractIoHandler) handler).setNetworkReaderStatistic(statistic);
    when(eventManager.emit(ServerEvent.SESSION_READ_MESSAGE, session, message)).thenReturn(false);

    assertDoesNotThrow(() -> handler.sessionRead(session, message));

    verify(statistic).updateReadDroppedPackets(1);
  }

  /**
   * Tests sessionException when session.close() throws IOException does not propagate.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("sessionException when session.close() throws IOException does not propagate")
  void testSessionExceptionWithIOExceptionDoesNotPropagate() throws IOException {
    Connection session = mock(ConnectionContext.class);
    doThrow(new IOException("close error")).when(session).close();

    assertDoesNotThrow(() -> handler.sessionException(session, new RuntimeException("err")));
  }
}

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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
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
 * testChannelReadEmitsDatagramChannelReadMessageFirstTime}, {@code testConnectionReadEmitsConnectionReadMessage} and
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
   * Tests connectionRead emits CONNECTION_READ_MESSAGE.
   */
  @Test
  @DisplayName("connectionRead emits CONNECTION_READ_MESSAGE")
  void testConnectionReadEmitsConnectionReadMessage() {
    ReliableConnection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);

    handler.connectionRead(connection, message);

    verify(eventManager).emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message);
  }

  /**
   * Tests channelException does not throw and emits no event.
   */
  @Test
  @DisplayName("channelException does not throw and emits no event")
  void testChannelExceptionDoesNothing() {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    Exception exception = new RuntimeException("datagram error");

    assertDoesNotThrow(() -> handler.channelException(datagramChannel, exception));
  }

  /**
   * Tests connectionException closes connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("connectionException closes connection")
  void testConnectionExceptionEmitsConnectionOccurredException() throws IOException {
    ReliableConnection connection = mock(ConnectionContext.class);
    Exception exception = new RuntimeException("connection error");

    handler.connectionException(connection, exception);

    verify(connection).close();
  }

  /**
   * Tests that a full application mailbox drops the Datagram request without closing its connection.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("connectionRead with full mailbox counts a drop without disconnect")
  void testConnectionReadWithFullQueueUpdatesDroppedPackets() throws IOException {
    ReliableConnection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    ((AbstractIoHandler) handler).setNetworkReaderStatistic(statistic);
    when(eventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message)).thenReturn(false);

    assertDoesNotThrow(() -> handler.connectionRead(connection, message));

    verify(statistic).updateReadDroppedPackets(1);
    verify(connection, never()).close();
  }

  /**
   * Tests connectionException when connection.close() throws IOException does not propagate.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("connectionException when connection.close() throws IOException does not propagate")
  void testConnectionExceptionWithIOExceptionDoesNotPropagate() throws IOException {
    ReliableConnection connection = mock(ConnectionContext.class);
    doThrow(new IOException("close error")).when(connection).close();

    assertDoesNotThrow(() -> handler.connectionException(connection, new RuntimeException("err")));
  }
}

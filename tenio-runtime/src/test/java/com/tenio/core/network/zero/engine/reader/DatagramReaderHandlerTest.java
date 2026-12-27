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

package com.tenio.core.network.zero.engine.reader;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.ingress.DatagramIoHandler;
import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises datagram reader handler behavior through {@code
 * testConstructorCreatesHandler}, {@code
 * testShutdownDoesNotThrow} and related scenarios.
 */
@DisplayName("Unit Test Cases For DatagramReaderHandler")
class DatagramReaderHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    DatagramReaderHandlerTest() {
    }

  private DatagramReaderHandler handler;

  /**
   * Prepares the fixtures used by each test.
   *
   * @throws IOException if the fixture operation fails
   */
  @BeforeEach
  void setUp() throws IOException {
    handler = new DatagramReaderHandler(
        ByteBuffer.allocate(512),
        mock(ConnectionManager.class),
        mock(BinaryPacketDecoder.class),
        mock(NetworkReaderStatistic.class),
        mock(DatagramIoHandler.class),
        mock(DatagramPacketPolicy.class)
    );
  }

  /**
   * Tests constructor creates a non-null handler.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Constructor creates a non-null handler")
  void testConstructorCreatesHandler() throws Exception {
    assertNotNull(handler);
    handler.shutdown();
  }

  /**
   * Tests shutdown closes the selector without throwing.
   */
  @Test
  @DisplayName("shutdown closes the selector without throwing")
  void testShutdownDoesNotThrow() {
    assertDoesNotThrow(() -> handler.shutdown());
  }

  /**
   * Tests openDatagramChannels with cacheSize zero throws IllegalArgumentException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("openDatagramChannels with cacheSize zero throws IllegalArgumentException")
  void testOpenDatagramChannelsWithZeroCacheSizeThrows() throws Exception {
    assertThrows(IllegalArgumentException.class,
        () -> handler.openDatagramChannels("127.0.0.1", 19999, 0));
    handler.shutdown();
  }

  /**
   * Tests openDatagramChannels with negative cacheSize throws IllegalArgumentException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("openDatagramChannels with negative cacheSize throws IllegalArgumentException")
  void testOpenDatagramChannelsWithNegativeCacheSizeThrows() throws Exception {
    assertThrows(IllegalArgumentException.class,
        () -> handler.openDatagramChannels("127.0.0.1", 19999, -1));
    handler.shutdown();
  }

  /**
   * Tests openDatagramChannels with valid cacheSize binds and registers channels without throwing.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("openDatagramChannels with valid cacheSize binds and registers channels without throwing")
  void testOpenDatagramChannelsWithValidCacheSizeDoesNotThrow() throws Exception {
    assertDoesNotThrow(() -> handler.openDatagramChannels("127.0.0.1", 0, 1));
    handler.shutdown();
  }

  /**
   * Tests running() returns immediately when selector is woken up (0 ready keys).
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() returns immediately when selector is woken up (0 ready keys)")
  void testRunningWithWakeupReturnsImmediately() throws Exception {
    Field f = DatagramReaderHandler.class.getDeclaredField("readableSelector");
    f.setAccessible(true);
    Selector selector = (Selector) f.get(handler);
    selector.wakeup();

    assertDoesNotThrow(() -> handler.running());
    handler.shutdown();
  }

  /**
   * Tests running() reads UDP data and calls datagramIoHandler.channelRead when no connection found.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() reads UDP data and calls datagramIoHandler.channelRead when no connection found")
  void testRunningWithRealUdpDataCallsChannelRead() throws Exception {
    DatagramIoHandler ioHandler = mock(DatagramIoHandler.class);
    DatagramPacketPolicy policy = mock(DatagramPacketPolicy.class);
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    DataCollection dataCollection = mock(DataCollection.class);

    when(decoder.decode(any(byte[].class))).thenReturn(dataCollection);
    when(policy.applyPolicy(dataCollection)).thenReturn(Pair.of(0, dataCollection));
    when(connectionManager.getConnectionByDatagram(0)).thenReturn(null);

    DatagramReaderHandler udpHandler = new DatagramReaderHandler(
        ByteBuffer.allocate(512), connectionManager, decoder, statistic, ioHandler, policy);
    udpHandler.openDatagramChannels("127.0.0.1", 0, 1);

    Field f = DatagramReaderHandler.class.getDeclaredField("readableSelector");
    f.setAccessible(true);
    Selector selector = (Selector) f.get(udpHandler);
    int port = -1;
    for (SelectionKey key : selector.keys()) {
      if (key.channel() instanceof DatagramChannel dc) {
        port = ((InetSocketAddress) dc.getLocalAddress()).getPort();
        break;
      }
    }

    DatagramChannel sender = DatagramChannel.open();
    sender.send(ByteBuffer.wrap(new byte[]{1, 2, 3}), new InetSocketAddress("127.0.0.1", port));
    sender.close();

    udpHandler.running();

    verify(ioHandler, timeout(1000)).channelRead(any(), any(), any());
    udpHandler.shutdown();
  }

  private DatagramReaderHandler createUdpHandler(DatagramIoHandler ioHandler,
      DatagramPacketPolicy policy, ConnectionManager connectionManager,
      BinaryPacketDecoder decoder, NetworkReaderStatistic statistic,
      DataCollection dataCollection, int conveyId) throws Exception {
    when(decoder.decode(any(byte[].class))).thenReturn(dataCollection);
    when(policy.applyPolicy(dataCollection)).thenReturn(Pair.of(conveyId, dataCollection));
    DatagramReaderHandler udpHandler = new DatagramReaderHandler(
        ByteBuffer.allocate(512), connectionManager, decoder, statistic, ioHandler, policy);
    udpHandler.openDatagramChannels("127.0.0.1", 0, 1);
    return udpHandler;
  }

  private int getUdpPort(DatagramReaderHandler udpHandler) throws Exception {
    Field f = DatagramReaderHandler.class.getDeclaredField("readableSelector");
    f.setAccessible(true);
    Selector selector = (Selector) f.get(udpHandler);
    for (SelectionKey key : selector.keys()) {
      if (key.channel() instanceof DatagramChannel dc) {
        return ((InetSocketAddress) dc.getLocalAddress()).getPort();
      }
    }
    return -1;
  }

  /**
   * Tests running() reads UDP data and calls datagramIoHandler.connectionRead when activated connection found.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() reads UDP data and calls datagramIoHandler.connectionRead when activated connection found")
  void testRunningWithActivatedConnectionCallsConnectionRead() throws Exception {
    DatagramIoHandler ioHandler = mock(DatagramIoHandler.class);
    DatagramPacketPolicy policy = mock(DatagramPacketPolicy.class);
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    DataCollection dataCollection = mock(DataCollection.class);
    Connection connection = mock(ConnectionContext.class);

    DatagramReaderHandler udpHandler = createUdpHandler(
        ioHandler, policy, connectionManager, decoder, statistic, dataCollection, 42);
    when(connectionManager.getConnectionByDatagram(42)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);

    int port = getUdpPort(udpHandler);
    DatagramChannel sender = DatagramChannel.open();
    sender.send(ByteBuffer.wrap(new byte[]{1, 2, 3}), new InetSocketAddress("127.0.0.1", port));
    sender.close();

    udpHandler.running();

    verify(ioHandler, timeout(1000)).connectionRead(connection, dataCollection);
    udpHandler.shutdown();
  }

  /**
   * Tests running() reads UDP data and skips connectionRead when connection is inactive.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() reads UDP data and skips connectionRead when connection is inactive")
  void testRunningWithInactiveConnectionSkipsConnectionRead() throws Exception {
    DatagramIoHandler ioHandler = mock(DatagramIoHandler.class);
    DatagramPacketPolicy policy = mock(DatagramPacketPolicy.class);
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    DataCollection dataCollection = mock(DataCollection.class);
    Connection connection = mock(ConnectionContext.class);

    DatagramReaderHandler udpHandler = createUdpHandler(
        ioHandler, policy, connectionManager, decoder, statistic, dataCollection, 99);
    when(connectionManager.getConnectionByDatagram(99)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(false);

    int port = getUdpPort(udpHandler);
    DatagramChannel sender = DatagramChannel.open();
    sender.send(ByteBuffer.wrap(new byte[]{1, 2, 3}), new InetSocketAddress("127.0.0.1", port));
    sender.close();

    udpHandler.running();

    verify(ioHandler, never()).connectionRead(any(), any());
    udpHandler.shutdown();
  }

  /**
   * Tests readUpdData with Exception from receive calls channelException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("readUpdData with Exception from receive calls channelException")
  void testReadUpdDataWithExceptionFromReceiveCallsChannelException() throws Exception {
    DatagramIoHandler ioHandler = mock(DatagramIoHandler.class);
    DatagramChannel datagramChannel = mock(DatagramChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);

    when(selectionKey.isValid()).thenReturn(true);
    when(selectionKey.isReadable()).thenReturn(true);
    when(datagramChannel.receive(any(ByteBuffer.class))).thenThrow(new IOException("receive failed"));

    DatagramReaderHandler readerHandler = new DatagramReaderHandler(
        ByteBuffer.allocate(512), mock(ConnectionManager.class), mock(BinaryPacketDecoder.class),
        mock(NetworkReaderStatistic.class), ioHandler, mock(DatagramPacketPolicy.class));

    Method method = DatagramReaderHandler.class.getDeclaredMethod(
        "readUpdData", DatagramChannel.class, SelectionKey.class, ByteBuffer.class);
    method.setAccessible(true);
    method.invoke(readerHandler, datagramChannel, selectionKey, ByteBuffer.allocate(512));

    verify(ioHandler, timeout(1000)).channelException(
        any(DatagramSender.class), any(Exception.class));
    readerHandler.shutdown();
  }
}

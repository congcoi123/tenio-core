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

package com.tenio.core.network.zero;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.configuration.SocketConfigurationType;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.ZeroAcceptor;
import com.tenio.core.network.zero.engine.ZeroReader;
import com.tenio.core.network.zero.engine.ZeroWriter;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import java.lang.reflect.Field;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises zero socket impl behavior through {@code testNewInstanceIsZeroSocket}, {@code testGetName}, {@code
 * testSetNameThrows} and related scenarios.
 */
@DisplayName("Unit Test Cases For ZeroSocketImpl")
class ZeroSocketImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    ZeroSocketImplTest() {
    }

  private ZeroSocket socket;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    socket = ZeroSocketImpl.newInstance(EventManager.newInstance());
  }

  /**
   * Tests newInstance returns a ZeroSocket.
   */
  @Test
  @DisplayName("newInstance returns a ZeroSocket")
  void testNewInstanceIsZeroSocket() {
    assertInstanceOf(ZeroSocket.class, socket);
  }

  /**
   * Tests get name.
   */
  @Test
  @DisplayName("getName returns 'zero-socket'")
  void testGetName() {
    assertEquals("zero-socket", socket.getName());
  }

  /**
   * Tests setName throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("setName throws UnsupportedOperationException")
  void testSetNameThrows() {
    assertThrows(UnsupportedOperationException.class, () -> socket.setName("custom"));
  }

  /**
   * Tests isActivated throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("isActivated throws UnsupportedOperationException")
  void testIsActivatedThrows() {
    assertThrows(UnsupportedOperationException.class, () -> socket.isActivated());
  }

  /**
   * Tests start before initialize is a no-op and does not throw.
   */
  @Test
  @DisplayName("start before initialize is a no-op and does not throw")
  void testStartBeforeInitializeIsNoOp() {
    assertDoesNotThrow(() -> socket.start());
  }

  /**
   * Tests shutdown before initialize is a no-op and does not throw.
   */
  @Test
  @DisplayName("shutdown before initialize is a no-op and does not throw")
  void testShutdownBeforeInitializeIsNoOp() {
    assertDoesNotThrow(() -> socket.shutdown());
  }

  /**
   * Tests getMaximumStartingTimeInMilliseconds is non-negative.
   */
  @Test
  @DisplayName("getMaximumStartingTimeInMilliseconds is non-negative")
  void testMaxStartingTime() {
    socket.initialize();
    assertDoesNotThrow(() -> {
      int t = socket.getMaximumStartingTimeInMilliseconds();
      assert t >= 0;
    });
    socket.shutdown();
  }

  /**
   * Tests all setter methods delegate to internal engines without throwing.
   */
  @Test
  @DisplayName("All setter methods delegate to internal engines without throwing")
  void testAllSettersDelegateWithoutThrowing() {
    socket.initialize();
    assertDoesNotThrow(() -> {
      socket.setAcceptorServerAddress("localhost");
      socket.setAcceptorBufferSize(4096);
      socket.setAcceptorWorkerSize(2);
      socket.setReaderBufferSize(2048);
      socket.setReaderWorkerSize(2);
      socket.setWriterBufferSize(1024);
      socket.setWriterWorkerSize(2);
      socket.setConnectionFilter(mock(ConnectionFilter.class));
      socket.setConnectionManager(mock(ConnectionManager.class));
      socket.setNetworkReaderStatistic(mock(NetworkReaderStatistic.class));
      socket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
      socket.setSocketConfigurations(
          new SocketConfiguration("tcp", SocketConfigurationType.TCP, 9090, 8),
          new SocketConfiguration("udp", SocketConfigurationType.UDP, 9091, 4));
      socket.setPacketEncoder(mock(BinaryPacketEncoder.class));
      socket.setPacketDecoder(mock(BinaryPacketDecoder.class));
      socket.setDatagramPacketPolicy(mock(DatagramPacketPolicy.class));
    });
    socket.shutdown();
  }

  /**
   * Tests activate delegates to all internal engines without throwing.
   */
  @Test
  @DisplayName("activate delegates to all internal engines without throwing")
  void testActivateDoesNotThrow() {
    socket.initialize();
    assertDoesNotThrow(() -> socket.activate());
    socket.shutdown();
  }

  /**
   * Tests write with null recipients is a no-op and does not throw.
   */
  @Test
  @DisplayName("write with null recipients is a no-op and does not throw")
  void testWriteWithNullRecipientsIsNoOp() {
    socket.initialize();
    Packet packet = mock(Packet.class);
    when(packet.getRecipients()).thenReturn(null);
    assertDoesNotThrow(() -> socket.write(packet));
    socket.shutdown();
  }

  /**
   * Tests legacy socket rejects independent udp configuration.
   */
  @Test
  void legacySocketRejectsIndependentUdpConfiguration() {
    var udp = new SocketConfiguration("udp", SocketConfigurationType.UDP, 19006, 1);
    assertThrows(IllegalArgumentException.class, () -> socket.setSocketConfigurations(null, udp));
  }

  /**
   * Tests start after initialize calls reader, writer and acceptor start.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("start after initialize calls reader, writer and acceptor start")
  void testStartAfterInitializeCallsSubComponentStarts() throws Exception {
    socket.initialize();

    ZeroReader mockReader = mock(ZeroReader.class);
    ZeroWriter mockWriter = mock(ZeroWriter.class);
    ZeroAcceptor mockAcceptor = mock(ZeroAcceptor.class);

    Field readerField = ZeroSocketImpl.class.getDeclaredField("reader");
    readerField.setAccessible(true);
    readerField.set(socket, mockReader);

    Field writerField = ZeroSocketImpl.class.getDeclaredField("writer");
    writerField.setAccessible(true);
    writerField.set(socket, mockWriter);

    Field acceptorField = ZeroSocketImpl.class.getDeclaredField("acceptor");
    acceptorField.setAccessible(true);
    acceptorField.set(socket, mockAcceptor);

    socket.start();

    verify(mockReader).start();
    verify(mockWriter).start();
    verify(mockAcceptor).start();

    socket.shutdown();
  }
}

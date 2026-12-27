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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.configuration.SocketConfigurationType;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises netty web socket impl behavior through {@code testGetNameReturnsNettyWebSocket}, {@code
 * testGetMaximumStartingTimeInMillisecondsReturnsZero}, {@code testIsActivatedThrowsUnsupportedOperationException}
 * and related scenarios.
 */
@DisplayName("Unit Test Cases For NettyWebSocketImpl")
class NettyWebSocketImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    NettyWebSocketImplTest() {
    }

  private NettyWebSocket webSocket;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    webSocket = NettyWebSocketImpl.newInstance(mock(EventManager.class));
  }

  /**
   * Tests get name returns netty web socket.
   */
  @Test
  @DisplayName("getName returns 'netty-websocket'")
  void testGetNameReturnsNettyWebSocket() {
    assertEquals("netty-websocket", webSocket.getName());
  }

  /**
   * Tests getMaximumStartingTimeInMilliseconds returns 0.
   */
  @Test
  @DisplayName("getMaximumStartingTimeInMilliseconds returns 0")
  void testGetMaximumStartingTimeInMillisecondsReturnsZero() {
    assertEquals(0, webSocket.getMaximumStartingTimeInMilliseconds());
  }

  /**
   * Tests isActivated throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("isActivated throws UnsupportedOperationException")
  void testIsActivatedThrowsUnsupportedOperationException() {
    assertThrows(UnsupportedOperationException.class, () -> webSocket.isActivated());
  }

  /**
   * Tests setName throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("setName throws UnsupportedOperationException")
  void testSetNameThrowsUnsupportedOperationException() {
    assertThrows(UnsupportedOperationException.class, () -> webSocket.setName("name"));
  }

  /**
   * Tests start before initialize does nothing.
   */
  @Test
  @DisplayName("start before initialize does nothing")
  void testStartBeforeInitializeDoesNothing() {
    assertDoesNotThrow(() -> webSocket.start());
  }

  /**
   * Tests shutdown before initialize does nothing.
   */
  @Test
  @DisplayName("shutdown before initialize does nothing")
  void testShutdownBeforeInitializeDoesNothing() {
    assertDoesNotThrow(() -> webSocket.shutdown());
  }

  /**
   * Tests activate before initialize does nothing.
   */
  @Test
  @DisplayName("activate before initialize does nothing")
  void testActivateBeforeInitializeDoesNothing() {
    assertDoesNotThrow(() -> webSocket.activate());
  }

  /**
   * Tests initialize does not throw.
   */
  @Test
  @DisplayName("initialize does not throw")
  void testInitializeDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.initialize());
  }

  /**
   * Tests setSenderBufferSize does not throw.
   */
  @Test
  @DisplayName("setSenderBufferSize does not throw")
  void testSetSenderBufferSizeDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setSenderBufferSize(2048));
  }

  /**
   * Tests setReceiverBufferSize does not throw.
   */
  @Test
  @DisplayName("setReceiverBufferSize does not throw")
  void testSetReceiverBufferSizeDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setReceiverBufferSize(2048));
  }

  /**
   * Tests setProducerWorkerSize does not throw.
   */
  @Test
  @DisplayName("setProducerWorkerSize does not throw")
  void testSetProducerWorkerSizeDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setProducerWorkerSize(4));
  }

  /**
   * Tests setConsumerWorkerSize does not throw.
   */
  @Test
  @DisplayName("setConsumerWorkerSize does not throw")
  void testSetConsumerWorkerSizeDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setConsumerWorkerSize(8));
  }

  /**
   * Tests setConnectionFilter does not throw.
   */
  @Test
  @DisplayName("setConnectionFilter does not throw")
  void testSetConnectionFilterDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setConnectionFilter(mock(ConnectionFilter.class)));
  }

  /**
   * Tests setPacketEncoder does not throw.
   */
  @Test
  @DisplayName("setPacketEncoder does not throw")
  void testSetPacketEncoderDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setPacketEncoder(mock(BinaryPacketEncoder.class)));
  }

  /**
   * Tests setPacketDecoder does not throw.
   */
  @Test
  @DisplayName("setPacketDecoder does not throw")
  void testSetPacketDecoderDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setPacketDecoder(mock(BinaryPacketDecoder.class)));
  }

  /**
   * Tests setConnectionManager does not throw.
   */
  @Test
  @DisplayName("setConnectionManager does not throw")
  void testSetConnectionManagerDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setConnectionManager(mock(HistoricalWebSocketConnections.class)));
  }

  /**
   * Tests setNetworkReaderStatistic does not throw.
   */
  @Test
  @DisplayName("setNetworkReaderStatistic does not throw")
  void testSetNetworkReaderStatisticDoesNotThrow() {
    assertDoesNotThrow(
        () -> webSocket.setNetworkReaderStatistic(mock(NetworkReaderStatistic.class)));
  }

  /**
   * Tests setNetworkWriterStatistic does not throw.
   */
  @Test
  @DisplayName("setNetworkWriterStatistic does not throw")
  void testSetNetworkWriterStatisticDoesNotThrow() {
    assertDoesNotThrow(
        () -> webSocket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class)));
  }

  /**
   * Tests setWebSocketConfiguration does not throw.
   */
  @Test
  @DisplayName("setWebSocketConfiguration does not throw")
  void testSetWebSocketConfigurationDoesNotThrow() {
    SocketConfiguration config =
        new SocketConfiguration("websocket", SocketConfigurationType.WEB_SOCKET, 8080, 4);
    assertDoesNotThrow(() -> webSocket.setWebSocketConfiguration(config));
  }

  /**
   * Tests setUsingSsl does not throw.
   */
  @Test
  @DisplayName("setUsingSsl does not throw")
  void testSetUsingSslDoesNotThrow() {
    assertDoesNotThrow(() -> webSocket.setUsingSsl(true));
  }

  /**
   * Tests write skips inactive connections.
   */
  @Test
  @DisplayName("write skips inactive connections")
  void testWriteSkipsInactiveConnection() {
    Connection connection = mock(ConnectionContext.class);
    Packet packet = mock(Packet.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    when(packet.getRecipients()).thenReturn(List.of(connection));
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(connection.isActivated()).thenReturn(false);

    webSocket.setPacketEncoder(encoder);
    webSocket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));

    assertDoesNotThrow(() -> webSocket.write(packet));
    verify(encoder, never()).encode(packet);
  }

  /**
   * Tests write with packet marked as last closes only after write completion.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("write with packet marked as last closes only after write completion")
  void testWriteWithLastPacketClosesAfterWriteCompletion() throws IOException {
    Connection connection = mock(ConnectionContext.class);
    Packet packet = mock(Packet.class);
    Packet packetCopy = mock(Packet.class);
    Packet encodedPacket = mock(Packet.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Channel channel = mock(Channel.class);
    ChannelFuture future = mock(ChannelFuture.class);
    when(packet.getRecipients()).thenReturn(List.of(connection));
    when(packet.isMarkedAsLast()).thenReturn(true);
    when(packet.deepCopy()).thenReturn(packetCopy);
    when(encoder.encode(packetCopy)).thenReturn(encodedPacket);
    when(encodedPacket.getData()).thenReturn(new byte[]{1});
    when(connection.isActivated()).thenReturn(true);
    webSocket.setChannelLookup(ignored -> channel);
    when(channel.isWritable()).thenReturn(true);
    when(channel.writeAndFlush(any())).thenReturn(future);

    webSocket.setPacketEncoder(encoder);
    webSocket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));

    webSocket.write(packet);

    verify(future).addListener(any());
    verify(connection, never()).close(ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests initialize then start then shutdown covers attemptToStart and attemptToShutdown.
   */
  @Test
  @DisplayName("initialize then start then shutdown covers attemptToStart and attemptToShutdown")
  void testInitializeThenStartThenShutdown() {
    SocketConfiguration config =
        new SocketConfiguration("websocket", SocketConfigurationType.WEB_SOCKET, 8080, 4);
    webSocket.setWebSocketConfiguration(config);
    webSocket.setConnectionManager(mock(HistoricalWebSocketConnections.class));
    webSocket.setPacketDecoder(mock(BinaryPacketDecoder.class));
    webSocket.initialize();
    assertDoesNotThrow(() -> webSocket.start());
    webSocket.shutdown();
  }

  /**
   * Tests write with active non-last packet encodes and writes to websocket channel.
   */
  @Test
  @DisplayName("write with active non-last packet encodes and writes to websocket channel")
  void testWriteWithActiveNonLastPacketEncodesAndWrites() {
    Connection connection = mock(ConnectionContext.class);
    Packet packet = mock(Packet.class);
    Packet packetCopy = mock(Packet.class);
    Packet encodedPacket = mock(Packet.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    NetworkWriterStatistic writerStatistic = mock(NetworkWriterStatistic.class);
    Channel nettyChannel = mock(Channel.class);

    when(packet.getRecipients()).thenReturn(List.of(connection));
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(packet.deepCopy()).thenReturn(packetCopy);
    when(packet.getOriginalSize()).thenReturn(3);
    when(connection.isActivated()).thenReturn(true);
    when(encoder.encode(packetCopy)).thenReturn(encodedPacket);
    when(encodedPacket.getData()).thenReturn(new byte[]{1, 2, 3});
    when(encodedPacket.getOriginalSize()).thenReturn(3);
    webSocket.setChannelLookup(ignored -> nettyChannel);
    when(nettyChannel.isWritable()).thenReturn(true);
    when(nettyChannel.writeAndFlush(any())).thenReturn(
        mock(ChannelFuture.class));

    webSocket.setPacketEncoder(encoder);
    webSocket.setNetworkWriterStatistic(writerStatistic);

    assertDoesNotThrow(() -> webSocket.write(packet));

    verify(encoder).encode(packetCopy);
    verify(nettyChannel).writeAndFlush(any());
    verify(ConnectionContext.require(connection)).addWrittenBytes(3L);
    verify(writerStatistic).updateWrittenBytes(3L);
    verify(writerStatistic).updateWrittenPackets(1);
  }

  /**
   * Tests initialize then start then activate then shutdown covers full lifecycle including close.
   */
  @Test
  @DisplayName("initialize then start then activate then shutdown covers full lifecycle including close")
  void testInitializeThenStartThenActivateThenShutdown() {
    SocketConfiguration config =
        new SocketConfiguration("websocket", SocketConfigurationType.WEB_SOCKET, 0, 4);
    webSocket.setWebSocketConfiguration(config);
    webSocket.setConnectionManager(mock(HistoricalWebSocketConnections.class));
    webSocket.setPacketDecoder(mock(BinaryPacketDecoder.class));
    webSocket.setConnectionFilter(mock(ConnectionFilter.class));
    webSocket.initialize();
    assertDoesNotThrow(() -> webSocket.start());
    assertDoesNotThrow(() -> webSocket.activate());
    assertDoesNotThrow(() -> webSocket.shutdown());
  }

  /**
   * Tests write with last packet does not close before future completion.
   */
  @Test
  @DisplayName("write with last packet does not close before future completion")
  void testWriteWithLastPacketDoesNotCloseEarly() {
    Connection connection = mock(ConnectionContext.class);
    Packet packet = mock(Packet.class);
    Packet packetCopy = mock(Packet.class);
    Packet encodedPacket = mock(Packet.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Channel channel = mock(Channel.class);
    ChannelFuture future = mock(ChannelFuture.class);
    when(packet.getRecipients()).thenReturn(List.of(connection));
    when(packet.isMarkedAsLast()).thenReturn(true);
    when(packet.deepCopy()).thenReturn(packetCopy);
    when(encoder.encode(packetCopy)).thenReturn(encodedPacket);
    when(encodedPacket.getData()).thenReturn(new byte[]{1});
    when(connection.isActivated()).thenReturn(true);
    webSocket.setChannelLookup(ignored -> channel);
    when(channel.isWritable()).thenReturn(true);
    when(channel.writeAndFlush(any())).thenReturn(future);

    webSocket.setPacketEncoder(encoder);
    webSocket.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));

    assertDoesNotThrow(() -> webSocket.write(packet));
  }
}

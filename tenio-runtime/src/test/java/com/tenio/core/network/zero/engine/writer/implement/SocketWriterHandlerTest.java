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

package com.tenio.core.network.zero.engine.writer.implement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.manager.ConnectionTicketsQueueManager;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises socket writer handler behavior through {@code testNewInstanceNotNull}, {@code
 * testNewInstanceIsAbstractWriterHandler}, {@code testSendWithNullSocketChannelSkipsWriting} and related scenarios.
 */
@DisplayName("Unit Test Cases For SocketWriterHandler")
class SocketWriterHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketWriterHandlerTest() {
    }

  private SocketWriterHandler handler;
  private NetworkWriterStatistic writerStatistic;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    handler = SocketWriterHandler.newInstance();
    writerStatistic = mock(NetworkWriterStatistic.class);
    handler.setNetworkWriterStatistic(writerStatistic);
    handler.setConnectionTicketsQueueManager(mock(ConnectionTicketsQueueManager.class));
    handler.allocateBuffer(512);
  }

  /**
   * Tests newInstance creates a non-null SocketWriterHandler.
   */
  @Test
  @DisplayName("newInstance creates a non-null SocketWriterHandler")
  void testNewInstanceNotNull() {
    assertNotNull(handler);
  }

  /**
   * Tests newInstance returns an AbstractWriterHandler.
   */
  @Test
  @DisplayName("newInstance returns an AbstractWriterHandler")
  void testNewInstanceIsAbstractWriterHandler() {
    assertInstanceOf(AbstractWriterHandler.class, handler);
  }

  /**
   * Tests send with null socket channel skips writing and does not throw.
   */
  @Test
  @DisplayName("send with null socket channel skips writing and does not throw")
  void testSendWithNullSocketChannelSkipsWriting() {
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(null);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).clear();
  }

  /**
   * Tests send with closed socket channel skips writing and clears queue.
   */
  @Test
  @DisplayName("send with closed socket channel skips writing and clears queue")
  void testSendWithClosedSocketChannelClearsQueue() {
    var closedChannel = mock(SocketChannel.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(closedChannel);
    when(closedChannel.isOpen()).thenReturn(false);
    when(closedChannel.isConnected()).thenReturn(false);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).clear();
  }

  /**
   * Tests send with null packet encoder does not throw when channel is null.
   */
  @Test
  @DisplayName("send with null packet encoder does not throw when channel is null")
  void testSendWithNullEncoderDoesNotThrowForNullChannel() {
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(null);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
  }

  /**
   * Tests send with empty packet data removes packet from queue.
   */
  @Test
  @DisplayName("send with empty packet data removes packet from queue")
  void testSendWithEmptyDataRemovesPacketFromQueue() {
    SocketChannel channel = mock(SocketChannel.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[0]);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).take();
  }

  /**
   * Tests send successfully writes all data, updates statistics and removes packet from queue.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send successfully writes all data, updates statistics and removes packet from queue")
  void testSendSuccessfullyWritesAllData() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenReturn(3);
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).take();
    verify(writerStatistic).updateWrittenPackets(1);
  }

  /**
   * Tests send with last packet closes connection after writing.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with last packet closes connection after writing")
  void testSendWithLastPacketClosesConnection() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenReturn(3);
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(packet.isMarkedAsLast()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests send with IOException clears queue and closes connection if activated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with IOException clears queue and closes connection if activated")
  void testSendWithIOExceptionClearsQueueAndClosesConnection() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenThrow(new IOException("write error"));
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).clear();
  }

  /**
   * Tests send with null channel and activated connection closes connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with null channel and activated connection closes connection")
  void testSendWithNullChannelAndActivatedConnectionClosesConnection() throws Exception {
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(null);
    when(connection.isActivated()).thenReturn(true);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).clear();
    verify(connection).close(ConnectionDisconnectMode.LOST_IN_WRITTEN, PlayerDisconnectMode.CONNECTION_LOST);
  }

  /**
   * Tests send with fragmented non-empty packet uses fragment buffer data.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with fragmented non-empty packet uses fragment buffer data")
  void testSendWithFragmentedNonEmptyPacketUsesFragmentBuffer() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(true);
    when(packet.getFragmentBuffer()).thenReturn(new byte[]{9, 8, 7});
    when(channel.write(any(ByteBuffer.class))).thenReturn(3);
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).take();
  }

  /**
   * Tests send with partial write sets fragment buffer on the packet.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with partial write sets fragment buffer on the packet")
  void testSendWithPartialWriteSetsFragmentBuffer() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3, 4, 5});
    when(channel.write(any(ByteBuffer.class))).thenAnswer(inv -> {
      ByteBuffer buf = inv.getArgument(0);
      int written = 2;
      buf.position(buf.position() + written);
      return written;
    });
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(packet).setFragmentBuffer(any(byte[].class));
  }

  /**
   * Tests send with IOException and activated connection closes connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with IOException and activated connection closes connection")
  void testSendWithIOExceptionAndActivatedConnectionClosesConnection() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenThrow(new IOException("write error"));
    when(connection.isActivated()).thenReturn(true);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(connection).close(ConnectionDisconnectMode.LOST_IN_WRITTEN, PlayerDisconnectMode.CONNECTION_LOST);
  }

  /**
   * Tests send removes OP_WRITE from interest ops when buffer is fully consumed.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send removes OP_WRITE from interest ops when buffer is fully consumed")
  void testSendRemovesOpWriteWhenBufferFullyConsumed() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    // Consume entire buffer so hasRemaining() returns false
    when(channel.write(any(ByteBuffer.class))).thenAnswer(inv -> {
      ByteBuffer buf = inv.getArgument(0);
      int remaining = buf.remaining();
      buf.position(buf.limit());
      return remaining;
    });
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    // Return OP_READ | OP_WRITE so the "remove OP_WRITE" branch is taken
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ | SelectionKey.OP_WRITE);
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(selectionKey).interestOps(SelectionKey.OP_READ); // OP_WRITE removed
  }

  /**
   * Tests send with IOException on write and connection.close() also throws does not propagate.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with IOException on write and connection.close() also throws does not propagate")
  void testSendWithIOExceptionOnWriteAndConnectionCloseAlsoThrows() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenThrow(new IOException("write error"));
    when(connection.isActivated()).thenReturn(true);
    doThrow(new IOException("close error")).when(connection)
        .close(ConnectionDisconnectMode.LOST_IN_WRITTEN, PlayerDisconnectMode.CONNECTION_LOST);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
  }

  /**
   * Tests send adds connection back to tickets queue when queue is not empty.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send adds connection back to tickets queue when queue is not empty")
  void testSendAddsConnectionBackToTicketsQueue() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);
    ConnectionTicketsQueueManager queueManager = mock(ConnectionTicketsQueueManager.class);
    BlockingQueue<Connection> connectionQueue = new LinkedBlockingQueue<>();

    handler.setPacketEncoder(encoder);
    handler.setConnectionTicketsQueueManager(queueManager);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenReturn(3);
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(connection.isActivated()).thenReturn(true);
    when(connection.getId()).thenReturn(1L);
    when(outboundQueue.isSnapshotEmpty()).thenReturn(false);
    when(queueManager.getQueueByElementId(1L)).thenReturn(connectionQueue);

    handler.send(outboundQueue, connection, packet);

    assertTrue(connectionQueue.contains(connection));
  }

  /**
   * Tests send with null channel, active connection, and IOException on close does not throw.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with null channel, active connection, and IOException on close does not throw")
  void testSendWithNullChannelActiveConnectionCloseIOExceptionDoesNotThrow() throws Exception {
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(null);
    when(connection.isActivated()).thenReturn(true);
    doThrow(new IOException("close failed")).when(connection)
        .close(ConnectionDisconnectMode.LOST_IN_WRITTEN, PlayerDisconnectMode.CONNECTION_LOST);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
  }

  /**
   * Tests send with last packet and IOException on connection.close does not throw.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with last packet and IOException on connection.close does not throw")
  void testSendWithLastPacketAndConnectionCloseIOExceptionDoesNotThrow() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(channel.write(any(ByteBuffer.class))).thenAnswer(inv -> {
      ByteBuffer buf = inv.getArgument(0);
      int remaining = buf.remaining();
      buf.position(buf.limit());
      return remaining;
    });
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(packet.isMarkedAsLast()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    doThrow(new IOException("close failed")).when(connection)
        .close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
  }

  /**
   * Tests send with data larger than buffer reallocates buffer and writes successfully.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with data larger than buffer reallocates buffer and writes successfully")
  void testSendWithLargeDataReallocatesBuffer() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey selectionKey = mock(SelectionKey.class);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection connection = mock(HistoricalConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.isConnected()).thenReturn(true);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.isFragmented()).thenReturn(false);
    when(packet.getData()).thenReturn(new byte[600]); // 600 > 512 (default buffer)
    when(channel.write(any(ByteBuffer.class))).thenAnswer(inv -> {
      ByteBuffer buf = inv.getArgument(0);
      int remaining = buf.remaining();
      buf.position(buf.limit());
      return remaining;
    });
    when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(selectionKey);
    when(selectionKey.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(packet.isMarkedAsLast()).thenReturn(false);
    when(connection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, connection, packet));
    verify(outboundQueue).take();
    verify(writerStatistic).updateWrittenPackets(1);
  }
}

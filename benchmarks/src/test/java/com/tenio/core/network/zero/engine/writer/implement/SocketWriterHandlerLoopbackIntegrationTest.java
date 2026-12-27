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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.implement.ZeroWriterImpl;
import com.tenio.core.network.zero.engine.manager.ConnectionTicketsQueueManager;
import com.tenio.core.network.zero.engine.writer.WriterHandler;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.exceptions.verification.WantedButNotInvoked;

/**
 * Exercises socket writer handler loopback integration behavior through {@code
 * partialWriteRetainsPacketAndEnablesWriteInterest}, {@code partialWritesResumeAndCompleteWithExactAccounting},
 * {@code remoteCloseDuringPartialWriteDoesNotAcknowledgePacket} and related scenarios.
 */
@DisplayName("Production TCP writer loopback integration")
class SocketWriterHandlerLoopbackIntegrationTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketWriterHandlerLoopbackIntegrationTest() {
    }

  /**
   * Tests real non-blocking socket preserves remainder and requests OP_WRITE.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("real non-blocking socket preserves remainder and requests OP_WRITE")
  void partialWriteRetainsPacketAndEnablesWriteInterest() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel client = SocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      client.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        server.setOption(StandardSocketOptions.SO_SNDBUF, 1024);
        SelectionKey key = server.register(selector, SelectionKey.OP_READ);

        Connection connection = mock(HistoricalConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        ConnectionTicketsQueueManager tickets = mock(ConnectionTicketsQueueManager.class);

        byte[] payload = new byte[4 * 1024 * 1024];
        Arrays.fill(payload, (byte) 0x5a);
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(server);
        when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(key);
        when(connection.isActivated()).thenReturn(true);
        when(encoder.encode(packet)).thenReturn(packet);
        when(packet.isFragmented()).thenReturn(false);
        when(packet.getData()).thenReturn(payload);
        when(packet.isMarkedAsLast()).thenReturn(false);

        SocketWriterHandler handler = SocketWriterHandler.newInstance();
        handler.setPacketEncoder(encoder);
        handler.setNetworkWriterStatistic(statistic);
        handler.setConnectionTicketsQueueManager(tickets);
        handler.allocateBuffer(1024);

        handler.send(queue, connection, packet);

        assertTrue(key.isValid());
        assertTrue((key.interestOps() & SelectionKey.OP_WRITE) != 0,
            "partial write must request selector write readiness");
        verify(packet).setFragmentBuffer(any(byte[].class));
        verify(queue, never()).take();
      }
    }
  }

  /**
   * Tests partial writes resume in order and account bytes only once per actual write.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("partial writes resume in order and account bytes only once per actual write")
  void partialWritesResumeAndCompleteWithExactAccounting() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel client = SocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      client.connect((InetSocketAddress) listener.getLocalAddress());
      client.configureBlocking(false);
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        server.setOption(StandardSocketOptions.SO_SNDBUF, 1024);
        SelectionKey key = server.register(selector, SelectionKey.OP_READ);

        Connection connection = mock(HistoricalConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        ConnectionTicketsQueueManager tickets = mock(ConnectionTicketsQueueManager.class);
        @SuppressWarnings("unchecked")
        BlockingQueue<Connection> ticketQueue = mock(BlockingQueue.class);

        byte[] expected = new byte[2 * 1024 * 1024];
        for (int i = 0; i < expected.length; i++) {
          expected[i] = (byte) (i * 31);
        }
        AtomicReference<byte[]> remainder = new AtomicReference<>();
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(server);
        when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(key);
        when(connection.isActivated()).thenReturn(true);
        when(connection.getId()).thenReturn(41L);
        when(encoder.encode(packet)).thenReturn(packet);
        when(packet.isFragmented()).thenAnswer(invocation -> remainder.get() != null);
        when(packet.getFragmentBuffer()).thenAnswer(invocation -> remainder.get());
        Mockito.doAnswer(invocation -> {
          remainder.set(invocation.getArgument(0));
          return null;
        }).when(packet).setFragmentBuffer(nullable(byte[].class));
        when(packet.getData()).thenReturn(expected);
        when(packet.isMarkedAsLast()).thenReturn(false);
        when(queue.isSnapshotEmpty()).thenReturn(true);
        when(tickets.getQueueByElementId(41L)).thenReturn(ticketQueue);

        SocketWriterHandler handler = SocketWriterHandler.newInstance();
        handler.setPacketEncoder(encoder);
        handler.setNetworkWriterStatistic(statistic);
        handler.setConnectionTicketsQueueManager(tickets);
        handler.allocateBuffer(1024);

        handler.send(queue, connection, packet);
        assertTrue(remainder.get() != null, "first write should leave a fragment under backpressure");
        assertTrue((key.interestOps() & SelectionKey.OP_WRITE) != 0,
            "partial write must enable OP_WRITE");

        byte[] received = resumeAndRead(client, key, expected.length, remainder,
            () -> handler.send(queue, connection, packet));

        assertEquals(null, remainder.get(), "all fragment bytes must eventually be written");
        assertArrayEquals(expected, received);
        verify(queue).take();
        ArgumentCaptor<Long> byteCounts = ArgumentCaptor.forClass(Long.class);
        verify(statistic, atLeastOnce()).updateWrittenBytes(byteCounts.capture());
        assertTrue(byteCounts.getAllValues().size() > 1,
            "the constrained socket should require multiple write attempts");
        assertEquals(expected.length,
            byteCounts.getAllValues().stream().mapToLong(Long::longValue).sum());
        verify(statistic).updateWrittenPackets(1);
        ArgumentCaptor<Long> connectionByteCounts = ArgumentCaptor.forClass(Long.class);
        verify(ConnectionContext.require(connection), atLeastOnce()).addWrittenBytes(connectionByteCounts.capture());
        assertEquals(expected.length,
            connectionByteCounts.getAllValues().stream().mapToLong(Long::longValue).sum());
        assertFalse((key.interestOps() & SelectionKey.OP_WRITE) != 0,
            "OP_WRITE must be removed after the packet is fully written");
        verify(encoder).encode(packet);
      }
    }
  }

  /**
   * Tests remote close during a partial write never acknowledges the incomplete packet.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("remote close during a partial write never acknowledges the incomplete packet")
  void remoteCloseDuringPartialWriteDoesNotAcknowledgePacket() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel client = SocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      client.connect((InetSocketAddress) listener.getLocalAddress());
      client.configureBlocking(false);
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        server.setOption(StandardSocketOptions.SO_SNDBUF, 1024);
        SelectionKey key = server.register(selector, SelectionKey.OP_READ);

        Connection connection = mock(HistoricalConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        byte[] expected = new byte[4 * 1024 * 1024];
        Arrays.fill(expected, (byte) 0x6d);
        AtomicReference<byte[]> remainder = new AtomicReference<>();
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(server);
        when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(key);
        when(connection.isActivated()).thenReturn(true);
        when(packet.isFragmented()).thenAnswer(invocation -> remainder.get() != null);
        when(packet.getFragmentBuffer()).thenAnswer(invocation -> remainder.get());
        when(packet.getData()).thenReturn(expected);
        Mockito.doAnswer(invocation -> {
          remainder.set(invocation.getArgument(0));
          return null;
        }).when(packet).setFragmentBuffer(nullable(byte[].class));
        when(encoder.encode(packet)).thenReturn(packet);

        SocketWriterHandler handler = SocketWriterHandler.newInstance();
        handler.setPacketEncoder(encoder);
        handler.setNetworkWriterStatistic(statistic);
        handler.allocateBuffer(1024);

        handler.send(queue, connection, packet);
        assertTrue(remainder.get() != null, "initial write must leave an unsent fragment");
        assertTrue((key.interestOps() & SelectionKey.OP_WRITE) != 0);

        // Closing the peer with unsent bytes forces the next production write to fail.
        client.close();
        for (int attempt = 0; attempt < 100; attempt++) {
          handler.send(queue, connection, packet);
          try {
            verify(connection).close(ConnectionDisconnectMode.LOST_IN_WRITTEN,
                PlayerDisconnectMode.CONNECTION_LOST);
            break;
          } catch (WantedButNotInvoked ignored) {
            Thread.yield();
          }
        }

        verify(connection).close(ConnectionDisconnectMode.LOST_IN_WRITTEN,
            PlayerDisconnectMode.CONNECTION_LOST);
        verify(queue).clear();
        verify(queue, never()).take();
        verify(statistic, never()).updateWrittenPackets(1);
        verify(encoder).encode(packet);
        assertTrue(remainder.get() != null,
            "failed packet remains unacknowledged; connection teardown owns its discarded fragment");
      }
    }
  }

  /**
   * Tests writer ticket dispatch keeps a final packet open through partial writes.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("writer ticket dispatch keeps a final packet open through partial writes")
  void finalPacketClosesOnlyAfterItsLastFragmentIsDelivered() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel client = SocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      client.connect((InetSocketAddress) listener.getLocalAddress());
      client.configureBlocking(false);
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        server.setOption(StandardSocketOptions.SO_SNDBUF, 1024);
        SelectionKey key = server.register(selector, SelectionKey.OP_READ);

        Connection connection = mock(HistoricalConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        byte[] expected = new byte[2 * 1024 * 1024];
        for (int i = 0; i < expected.length; i++) {
          expected[i] = (byte) (i * 13 + 7);
        }
        AtomicReference<byte[]> remainder = new AtomicReference<>();
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(server);
        when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(key);
        when(connection.isActivated()).thenReturn(true);
        when(connection.getId()).thenReturn(73L);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.isSnapshotEmpty()).thenReturn(false);
        when(queue.peek()).thenReturn(packet);
        when(packet.isStream()).thenReturn(true);
        when(packet.isDatagram()).thenReturn(false);
        when(packet.isMarkedAsLast()).thenReturn(true);
        when(packet.isFragmented()).thenAnswer(invocation -> remainder.get() != null);
        when(packet.getFragmentBuffer()).thenAnswer(invocation -> remainder.get());
        when(packet.getData()).thenReturn(expected);
        Mockito.doAnswer(invocation -> {
          remainder.set(invocation.getArgument(0));
          return null;
        }).when(packet).setFragmentBuffer(nullable(byte[].class));
        when(encoder.encode(packet)).thenReturn(packet);

        ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.initialize();
        writer.setPacketEncoder(encoder);
        writer.setNetworkWriterStatistic(statistic);
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.put(packet)).thenReturn(OutboundQueue.Admission.ENQUEUED);
        writer.enqueuePacket(packet);

        Field managerField = ZeroWriterImpl.class.getDeclaredField("connectionTicketsQueueManager");
        managerField.setAccessible(true);
        ConnectionTicketsQueueManager manager = (ConnectionTicketsQueueManager) managerField.get(writer);
        @SuppressWarnings("unchecked")
        BlockingQueue<Connection> tickets = (BlockingQueue<Connection>) manager.getQueueByElementId(73L);
        assertEquals(connection, tickets.poll(), "accepted final packet must be scheduled");

        SocketWriterHandler handler = SocketWriterHandler.newInstance();
        handler.setPacketEncoder(encoder);
        handler.setNetworkWriterStatistic(statistic);
        handler.setConnectionTicketsQueueManager(manager);
        handler.allocateBuffer(1024);
        Method process = ZeroWriterImpl.class.getDeclaredMethod("processConnectionQueue",
            Connection.class, WriterHandler.class,
            WriterHandler.class);
        process.setAccessible(true);

        var datagramHandler = mock(WriterHandler.class);
        process.invoke(writer, connection, handler, datagramHandler);
        assertTrue(remainder.get() != null, "final packet must remain queued while partially written");
        assertTrue((key.interestOps() & SelectionKey.OP_WRITE) != 0);
        verify(connection, never()).close(ConnectionDisconnectMode.CLIENT_REQUEST,
            PlayerDisconnectMode.CLIENT_REQUEST);
        verify(queue, never()).take();

        byte[] received = resumeAndRead(client, key, expected.length, remainder,
            () -> process.invoke(writer, connection, handler, datagramHandler));

        assertEquals(null, remainder.get(), "final fragment must be fully delivered");
        assertArrayEquals(expected, received);
        verify(queue).take();
        verify(queue).clear();
        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
            PlayerDisconnectMode.CLIENT_REQUEST);
        assertFalse((key.interestOps() & SelectionKey.OP_WRITE) != 0,
            "write interest must be removed before final close");
        verify(encoder).encode(packet);
        writer.shutdown();
      }
    }
  }

  /**
   * Test retry write used by {@code SocketWriterHandlerLoopbackIntegrationTest}, with {@code run} operations.
   */
  @FunctionalInterface
  private interface RetryWrite {
    void run() throws Exception;
  }

  private static byte[] resumeAndRead(SocketChannel client, SelectionKey serverKey,
                                     int expectedLength, AtomicReference<byte[]> remainder,
                                     RetryWrite retry) throws Exception {
    Selector selector = serverKey.selector();
    SelectionKey clientKey = client.register(selector, SelectionKey.OP_READ);
    var received = new ByteArrayOutputStream(expectedLength);
    ByteBuffer readBuffer = ByteBuffer.allocate(16 * 1024);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while ((remainder.get() != null || received.size() < expectedLength)
        && System.nanoTime() - deadline < 0) {
      selector.select(50);
      var selected = selector.selectedKeys();
      boolean readable = selected.contains(clientKey) && clientKey.isValid() && clientKey.isReadable();
      boolean writable = selected.contains(serverKey) && serverKey.isValid() && serverKey.isWritable();
      selected.clear();
      if (readable) {
        int count;
        while ((count = client.read(readBuffer)) > 0) {
          received.write(readBuffer.array(), 0, count);
          assertTrue(received.size() <= expectedLength, "writer sent duplicate bytes");
          readBuffer.clear();
        }
        if (count < 0) {
          clientKey.cancel();
          assertEquals(expectedLength, received.size(), "peer closed before the full payload arrived");
        }
      }
      if (writable && remainder.get() != null) {
        retry.run();
      }
    }
    assertEquals(expectedLength, received.size(), "full payload must reach the peer before timeout");
    return received.toByteArray();
  }
}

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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.implement.ZeroWriterImpl;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.network.zero.handler.SocketIoHandler;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises socket reader writer retry loopback integration behavior through {@code
 * selectorReadinessRetriesPartialPacketToCompletion}.
 */
@DisplayName("Selector-driven legacy writer retry loopback integration")
class SocketReaderWriterRetryLoopbackIntegrationTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketReaderWriterRetryLoopbackIntegrationTest() {
    }

  /**
   * Tests real writable selection events retry a partial packet through writer workers.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("real writable selection events retry a partial packet through writer workers")
  void selectorReadinessRetriesPartialPacketToCompletion() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel peer = SocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      peer.configureBlocking(false);
      peer.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        if (!peer.isConnected()) {
          peer.finishConnect();
        }
        server.configureBlocking(false);
        server.setOption(StandardSocketOptions.SO_SNDBUF, 1024);

        Connection connection = mock(HistoricalConnectionContext.class);
        ConnectionManager connectionManager = mock(HistoricalSocketConnections.Manager.class);
        SocketIoHandler socketIoHandler = mock(SocketIoHandler.class);
        NetworkReaderStatistic readerStatistic = mock(NetworkReaderStatistic.class);
        NetworkWriterStatistic writerStatistic = mock(NetworkWriterStatistic.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        AtomicReference<SelectionKey> keyRef = new AtomicReference<>();
        AtomicReference<byte[]> remainder = new AtomicReference<>();
        AtomicBoolean completed = new AtomicBoolean();

        byte[] expected = new byte[2 * 1024 * 1024];
        for (int i = 0; i < expected.length; i++) {
          expected[i] = (byte) (i * 31);
        }

        when(connection.getId()).thenReturn(0L);
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(server);
        when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenAnswer(invocation -> keyRef.get());
        when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(server)).thenReturn(connection);
        when(outboundQueue.peek()).thenAnswer(invocation -> completed.get() ? null : packet);
        when(outboundQueue.isSnapshotEmpty()).thenAnswer(invocation -> completed.get());
        when(outboundQueue.put(packet)).thenReturn(OutboundQueue.Admission.ENQUEUED);
        Mockito.doAnswer(invocation -> {
          completed.set(true);
          return packet;
        }).when(outboundQueue).take();
        Mockito.doAnswer(invocation -> {
          completed.set(true);
          return null;
        }).when(outboundQueue).clear();
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(packet.isStream()).thenReturn(true);
        when(packet.isFragmented()).thenAnswer(invocation -> remainder.get() != null);
        when(packet.getFragmentBuffer()).thenAnswer(invocation -> remainder.get());
        Mockito.doAnswer(invocation -> {
          remainder.set(invocation.getArgument(0));
          return null;
        }).when(packet).setFragmentBuffer(any(byte[].class));
        Mockito.doAnswer(invocation -> {
          remainder.set(null);
          return null;
        }).when(packet).setFragmentBuffer(null);
        when(packet.getData()).thenReturn(expected);
        when(packet.isMarkedAsLast()).thenReturn(false);
        when(encoder.encode(packet)).thenReturn(packet);

        ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setThreadPoolSize(1);
        writer.setMaxBufferSize(1024);
        writer.setNetworkWriterStatistic(writerStatistic);
        writer.setPacketEncoder(encoder);
        writer.initialize();

        SocketReaderHandler reader = new SocketReaderHandler(
            ByteBuffer.allocate(1024), connectionManager, readerStatistic, socketIoHandler, writer);
        AtomicBoolean stopSelector = new AtomicBoolean();
        Thread selectorThread = null;
        try {
          reader.registerClientSocketChannel(server, (key, registration) -> keyRef.set(key),
              () -> { throw new AssertionError("loopback channel registration failed"); });
          reader.running(); // process pending channel registration and install paired retry lifecycle
          assertNotNull(keyRef.get());

          writer.start();
          writer.activate();
          selectorThread = Thread.ofPlatform().name("test-writable-selector").start(() -> {
            while (!stopSelector.get()) {
              try {
                reader.running();
              } catch (RuntimeException selectorClosedDuringTestShutdown) {
                if (!stopSelector.get()) {
                  throw selectorClosedDuringTestShutdown;
                }
              }
            }
          });
          writer.enqueuePacket(packet);

          ByteBuffer received = ByteBuffer.allocate(expected.length);
          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
          while (received.hasRemaining() && System.nanoTime() < deadline) {
            int count = peer.read(received);
            if (count == 0) {
              Thread.sleep(1);
            }
          }

          assertEquals(expected.length, received.position(),
              "selector-driven retry should deliver the complete payload before timeout");
          assertArrayEquals(expected, Arrays.copyOf(received.array(), received.position()));
          assertTrue(completed.get(), "the outbound packet should be acknowledged exactly once");
          assertNull(remainder.get(), "completed writes must clear retained fragment bytes");
          verify(encoder).encode(packet);
          verify(outboundQueue).take();
          verify(outboundQueue, never()).clear();
          verify(connection, never()).close(any(), any());
        } finally {
          stopSelector.set(true);
          if (selectorThread != null) {
            reader.shutdown();
            selectorThread.join(TimeUnit.SECONDS.toMillis(3));
          } else {
            reader.shutdown();
          }
          writer.shutdown();
        }
      }
    }
  }
}

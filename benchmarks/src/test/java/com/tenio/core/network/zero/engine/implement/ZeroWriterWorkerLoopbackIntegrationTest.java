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

package com.tenio.core.network.zero.engine.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.manager.ConnectionTicketsQueueManager;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import com.tenio.core.transport.channel.LegacyWritableRetryScheduler;
import java.net.InetSocketAddress;
import java.net.StandardSocketOptions;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises zero writer worker loopback integration behavior through {@code
 * workerConsumesTicketAndDispatchesPartialWrite}, {@code multiWorkerShutdownInvalidatesPendingRetryRegistrations},
 * {@code shutdownWaitsForInFlightWorkerRetryCallback} and related scenarios.
 */
@DisplayName("ZeroWriter worker loopback integration")
class ZeroWriterWorkerLoopbackIntegrationTest {

    /**
     * Creates a test instance for JUnit.
     */
    ZeroWriterWorkerLoopbackIntegrationTest() {
    }

  /**
   * Tests worker consumes the real connection ticket and dispatches a partial TCP write.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("worker consumes the real connection ticket and dispatches a partial TCP write")
  void workerConsumesTicketAndDispatchesPartialWrite() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel client = SocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      client.configureBlocking(false);
      client.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        server.setOption(StandardSocketOptions.SO_SNDBUF, 1024);
        SelectionKey key = server.register(selector, SelectionKey.OP_READ);

        Connection connection = mock(HistoricalConnectionContext.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        byte[] payload = new byte[4 * 1024 * 1024];
        Arrays.fill(payload, (byte) 0x6d);
        AtomicReference<byte[]> remainder = new AtomicReference<>();

        when(connection.getId()).thenReturn(0L);
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(HistoricalConnectionContext.require(connection).fetchSocketChannel()).thenReturn(server);
        when(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey()).thenReturn(key);
        when(outboundQueue.put(packet)).thenReturn(OutboundQueue.Admission.ENQUEUED);
        when(outboundQueue.isSnapshotEmpty()).thenReturn(false);
        when(outboundQueue.peek()).thenReturn(packet);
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
        when(packet.getData()).thenReturn(payload);
        when(packet.isMarkedAsLast()).thenReturn(false);
        when(encoder.encode(packet)).thenReturn(packet);

        ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setThreadPoolSize(1);
        writer.setMaxBufferSize(1024);
        writer.setNetworkWriterStatistic(statistic);
        writer.setPacketEncoder(encoder);
        writer.initialize();
        try {
          writer.start();
          writer.activate();
          writer.enqueuePacket(packet);

          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
          while (remainder.get() == null && System.nanoTime() < deadline) {
            Thread.sleep(5);
          }

          assertNotNull(remainder.get(), "worker should attempt the socket write and retain its remainder");
          assertTrue((key.interestOps() & SelectionKey.OP_WRITE) != 0,
              "production writer should request OP_WRITE for the pending remainder");
          assertFalse(remainder.get().length == 0, "pending fragment must contain unsent bytes");
          verify(encoder).encode(packet);
          verify(outboundQueue, never()).take();
          verify(connection, never()).close(any(), any());

          ConnectionTicketsQueueManager manager = getTicketManager(writer);
          assertTrue(manager.getQueueByElementId(0L).isEmpty(),
              "the worker must consume the scheduled ticket before dispatch");
        } finally {
          writer.shutdown();
        }
      }
    }
  }

  /**
   * Tests multi-worker shutdown invalidates pending retry registrations.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("multi-worker shutdown invalidates pending retry registrations")
  void multiWorkerShutdownInvalidatesPendingRetryRegistrations() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      var channels = new ArrayList<SocketChannel>();
      var keys = new ArrayList<SelectionKey>();
      try {
        for (int i = 0; i < 3; i++) {
          SocketChannel client = SocketChannel.open();
          client.connect((InetSocketAddress) listener.getLocalAddress());
          SocketChannel server = listener.accept();
          server.configureBlocking(false);
          channels.add(client);
          channels.add(server);
          keys.add(server.register(selector, SelectionKey.OP_READ));
        }

        ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setThreadPoolSize(3);
        writer.setMaxBufferSize(1024);
        writer.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
        writer.setPacketEncoder(mock(BinaryPacketEncoder.class));
        writer.initialize();
        try {
          for (int i = 0; i < keys.size(); i++) {
            Connection connection = mock(HistoricalConnectionContext.class);
            when(connection.getId()).thenReturn((long) i);
            writer.registerWritableRetry(keys.get(i), i + 1L, connection);
            assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
                writer.signalWritableRetry(keys.get(i), i + 1L));
          }
          assertEquals(3, getRetryScheduler(writer).pendingCount());

          writer.start();
          writer.activate();
          writer.shutdown();

          for (int i = 0; i < keys.size(); i++) {
            assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE,
                writer.signalWritableRetry(keys.get(i), i + 1L),
                "shutdown must fence every pending registration");
          }
          assertTrue(getRetryScheduler(writer) == null || getRetryScheduler(writer).isShutdown());
        } finally {
          writer.shutdown();
        }
      } finally {
        for (SocketChannel channel : channels) {
          channel.close();
        }
      }
    }
  }

  /**
   * Tests writer shutdown waits for a retry callback executing on a worker.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("writer shutdown waits for a retry callback executing on a worker")
  void shutdownWaitsForInFlightWorkerRetryCallback() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel client = SocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      client.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        SelectionKey key = server.register(selector, SelectionKey.OP_READ);
        var callbackEntered = new CountDownLatch(1);
        var releaseCallback = new CountDownLatch(1);
        Connection connection = mock(HistoricalConnectionContext.class);
        when(connection.getId()).thenAnswer(invocation -> {
          callbackEntered.countDown();
          if (!releaseCallback.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("test did not release worker callback");
          }
          return 0L;
        });

        ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setThreadPoolSize(1);
        writer.setMaxBufferSize(1024);
        writer.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
        writer.setPacketEncoder(mock(BinaryPacketEncoder.class));
        writer.initialize();
        Thread shutdownThread = null;
        try {
          writer.registerWritableRetry(key, 77L, connection);
          writer.start();
          writer.activate();
          assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
              writer.signalWritableRetry(key, 77L));
          assertTrue(callbackEntered.await(5, TimeUnit.SECONDS),
              "retry callback should execute on the production writer worker");

          shutdownThread = new Thread(writer::shutdown, "test-writer-shutdown");
          shutdownThread.start();
          Thread.sleep(100);
          assertTrue(shutdownThread.isAlive(),
              "shutdown must wait while the worker callback is in flight");
        } finally {
          releaseCallback.countDown();
          if (shutdownThread != null) {
            shutdownThread.join(5000);
            assertFalse(shutdownThread.isAlive(), "shutdown should finish after callback release");
          }
          writer.shutdown();
        }
      }
    }
  }

  /**
   * Tests multi-worker shutdown waits for all concurrently in-flight retry callbacks.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("multi-worker shutdown waits for all concurrently in-flight retry callbacks")
  void multiWorkerShutdownWaitsForConcurrentInFlightCallbacks() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      var channels = new ArrayList<SocketChannel>();
      var keys = new ArrayList<SelectionKey>();
      var callbackEntered = new CountDownLatch(3);
      var releaseCallbacks = new CountDownLatch(1);
      try {
        for (int i = 0; i < 3; i++) {
          SocketChannel client = SocketChannel.open();
          client.connect((InetSocketAddress) listener.getLocalAddress());
          SocketChannel server = listener.accept();
          server.configureBlocking(false);
          channels.add(client);
          channels.add(server);
          keys.add(server.register(selector, SelectionKey.OP_READ));
        }

        ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setThreadPoolSize(3);
        writer.setMaxBufferSize(1024);
        writer.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
        writer.setPacketEncoder(mock(BinaryPacketEncoder.class));
        writer.initialize();
        Thread shutdownThread = null;
        try {
          for (int i = 0; i < 3; i++) {
            Connection connection = mock(HistoricalConnectionContext.class);
            when(connection.getId()).thenAnswer(invocation -> {
              callbackEntered.countDown();
              if (!releaseCallbacks.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test did not release concurrent callbacks");
              }
              return invocation.getMock().hashCode() & 0x7fffffff;
            });
            writer.registerWritableRetry(keys.get(i), i + 101L, connection);
          }
          writer.start();
          writer.activate();
          for (int i = 0; i < 3; i++) {
            assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
                writer.signalWritableRetry(keys.get(i), i + 101L));
          }
          assertTrue(callbackEntered.await(5, TimeUnit.SECONDS),
              "all worker callbacks should enter concurrently");

          shutdownThread = new Thread(writer::shutdown, "test-multi-worker-shutdown");
          shutdownThread.start();
          Thread.sleep(100);
          assertTrue(shutdownThread.isAlive(),
              "shutdown must wait while multiple worker callbacks are in flight");
        } finally {
          releaseCallbacks.countDown();
          if (shutdownThread != null) {
            shutdownThread.join(5000);
            assertFalse(shutdownThread.isAlive(), "shutdown should finish after all callbacks release");
          }
          writer.shutdown();
        }
      } finally {
        for (SocketChannel channel : channels) {
          channel.close();
        }
      }
    }
  }

  private LegacyWritableRetryScheduler getRetryScheduler(ZeroWriterImpl writer) throws Exception {
    var field = ZeroWriterImpl.class.getDeclaredField("writableRetryScheduler");
    field.setAccessible(true);
    return (LegacyWritableRetryScheduler) field.get(writer);
  }

  private ConnectionTicketsQueueManager getTicketManager(ZeroWriterImpl writer) throws Exception {
    var field = ZeroWriterImpl.class.getDeclaredField("connectionTicketsQueueManager");
    field.setAccessible(true);
    return (ConnectionTicketsQueueManager) field.get(writer);
  }
}

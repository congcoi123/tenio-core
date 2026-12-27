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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.implement.ConnectionImpl;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.zero.engine.implement.ZeroWriterImpl;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.network.zero.handler.SocketIoHandler;
import com.tenio.core.transport.channel.LegacyWritableRetryScheduler;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Live-selector coverage for retry retirement on EOF, replacement and shutdown. */
@DisplayName("Socket reader retry lifecycle integration")
class SocketReaderRetryLifecycleIntegrationTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketReaderRetryLifecycleIntegrationTest() {
    }

  /**
   * Tests remote EOF retires the old generation before a replacement connection registers.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("remote EOF retires the old generation before a replacement connection registers")
  void remoteEofRetiresOldGenerationBeforeReplacement() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel peer = SocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      peer.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        Connection connection = mock(ConnectionContext.class);
        when(connection.getId()).thenReturn(7L);
        when(connection.isActivated()).thenReturn(true);
        ConnectionManager connections = mock(HistoricalSocketConnections.Manager.class);
        when(HistoricalSocketConnections.forManager(connections).getConnectionBySocket(server)).thenReturn(connection);
        SocketIoHandler io = mock(SocketIoHandler.class);
        ZeroWriterImpl writer = initializedWriter();
        SocketReaderHandler reader = new SocketReaderHandler(ByteBuffer.allocate(128), connections,
            mock(NetworkReaderStatistic.class), io, writer);
        AtomicReference<SelectionKey> oldKey = new AtomicReference<>();
        try {
          reader.registerClientSocketChannel(server,
              (key, registration) -> oldKey.set(key),
              () -> { throw new AssertionError("initial registration failed"); });
          reader.running();
          assertNotNull(oldKey.get());
          assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
              writer.signalWritableRetry(oldKey.get(), 1));

          peer.shutdownOutput();
          reader.running(); // observes EOF and retires selector + writer retry state
          assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE,
              writer.signalWritableRetry(oldKey.get(), 1));

          // A new physical connection receives a distinct key/generation and is unaffected.
          try (SocketChannel replacementPeer = SocketChannel.open()) {
            replacementPeer.connect((InetSocketAddress) listener.getLocalAddress());
            try (SocketChannel replacementServer = listener.accept()) {
              replacementServer.configureBlocking(false);
              Connection replacementConnection = mock(ConnectionContext.class);
              when(replacementConnection.getId()).thenReturn(8L);
              when(replacementConnection.isActivated()).thenReturn(true);
              when(HistoricalSocketConnections.forManager(connections).getConnectionBySocket(replacementServer)).thenReturn(replacementConnection);
              AtomicReference<SelectionKey> replacementKey = new AtomicReference<>();
              reader.registerClientSocketChannel(replacementServer,
                  (key, registration) -> replacementKey.set(key),
                  () -> { throw new AssertionError("replacement registration failed"); });
              reader.running();
              assertNotNull(replacementKey.get());
              assertTrue(replacementKey.get() != oldKey.get());
              assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
                  writer.signalWritableRetry(replacementKey.get(), 2));
              assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE,
                  writer.signalWritableRetry(oldKey.get(), 1));
            }
          }
        } finally {
          reader.shutdown();
          writer.shutdown();
        }
      }
    }
  }

  /**
   * Tests reader shutdown retires pending writer retry registrations.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("reader shutdown retires pending writer retry registrations")
  void readerShutdownRetiresPendingRetryRegistration() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel peer = SocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      peer.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        Connection connection = mock(ConnectionContext.class);
        when(connection.getId()).thenReturn(9L);
        when(connection.isActivated()).thenReturn(true);
        ConnectionManager connections = mock(HistoricalSocketConnections.Manager.class);
        when(HistoricalSocketConnections.forManager(connections).getConnectionBySocket(server)).thenReturn(connection);
        ZeroWriterImpl writer = initializedWriter();
        SocketReaderHandler reader = new SocketReaderHandler(ByteBuffer.allocate(128), connections,
            mock(NetworkReaderStatistic.class), mock(SocketIoHandler.class), writer);
        AtomicReference<SelectionKey> key = new AtomicReference<>();
        try {
          reader.registerClientSocketChannel(server,
              (selectionKey, registration) -> key.set(selectionKey),
              () -> { throw new AssertionError("registration failed"); });
          reader.running();
          assertNotNull(key.get());
          assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
              writer.signalWritableRetry(key.get(), 1));
          reader.shutdown();
          assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE,
              writer.signalWritableRetry(key.get(), 1));
        } finally {
          writer.shutdown();
        }
      }
    }
  }

  /**
   * Tests concrete ConnectionImpl close retires a pending live-selector retry ticket.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("concrete ConnectionImpl close retires a pending live-selector retry ticket")
  void connectionCloseRetiresPendingLiveRetryTicket() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel peer = SocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      peer.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        Connection concreteConnection = ConnectionImpl.newInstance();
        ConnectionContext.require(concreteConnection).activate();
        ConnectionManager connections = mock(HistoricalSocketConnections.Manager.class);
        when(HistoricalSocketConnections.forManager(connections).getConnectionBySocket(server)).thenReturn(concreteConnection);
        ConnectionContext.require(concreteConnection).configureConnectionManager(connections);
        ZeroWriterImpl writer = initializedWriter();
        SocketReaderHandler reader = new SocketReaderHandler(ByteBuffer.allocate(128), connections,
            mock(NetworkReaderStatistic.class), mock(SocketIoHandler.class), writer);
        AtomicReference<SelectionKey> key = new AtomicReference<>();
        try {
          reader.registerClientSocketChannel(server,
              (selectionKey, registration) -> key.set(selectionKey),
              () -> { throw new AssertionError("registration failed"); });
          reader.running();
          assertNotNull(key.get());
          assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
              writer.signalWritableRetry(key.get(), 1));

          // This is the concrete connection close path, not reader EOF/shutdown cleanup.
          concreteConnection.close(
              ConnectionDisconnectMode.SERVER_DOWN,
              PlayerDisconnectMode.CONNECTION_LOST);

          assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE,
              writer.signalWritableRetry(key.get(), 1));
        } finally {
          reader.shutdown();
          writer.shutdown();
        }
      }
    }
  }

  /**
   * Tests writer shutdown invalidates a pending retry registration.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("writer shutdown invalidates a pending retry registration")
  void writerShutdownInvalidatesPendingRetryRegistration() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel peer = SocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      peer.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        Connection connection = mock(ConnectionContext.class);
        when(connection.getId()).thenReturn(10L);
        when(connection.isActivated()).thenReturn(true);
        ConnectionManager connections = mock(HistoricalSocketConnections.Manager.class);
        when(HistoricalSocketConnections.forManager(connections).getConnectionBySocket(server)).thenReturn(connection);
        ZeroWriterImpl writer = initializedWriter();
        SocketReaderHandler reader = new SocketReaderHandler(ByteBuffer.allocate(128), connections,
            mock(NetworkReaderStatistic.class), mock(SocketIoHandler.class), writer);
        AtomicReference<SelectionKey> key = new AtomicReference<>();
        try {
          reader.registerClientSocketChannel(server,
              (selectionKey, registration) -> key.set(selectionKey),
              () -> { throw new AssertionError("registration failed"); });
          reader.running();
          assertNotNull(key.get());
          assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
              writer.signalWritableRetry(key.get(), 1));

          writer.shutdown();
          assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE,
              writer.signalWritableRetry(key.get(), 1));
        } finally {
          reader.shutdown();
          writer.shutdown();
        }
      }
    }
  }

  /**
   * Tests connectionImpl close waits for an in-flight retry callback before retiring it.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("ConnectionImpl close waits for an in-flight retry callback before retiring it")
  void connectionCloseWaitsForInflightRetryCallback() throws Exception {
    try (Selector selector = Selector.open();
         ServerSocketChannel listener = ServerSocketChannel.open();
         SocketChannel peer = SocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      peer.connect((InetSocketAddress) listener.getLocalAddress());
      try (SocketChannel server = listener.accept()) {
        server.configureBlocking(false);
        SelectionKey key = server.register(selector, SelectionKey.OP_WRITE);
        LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(4);
        Connection connection = ConnectionImpl.newInstance();
        ConnectionContext.require(connection).configureConnectionManager(mock(HistoricalSocketConnections.Manager.class));
        ConnectionContext.require(connection).activate();
        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch releaseCallback = new CountDownLatch(1);
        CountDownLatch closeStarted = new CountDownLatch(1);
        AtomicReference<Throwable> callbackFailure = new AtomicReference<>();

        scheduler.register(key, 1, () -> {
          callbackEntered.countDown();
          try {
            if (!releaseCallback.await(5, TimeUnit.SECONDS)) {
              throw new AssertionError("test did not release the retry callback");
            }
          } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            callbackFailure.set(exception);
          }
        });
        ConnectionContext.require(connection).attachRetirementAction(() -> scheduler.retire(key, 1));
        assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
            scheduler.signal(key, 1));

        var dispatch = new FutureTask<Boolean>(scheduler::dispatchOne);
        var close = new FutureTask<Void>(() -> {
          closeStarted.countDown();
          connection.close(
              ConnectionDisconnectMode.SERVER_DOWN,
              PlayerDisconnectMode.CONNECTION_LOST);
          return null;
        });
        Thread.ofVirtual().name("phase50-retry-worker").start(dispatch);
        try {
          assertTrue(callbackEntered.await(2, TimeUnit.SECONDS));
          Thread.ofVirtual().name("phase50-connection-closer").start(close);
          assertTrue(closeStarted.await(2, TimeUnit.SECONDS));

          // The connection-owned retirement must wait for the callback's registration lock.
          assertThrows(TimeoutException.class, () -> close.get(100, TimeUnit.MILLISECONDS));
          releaseCallback.countDown();
          close.get(2, TimeUnit.SECONDS);
          assertTrue(dispatch.get(2, TimeUnit.SECONDS));
          assertEquals(null, callbackFailure.get());
          assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE, scheduler.signal(key, 1));
        } finally {
          releaseCallback.countDown();
          scheduler.shutdown();
        }
      }
    }
  }

  private static ZeroWriterImpl initializedWriter() {
    ZeroWriterImpl writer = (ZeroWriterImpl) ZeroWriterImpl.newInstance(mock(EventManager.class));
    writer.setThreadPoolSize(1);
    writer.initialize();
    return writer;
  }
}

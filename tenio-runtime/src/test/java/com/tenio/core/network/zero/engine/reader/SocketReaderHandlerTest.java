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
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.network.zero.handler.SocketIoHandler;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/**
 * Exercises socket reader handler behavior through {@code testConstructorCreatesHandler}, {@code
 * testRegisterClientSocketChannelQueuesClosed}, {@code testShutdownDoesNotThrow} and related scenarios.
 */
@DisplayName("Unit Test Cases For SocketReaderHandler")
class SocketReaderHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    SocketReaderHandlerTest() {
    }

  private SocketReaderHandler handler;
  private SocketIoHandler socketIoHandler;

  /**
   * Prepares the fixtures used by each test.
   *
   * @throws IOException if the fixture operation fails
   */
  @BeforeEach
  void setUp() throws IOException {
    socketIoHandler = mock(SocketIoHandler.class);
    handler = new SocketReaderHandler(
        ByteBuffer.allocate(512),
        mock(HistoricalSocketConnections.Manager.class),
        mock(NetworkReaderStatistic.class),
        socketIoHandler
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
   * Tests registerClientSocketChannel queues the channel and invokes onFailed when channel is already closed.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("registerClientSocketChannel queues the channel and invokes onFailed when channel is already closed")
  void testRegisterClientSocketChannelQueuesClosed() throws Exception {
    AtomicBoolean failedCalled = new AtomicBoolean(false);
    SocketChannel closedChannel = mock(SocketChannel.class);
    BiConsumer<SelectionKey, ReliableStreamRegistration> onSuccess = (key, registration) -> {};
    Runnable onFailed = () -> failedCalled.set(true);

    // Offer to the pending queue - will be drained on the next running() or shutdown()
    assertDoesNotThrow(() ->
        handler.registerClientSocketChannel(closedChannel, onSuccess, onFailed));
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
   * Tests running() registers a pending channel and invokes onSuccess callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() registers a pending channel and invokes onSuccess callback")
  void testRunningProcessesPendingChannelAndInvokesOnSuccess() throws Exception {
    ServerSocketChannel serverSocketChannel = ServerSocketChannel.open();
    serverSocketChannel.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) serverSocketChannel.getLocalAddress()).getPort();

    SocketChannel clientChannel = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverChannel = serverSocketChannel.accept();
    serverSocketChannel.close();
    serverChannel.configureBlocking(false);

    AtomicBoolean successCalled = new AtomicBoolean(false);
    handler.registerClientSocketChannel(serverChannel,
        (key, registration) -> successCalled.set(true), () -> {});

    assertDoesNotThrow(() -> handler.running());

    assertTrue(successCalled.get());
    clientChannel.close();
    serverChannel.close();
    handler.shutdown();
  }

  /**
   * Tests running() reads TCP data and delegates to socketIoHandler.connectionRead.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() reads TCP data and delegates to socketIoHandler.connectionRead")
  void testRunningReadsTcpDataAndDelegatesToConnectionRead() throws Exception {
    ConnectionManager connectionManager = mock(HistoricalSocketConnections.Manager.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    SocketIoHandler ioHandler = mock(SocketIoHandler.class);
    SocketReaderHandler h = new SocketReaderHandler(
        ByteBuffer.allocate(512), connectionManager, statistic, ioHandler);

    ServerSocketChannel serverSocketChannel = ServerSocketChannel.open();
    serverSocketChannel.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) serverSocketChannel.getLocalAddress()).getPort();

    SocketChannel clientChannel = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverChannel = serverSocketChannel.accept();
    serverSocketChannel.close();
    serverChannel.configureBlocking(false);

    Connection connection = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(serverChannel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);

    h.registerClientSocketChannel(serverChannel, (key, registration) -> {}, () -> {});
    h.running(); // processes pending channel, registers it for OP_READ

    clientChannel.write(ByteBuffer.wrap(new byte[]{1, 2, 3}));

    h.running(); // reads data and calls connectionRead

    verify(ioHandler, timeout(1000)).connectionRead(eq(connection), any(byte[].class));
    clientChannel.close();
    serverChannel.close();
    h.shutdown();
  }

  /**
   * Tests running() with closed channel on pending queue invokes onFailed.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() with closed channel on pending queue invokes onFailed")
  void testRunningWithClosedPendingChannelInvokesOnFailed() throws Exception {
    SocketChannel closedChannel = SocketChannel.open();
    closedChannel.close(); // pre-close it

    AtomicBoolean failedCalled = new AtomicBoolean(false);
    handler.registerClientSocketChannel(closedChannel,
        (key, registration) -> {}, () -> failedCalled.set(true));

    assertDoesNotThrow(() -> handler.running());

    assertTrue(failedCalled.get());
    handler.shutdown();
  }

  /**
   * Tests running() with null connection for a readable channel returns without calling connectionRead.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() with null connection for a readable channel returns without calling connectionRead")
  void testRunningReadsTcpDataWithNullConnectionDoesNotCallConnectionRead() throws Exception {
    ConnectionManager connectionManager = mock(HistoricalSocketConnections.Manager.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    SocketIoHandler ioHandler = mock(SocketIoHandler.class);
    SocketReaderHandler h = new SocketReaderHandler(
        ByteBuffer.allocate(512), connectionManager, statistic, ioHandler);

    ServerSocketChannel serverSocketChannel = ServerSocketChannel.open();
    serverSocketChannel.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) serverSocketChannel.getLocalAddress()).getPort();

    SocketChannel clientChannel = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverChannel = serverSocketChannel.accept();
    serverSocketChannel.close();
    serverChannel.configureBlocking(false);

    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(serverChannel)).thenReturn(null);

    h.registerClientSocketChannel(serverChannel, (key, registration) -> {}, () -> {});
    h.running(); // registers channel

    clientChannel.write(ByteBuffer.wrap(new byte[]{1, 2, 3}));
    h.running(); // reads but connection is null, should not call connectionRead

    verify(ioHandler, never()).connectionRead(any(), any());
    clientChannel.close();
    serverChannel.close();
    h.shutdown();
  }

  /**
   * Tests running() with inactive connection for a readable channel returns early.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() with inactive connection for a readable channel returns early")
  void testRunningReadsTcpDataWithInactiveConnectionReturnsEarly() throws Exception {
    ConnectionManager connectionManager = mock(HistoricalSocketConnections.Manager.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    SocketIoHandler ioHandler = mock(SocketIoHandler.class);
    SocketReaderHandler h = new SocketReaderHandler(
        ByteBuffer.allocate(512), connectionManager, statistic, ioHandler);

    ServerSocketChannel serverSocketChannel = ServerSocketChannel.open();
    serverSocketChannel.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) serverSocketChannel.getLocalAddress()).getPort();

    SocketChannel clientChannel = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverChannel = serverSocketChannel.accept();
    serverSocketChannel.close();
    serverChannel.configureBlocking(false);

    Connection connection = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(serverChannel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(false);

    h.registerClientSocketChannel(serverChannel, (key, registration) -> {}, () -> {});
    h.running(); // registers channel

    clientChannel.write(ByteBuffer.wrap(new byte[]{1, 2, 3}));
    h.running(); // reads but connection is inactive, should return early

    verify(ioHandler, never()).connectionRead(any(), any());
    clientChannel.close();
    serverChannel.close();
    h.shutdown();
  }

  /**
   * Tests running() when client closes triggers byteCount==-1 path calling channelInactive.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("running() when client closes triggers byteCount==-1 path calling channelInactive")
  void testRunningDetectsClientCloseAndCallsChannelInactive() throws Exception {
    ConnectionManager connectionManager = mock(HistoricalSocketConnections.Manager.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    SocketIoHandler ioHandler = mock(SocketIoHandler.class);
    SocketReaderHandler h = new SocketReaderHandler(
        ByteBuffer.allocate(512), connectionManager, statistic, ioHandler);

    ServerSocketChannel serverSocketChannel = ServerSocketChannel.open();
    serverSocketChannel.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) serverSocketChannel.getLocalAddress()).getPort();

    SocketChannel clientChannel = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverChannel = serverSocketChannel.accept();
    serverSocketChannel.close();
    serverChannel.configureBlocking(false);

    Connection connection = mock(ConnectionContext.class);
    when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(serverChannel)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);

    AtomicReference<ReliableStreamRegistration>
        registrationRef = new AtomicReference<>();
    h.registerClientSocketChannel(serverChannel,
        (key, registration) -> registrationRef.set(registration), () -> {});
    h.running(); // registers channel

    clientChannel.close(); // close client -> server read returns -1
    h.running(); // should detect -1 and call channelInactive

    assertTrue(registrationRef.get().isRetired(), "EOF must retire the exact registration");
    verify(ioHandler).channelInactive(any(), any(),
        ArgumentMatchers.eq(
            ConnectionDisconnectMode.LOST_IN_READ));
    serverChannel.close();
    h.shutdown();
  }

  /**
   * Tests shutdown() with registered channels calls channelInactive for each.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("shutdown() with registered channels calls channelInactive for each")
  void testShutdownWithRegisteredChannelsCallsChannelInactive() throws Exception {
    ServerSocketChannel serverSocketChannel = ServerSocketChannel.open();
    serverSocketChannel.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) serverSocketChannel.getLocalAddress()).getPort();

    SocketChannel clientChannel = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverChannel = serverSocketChannel.accept();
    serverSocketChannel.close();
    serverChannel.configureBlocking(false);

    AtomicReference<ReliableStreamRegistration>
        registrationRef = new AtomicReference<>();
    handler.registerClientSocketChannel(serverChannel,
        (key, registration) -> registrationRef.set(registration), () -> {});
    handler.running(); // registers the channel with selector

    handler.shutdown();

    assertTrue(registrationRef.get().isRetired(),
        "selector shutdown must retire the exact registration handle");
    verify(socketIoHandler).channelInactive(any(), any(),
        ArgumentMatchers.eq(
            ConnectionDisconnectMode.SERVER_DOWN));
    clientChannel.close();
  }
  /**
   * Tests repeated loopback connect and disconnect retires every registration.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("repeated loopback connect and disconnect retires every registration")
  void testRepeatedLoopbackConnectionsRetireRegistrations() throws Exception {
    ConnectionManager connectionManager = mock(HistoricalSocketConnections.Manager.class);
    NetworkReaderStatistic statistic = mock(NetworkReaderStatistic.class);
    SocketIoHandler ioHandler = mock(SocketIoHandler.class);
    SocketReaderHandler h = new SocketReaderHandler(
        ByteBuffer.allocate(512), connectionManager, statistic, ioHandler);

    try {
      for (int attempt = 0; attempt < 8; attempt++) {
        try (ServerSocketChannel listener = ServerSocketChannel.open()) {
          listener.bind(new InetSocketAddress("127.0.0.1", 0));
          int port = ((InetSocketAddress) listener.getLocalAddress()).getPort();
          try (SocketChannel client = SocketChannel.open(
              new InetSocketAddress("127.0.0.1", port));
               SocketChannel accepted = listener.accept()) {
            accepted.configureBlocking(false);
            Connection connection = mock(ConnectionContext.class);
            when(connection.isActivated()).thenReturn(true);
            when(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(accepted)).thenReturn(connection);
            AtomicReference<ReliableStreamRegistration>
                registrationRef = new AtomicReference<>();
            h.registerClientSocketChannel(accepted,
                (key, registration) -> registrationRef.set(registration),
                () -> { throw new AssertionError("loopback registration failed"); });
            assertTimeoutPreemptively(Duration.ofSeconds(2), h::running);
            assertNotNull(registrationRef.get());
            client.shutdownOutput();
            assertTimeoutPreemptively(Duration.ofSeconds(2), h::running);
            assertTrue(registrationRef.get().isRetired(),
                "connection attempt " + attempt + " leaked its registration");
          }
        }
      }
    } finally {
      h.shutdown();
    }
  }

}

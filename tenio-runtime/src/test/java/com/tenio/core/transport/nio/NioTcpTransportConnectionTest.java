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

package com.tenio.core.transport.nio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.ProviderClientConnection;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Exercises nio tcp transport connection behavior through {@code lifecycleOnlyBindingDoesNotAdvertiseDataChannels},
 * {@code rejectsSelectionKeyThatBelongsToAnotherChannel}, {@code
 * keyCancellationFailureDoesNotSkipSocketCloseOrEscapeTheStage} and related scenarios.
 */
class NioTcpTransportConnectionTest {

  /**
   * Latch wait seconds for this fixture.
   */
  private static final int LATCH_WAIT_SECONDS = 5;

  /**
   * Future wait seconds for this fixture.
   */
  private static final int FUTURE_WAIT_SECONDS = 2;

  /**
   * Socket read timeout milliseconds for this fixture.
   */
  private static final int SOCKET_READ_TIMEOUT_MILLISECONDS = 2000;

    /**
     * Creates a test instance for JUnit.
     */
    NioTcpTransportConnectionTest() {
    }

  /**
   * Tests lifecycle only binding does not advertise data channels.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void lifecycleOnlyBindingDoesNotAdvertiseDataChannels() throws IOException {
    try (SocketChannel first = SocketChannel.open(); SocketChannel second = SocketChannel.open()) {
      var connection = new NioTcpTransportConnection(first, null);
      assertNotEquals(connection.id(), new NioTcpTransportConnection(second, null).id());
      assertFalse(connection.capabilities().reliableOrderedStream());
      assertFalse(connection.capabilities().unreliableDatagrams());
      assertTrue(connection.streams().isEmpty());
      assertTrue(connection.datagrams().isEmpty());
      assertTrue(connection.messages().isEmpty());
      assertTrue(connection.remoteAddress().isEmpty());
    }
  }

  /**
   * Tests rejects selection key that belongs to another channel.
   */
  @Test
  void rejectsSelectionKeyThatBelongsToAnotherChannel() {
    SocketChannel channel = mock(SocketChannel.class);
    SocketChannel other = mock(SocketChannel.class);
    SelectionKey key = keyFor(other);

    assertThrows(IllegalArgumentException.class,
        () -> new NioTcpTransportConnection(channel, key));
  }

  /**
   * Tests key cancellation failure does not skip socket close or escape the stage.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void keyCancellationFailureDoesNotSkipSocketCloseOrEscapeTheStage() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = keyFor(channel);
    var cancellation = new IllegalStateException("synthetic cancellation error");
    var socketFailure = new IOException("synthetic socket close error");
    doThrow(cancellation).when(key).cancel();
    doThrow(socketFailure).when(channel).close();

    var connection = new NioTcpTransportConnection(channel, key);
    var close = connection.closeAsync();
    var error = assertThrows(CompletionException.class, () -> close.toCompletableFuture().join());

    assertSame(cancellation, error.getCause());
    assertEquals(1, cancellation.getSuppressed().length);
    assertSame(socketFailure, cancellation.getSuppressed()[0]);
    assertSame(close, connection.closeAsync());
    verify(key).cancel();
    verify(channel).close();
  }

  /**
   * Tests concurrent close and cancelled observation share one actual close.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void concurrentCloseAndCancelledObservationShareOneActualClose() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = keyFor(channel);
    CountDownLatch closing = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    doAnswer(invocation -> {
      closing.countDown();
      assertTrue(release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      return null;
    }).when(channel).close();

    var connection = new NioTcpTransportConnection(channel, key);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var owner = pool.submit(connection::closeAsync);
      try {
        assertTrue(closing.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        var concurrent = pool.submit(connection::closeAsync).get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertTrue(concurrent.toCompletableFuture().cancel(false));
        assertFalse(concurrent.toCompletableFuture().isDone());
        release.countDown();
        assertSame(concurrent, owner.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
        concurrent.toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      } finally {
        release.countDown();
      }
    }
    verify(key).cancel();
    verify(channel).close();
  }

  /**
   * Tests real selection registration closes through logical connection wrapper.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void realSelectionRegistrationClosesThroughLogicalConnectionWrapper() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      try (SocketChannel peer = SocketChannel.open(listener.getLocalAddress());
           SocketChannel accepted = listener.accept()) {
        accepted.configureBlocking(false);
        SelectionKey key = accepted.register(selector, SelectionKey.OP_READ);
        var adapter = new NioTcpTransportConnection(accepted, key);
        var binding = new ProviderClientConnection("nio-tcp", adapter);
        assertEquals(peer.getLocalAddress(), adapter.remoteAddress().orElseThrow());
        peer.socket().setSoTimeout(SOCKET_READ_TIMEOUT_MILLISECONDS);

        binding.closeAsync().toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);

        assertEquals(ClientConnection.State.CLOSED, binding.state());
        assertTrue(binding.closedAt().isPresent());
        assertFalse(accepted.isOpen());
        assertFalse(key.isValid());
        assertEquals(-1, peer.socket().getInputStream().read());
      }
    }
  }

  private static SelectionKey keyFor(SocketChannel channel) {
    SelectionKey key = mock(SelectionKey.class);
    when(key.channel()).thenReturn(channel);
    return key;
  }
}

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

package com.tenio.core.transport.staging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Exercises staged tcp packet endpoint behavior through {@code capsConcurrentRoutesAndReusesSlotAfterPeerEof}, {@code
 * stopClosesTheListenerAndWaitsForAcceptedApplicationWork}, {@code failedApplicationRouteClosesAndReturnsItsCapacity}
 * and related scenarios.
 */
class StreamPacketEndpointTest {

  /**
   * Retry pause milliseconds for this fixture.
   */
  private static final int RETRY_PAUSE_MILLISECONDS = 5;

  /**
   * Creates a test instance for JUnit.
   */
  StreamPacketEndpointTest() {
  }
  /**
   * Maximum wait for a fixture operation to complete.
   */
  private static final int TIMEOUT = 4;

  /**
   * Tests caps concurrent routes and reuses slot after peer eof.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void capsConcurrentRoutesAndReusesSlotAfterPeerEof() throws Exception {
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var errors = new LinkedBlockingQueue<Throwable>();
      var opened = new AtomicInteger();
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 1, 8, 1024, executor,
          (id, replies) -> {
            opened.incrementAndGet();
            return data -> replies.write(ByteBuffer.wrap(data));
          }, errors::add);
      try {
        get(endpoint.start());
        assertTrue(endpoint.localAddress().orElseThrow().getAddress().isLoopbackAddress());
        try (var first = connect(endpoint); var extra = new Socket()) {
          byte[] request = {3, 5, 8, 13};
          first.getOutputStream().write(request);
          assertArrayEquals(request, first.getInputStream().readNBytes(request.length));
          assertEquals(1, endpoint.activeRoutes());

          extra.setSoTimeout(TIMEOUT * 1000);
          extra.connect(endpoint.localAddress().orElseThrow(), TIMEOUT * 1000);
          assertEquals(-1, extra.getInputStream().read(), "excess connection must close");
          assertEquals(1, opened.get());
          first.shutdownOutput();
          assertEquals(-1, first.getInputStream().read());
        }
        awaitRetired(endpoint);
        try (var replacement = connect(endpoint)) {
          replacement.getOutputStream().write(21);
          assertEquals(21, replacement.getInputStream().read());
          assertEquals(2, opened.get());
        }
        awaitRetired(endpoint);
        assertTrue(errors.isEmpty());
      } finally {
        get(endpoint.stop());
      }
    }
  }

  /**
   * A bound Stream port must not open application routes before the topology admission gate opens.
   * @throws Exception if the local peer exchange or shutdown fails
   */
  @Test
  void configuredAdmissionGateRejectsBeforeReadyWithoutSpendingCapacity() throws Exception {
    int port;
    try (var reservation = new ServerSocket(0)) {
      port = reservation.getLocalPort();
    }
    var ready = new AtomicBoolean();
    var opened = new AtomicInteger();
    var errors = new LinkedBlockingQueue<Throwable>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = StreamPacketEndpoint.configured(new NioTcpStreamTransportProvider(),
          new TransportServerConfig("127.0.0.1", port, Map.of()), 1, 8, 1024, executor,
          connection -> {
            opened.incrementAndGet();
            return data -> connection.write(ByteBuffer.wrap(data));
          }, errors::add, ready::get);
      try {
        get(endpoint.start());
        try (var early = connect(endpoint)) {
          assertEquals(-1, early.getInputStream().read());
          assertEquals(0, opened.get());
          assertEquals(0, endpoint.activeRoutes());
          assertEquals(0, endpoint.routeSnapshot().admitted());
        }
        ready.set(true);
        try (var peer = connect(endpoint)) {
          peer.getOutputStream().write(21);
          assertEquals(21, peer.getInputStream().read());
          assertEquals(1, opened.get());
          peer.shutdownOutput();
          assertEquals(-1, peer.getInputStream().read());
        }
        awaitRetired(endpoint);
        assertTrue(errors.isEmpty());
      } finally {
        ready.set(false);
        get(endpoint.stop());
      }
    }
  }

  /**
   * Tests stop closes the listener and waits for accepted application work.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopClosesTheListenerAndWaitsForAcceptedApplicationWork() throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 1, 8, 1024, executor,
          (id, replies) -> data -> {
            entered.countDown();
            try {
              assertTrue(release.await(TIMEOUT, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
              Thread.currentThread().interrupt();
              throw new IllegalStateException(interrupted);
            }
          }, ignored -> { });
      try {
        get(endpoint.start());
        try (var peer = connect(endpoint)) {
          peer.getOutputStream().write(1);
          assertTrue(entered.await(TIMEOUT, TimeUnit.SECONDS));
          var stop = endpoint.stop();
          assertSame(stop, endpoint.stop());
          assertEquals(-1, peer.getInputStream().read(), "the connection must close");
          assertFalse(stop.toCompletableFuture().isDone(), "application callback is still active");
          release.countDown();
          get(stop);
          awaitRetired(endpoint);
          assertTrue(endpoint.localAddress().isEmpty());
        }
      } finally {
        release.countDown();
        get(endpoint.stop());
      }
    }
  }

  /**
   * Tests failed application route closes and returns its capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void failedApplicationRouteClosesAndReturnsItsCapacity() throws Exception {
    var original = new IllegalStateException("synthetic application failure");
    var errors = new LinkedBlockingQueue<Throwable>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 1, 8, 1024, executor,
          (id, replies) -> data -> { throw original; }, errors::add);
      try {
        get(endpoint.start());
        try (var peer = connect(endpoint)) {
          peer.getOutputStream().write(1);
          assertEquals(-1, peer.getInputStream().read());
          assertSame(original, errors.poll(TIMEOUT, TimeUnit.SECONDS));
          assertEquals(0, endpoint.activeRoutes());
        }
      } finally {
        get(endpoint.stop());
      }
    }
  }

  /**
   * Tests failed factory also releases its slot.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void failedFactoryAlsoReleasesItsSlot() throws Exception {
    var original = new IllegalStateException("synthetic startup callback failure");
    var errors = new LinkedBlockingQueue<Throwable>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 1, 8, 1024, executor,
          (id, replies) -> { throw original; }, errors::add);
      try {
        get(endpoint.start());
        try (var peer = connect(endpoint)) {
          assertEquals(-1, peer.getInputStream().read());
          assertSame(original, errors.poll(TIMEOUT, TimeUnit.SECONDS));
          assertEquals(0, endpoint.activeRoutes());
        }
      } finally {
        get(endpoint.stop());
      }
    }
  }

  /**
   * Tests old handle cannot send on A replacement connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void oldHandleCannotSendOnAReplacementConnection() throws Exception {
    var handles = new LinkedBlockingQueue<StreamPacketEndpoint.ApplicationConnection>();
    var callbacks = new AtomicInteger();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = StreamPacketEndpoint.withApplicationLifecycle(new NioTcpStreamTransportProvider(),
              0, 1, 8, 1024, executor,
          connection -> {
            handles.add(connection);
            return new StreamPacketEndpoint.ApplicationBinding() {
              @Override public void onBytes(byte[] data) {
                connection.write(ByteBuffer.wrap(data));
              }

              @Override public void onClosed(Throwable cause) {
                callbacks.incrementAndGet();
              }
            };
          }, ignored -> { });
      try {
        get(endpoint.start());
        StreamPacketEndpoint.ApplicationConnection old;
        try (var peer = connect(endpoint)) {
          old = handles.poll(TIMEOUT, TimeUnit.SECONDS);
          assertNotNull(old);
          peer.getOutputStream().write(33);
          assertEquals(33, peer.getInputStream().read());
          var close = old.closeAsync();
          assertSame(close, old.closeAsync());
          assertEquals(-1, peer.getInputStream().read());
          get(close);
        }
        try (var next = connect(endpoint)) {
          var current = handles.poll(TIMEOUT, TimeUnit.SECONDS);
          assertNotNull(current);
          assertNotEquals(old.id(), current.id());
          var stale = old.write(ByteBuffer.wrap(new byte[] {99}));
          assertThrows(ExecutionException.class, () -> get(stale));
          next.getOutputStream().write(42);
          assertEquals(42, next.getInputStream().read(), "stale writes must not reach the new peer");
          get(current.closeAsync());
        }
        assertEquals(2, callbacks.get());
      } finally {
        get(endpoint.stop());
      }
    }
  }

  /**
   * Tests stop awaits offloaded application cleanup after socket eof.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopAwaitsOffloadedApplicationCleanupAfterSocketEof() throws Exception {
    var cleanupEntered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var callbacks = new AtomicInteger();
    var cleanupThread = new AtomicReference<String>();
    try (var executor = Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("staging-application-", 0).factory())) {
      var endpoint = StreamPacketEndpoint.withApplicationLifecycle(new NioTcpStreamTransportProvider(),
              0, 1, 8, 1024, executor,
          connection -> new StreamPacketEndpoint.ApplicationBinding() {
            @Override public void onBytes(byte[] data) {
              connection.write(ByteBuffer.wrap(data));
            }

            @Override public void onClosed(Throwable cause) {
              callbacks.incrementAndGet();
              cleanupThread.set(Thread.currentThread().getName());
              cleanupEntered.countDown();
              try {
                assertTrue(release.await(TIMEOUT, TimeUnit.SECONDS));
              } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
              }
            }
          }, ignored -> { });
      try {
        get(endpoint.start());
        try (var peer = connect(endpoint)) {
          peer.getOutputStream().write(7);
          assertEquals(7, peer.getInputStream().read());
          peer.shutdownOutput();
          assertEquals(-1, peer.getInputStream().read());
          assertTrue(cleanupEntered.await(TIMEOUT, TimeUnit.SECONDS));
          assertTrue(cleanupThread.get().startsWith("staging-application-"));
          var stopped = endpoint.stop();
          assertFalse(stopped.toCompletableFuture().isDone());
          assertEquals(1, endpoint.activeRoutes(), "cleanup still owns the slot");
          release.countDown();
          get(stopped);
          assertEquals(0, endpoint.activeRoutes());
          assertEquals(1, callbacks.get());
        }
      } finally {
        release.countDown();
        get(endpoint.stop());
      }
    }
  }

  private static Socket connect(StreamPacketEndpoint endpoint) throws Exception {
    var peer = new Socket();
    try {
      peer.connect(endpoint.localAddress().orElseThrow(), TIMEOUT * 1000);
      peer.setSoTimeout(TIMEOUT * 1000);
      return peer;
    } catch (Exception failure) {
      peer.close();
      throw failure;
    }
  }

  private static void awaitRetired(StreamPacketEndpoint endpoint) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
    while (endpoint.activeRoutes() != 0 && System.nanoTime() < deadline) {
      Thread.sleep(RETRY_PAUSE_MILLISECONDS);
    }
    assertEquals(0, endpoint.activeRoutes(), "connection slot must retire");
  }

  private static <T> T get(CompletionStage<T> operation) throws Exception {
    assertNotNull(operation);
    return operation.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
  }
}

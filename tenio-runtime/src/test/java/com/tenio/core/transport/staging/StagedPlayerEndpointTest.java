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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.HashSet;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Exercises staged player endpoint behavior through {@code defaultDisabledDoesNotCreateAnEndpointOrInvokeTheFactory},
 * {@code replacementKeepsOwnerDespiteLateOldSocketAndRejectsItsInputAndReplies}, {@code
 * failedApplicationSetupRollsBackItsOwnership} and related scenarios.
 */
class StagedPlayerEndpointTest {

  /**
   * Creates a test instance for JUnit.
   */
  StagedPlayerEndpointTest() {
  }
  private static final int TIMEOUT = 4;
  private static final String APPROVED_FIXTURE_PLAYER = "staging-player";

  /**
   * Tests default disabled does not create an endpoint or invoke the factory.
   */
  @Test
  void defaultDisabledDoesNotCreateAnEndpointOrInvokeTheFactory() {
    var disabled = StagedPlayerEndpoint.Settings.disabled();
    assertFalse(disabled.enabled());
    assertTrue(StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(), disabled, command -> {
      throw new AssertionError("disabled should not schedule");
    }, (connection, player) -> {
      throw new AssertionError("disabled should not create a binding");
    }, failure -> { throw new AssertionError(failure); }).isEmpty());
    assertThrows(IllegalArgumentException.class,
        () -> new StagedPlayerEndpoint.Settings(true, -1, 2, 8, 1024));
    assertThrows(IllegalArgumentException.class,
        () -> new StagedPlayerEndpoint.Settings(true, 0, 0, 8, 1024));
  }

  /**
   * Tests replacement keeps owner despite late old socket and rejects its input and replies.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementKeepsOwnerDespiteLateOldSocketAndRejectsItsInputAndReplies()
      throws Exception {
    var attached = new LinkedBlockingQueue<StagedPlayerDirectory.Attachment>();
    var retired = new LinkedBlockingQueue<StagedPlayerDirectory.Attachment>();
    var failures = new LinkedBlockingQueue<Throwable>();
    var passedToApp = new AtomicInteger();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var staged = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
              settings(), executor, (connection, player) -> {
        // The fixture approves the same account out of band. Socket bytes are never identity.
        player.associate(APPROVED_FIXTURE_PLAYER);
        attached.add(player);
        return new StreamPacketEndpoint.ApplicationBinding() {
          @Override public void onBytes(byte[] data) {
            passedToApp.incrementAndGet();
            player.write(ByteBuffer.wrap(data));
          }

          @Override public void onClosed(Throwable cause) {
            retired.add(player);
          }
        };
      }, failures::add).orElseThrow();

      try {
        get(staged.start());
        try (var old = connect(staged)) {
          var first = attached.poll(TIMEOUT, TimeUnit.SECONDS);
          assertNotNull(first);
          old.getOutputStream().write(7);
          assertEquals(7, old.getInputStream().read());
          var earlier = staged.owner(APPROVED_FIXTURE_PLAYER).orElseThrow();

          try (var newPeer = connect(staged)) {
            var next = attached.poll(TIMEOUT, TimeUnit.SECONDS);
            assertNotNull(next);
            var active = staged.owner(APPROVED_FIXTURE_PLAYER).orElseThrow();
            assertEquals(earlier.incarnationId(), active.incarnationId());
            assertTrue(active.generation() > earlier.generation());
            assertEquals(next.connectionId(), active.connectionId());

            assertThrows(ExecutionException.class,
                () -> get(first.write(ByteBuffer.wrap(new byte[] {99}))));
            old.getOutputStream().write(77);
            assertEquals(-1, old.getInputStream().read(), "superseded input closes only that socket");
            assertSame(first, retired.poll(TIMEOUT, TimeUnit.SECONDS));
            assertEquals(active, staged.owner(APPROVED_FIXTURE_PLAYER).orElseThrow());

            newPeer.getOutputStream().write(8);
            assertEquals(8, newPeer.getInputStream().read());
            assertEquals(2, passedToApp.get(), "stale input must not reach the application");
          }
        }
        assertNotNull(retired.poll(TIMEOUT, TimeUnit.SECONDS));
        assertTrue(staged.owner(APPROVED_FIXTURE_PLAYER).isEmpty());
        assertTrue(failures.isEmpty());
      } finally {
        get(staged.stop());
      }
    }
  }

  /**
   * Tests failed application setup rolls back its ownership.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void failedApplicationSetupRollsBackItsOwnership() throws Exception {
    var failures = new LinkedBlockingQueue<Throwable>();
    var ready = new IllegalStateException("synthetic application setup failure");
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var staged = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
              settings(), executor, (connection, player) -> {
        player.associate(APPROVED_FIXTURE_PLAYER);
        throw ready;
      }, failures::add).orElseThrow();
      try {
        get(staged.start());
        try (var peer = connect(staged)) {
          assertEquals(-1, peer.getInputStream().read());
          assertSame(ready, failures.poll(TIMEOUT, TimeUnit.SECONDS));
          assertTrue(staged.owner(APPROVED_FIXTURE_PLAYER).isEmpty());
        }
      } finally {
        get(staged.stop());
      }
    }
  }

  /**
   * Tests timed stop does not cancel the real application cleanup.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void timedStopDoesNotCancelTheRealApplicationCleanup() throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var observer = new LinkedBlockingQueue<StreamPacketEndpoint.ApplicationConnection>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var staged = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
              settings(), executor, (connection, player) -> {
        observer.add(connection);
        return new StreamPacketEndpoint.ApplicationBinding() {
          @Override public void onBytes(byte[] data) { }

          @Override public void onClosed(Throwable cause) {
            entered.countDown();
            try {
              assertTrue(release.await(TIMEOUT, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
              Thread.currentThread().interrupt();
              throw new IllegalStateException(interrupted);
            }
          }
        };
      }, ignored -> { }).orElseThrow();
      try {
        get(staged.start());
        try (var peer = connect(staged)) {
          assertNotNull(observer.poll(TIMEOUT, TimeUnit.SECONDS));
          assertThrows(IllegalArgumentException.class, () -> staged.stopWithin(Duration.ZERO));
          assertTrue(staged.localAddress().isPresent());
          var timed = staged.stopWithin(Duration.ofMillis(35));
          assertEquals(-1, peer.getInputStream().read());
          assertTrue(entered.await(TIMEOUT, TimeUnit.SECONDS));
          assertInstanceOf(TimeoutException.class,
              assertThrows(ExecutionException.class, () -> get(timed)).getCause());
          assertEquals(1, staged.activeRoutes());
          var realStop = staged.stop();
          assertFalse(realStop.toCompletableFuture().isDone());
          release.countDown();
          get(realStop);
          assertEquals(0, staged.activeRoutes());
        }
      } finally {
        release.countDown();
        get(staged.stop());
      }
    }
  }

  /**
   * Tests application cleanup failure is visible and does not leak capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void applicationCleanupFailureIsVisibleAndDoesNotLeakCapacity() throws Exception {
    var cleanupFailure = new AssertionError("synthetic application cleanup failure");
    var errors = new LinkedBlockingQueue<Throwable>();
    var handles = new LinkedBlockingQueue<StreamPacketEndpoint.ApplicationConnection>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var staged = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
              settings(), executor, (connection, player) -> {
        player.associate(APPROVED_FIXTURE_PLAYER);
        handles.add(connection);
        return new StreamPacketEndpoint.ApplicationBinding() {
          @Override public void onBytes(byte[] bytes) { }
          @Override public void onClosed(Throwable cause) { throw cleanupFailure; }
        };
      }, errors::add).orElseThrow();

      try {
        get(staged.start());
        try (var peer = connect(staged)) {
          var handle = handles.poll(TIMEOUT, TimeUnit.SECONDS);
          assertNotNull(handle);
          var close = handle.closeAsync();
          assertEquals(-1, peer.getInputStream().read());
          assertSame(cleanupFailure,
              assertThrows(ExecutionException.class, () -> get(close)).getCause());
          assertSame(cleanupFailure, errors.poll(TIMEOUT, TimeUnit.SECONDS));
          assertEquals(0, staged.activeRoutes());
          assertTrue(staged.owner(APPROVED_FIXTURE_PLAYER).isEmpty());
        }
      } finally {
        get(staged.stop());
      }
    }
  }

  /**
   * Tests repeated loopback cycles do not retain old ownership or connection slots.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void repeatedLoopbackCyclesDoNotRetainOldOwnershipOrConnectionSlots() throws Exception {
    var connections = new LinkedBlockingQueue<StreamPacketEndpoint.ApplicationConnection>();
    var failures = new LinkedBlockingQueue<Throwable>();
    var generations = new HashSet<Long>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var staged = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
              settings(), executor, (connection, player) -> {
        player.associate(APPROVED_FIXTURE_PLAYER);
        connections.add(connection);
        return data -> player.write(ByteBuffer.wrap(data));
      }, failures::add).orElseThrow();
      try {
        get(staged.start());
        for (int attempt = 0; attempt < 20; attempt++) {
          try (var peer = connect(staged)) {
            var connection = connections.poll(TIMEOUT, TimeUnit.SECONDS);
            assertNotNull(connection);
            peer.getOutputStream().write(attempt);
            assertEquals(attempt, peer.getInputStream().read());
            var owner = staged.owner(APPROVED_FIXTURE_PLAYER).orElseThrow();
            assertEquals(connection.id(), owner.connectionId());
            assertTrue(generations.add(owner.generation()));
            get(connection.closeAsync());
            assertEquals(-1, peer.getInputStream().read());
            assertTrue(staged.owner(APPROVED_FIXTURE_PLAYER).isEmpty());
            assertEquals(0, staged.activeRoutes());
          }
        }
        assertEquals(20, generations.size());
        assertTrue(failures.isEmpty());
      } finally {
        get(staged.stop());
      }
    }
  }

  private static StagedPlayerEndpoint.Settings settings() {
    return new StagedPlayerEndpoint.Settings(true, 0, 2, 8, 1024);
  }

  private static Socket connect(StagedPlayerEndpoint endpoint) throws Exception {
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

  private static <T> T get(CompletionStage<T> operation) throws Exception {
    return operation.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
  }
}

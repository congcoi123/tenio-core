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

import com.tenio.core.transport.api.DrainableTransportConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.channel.TransportDrainDeadlineException;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Portable loopback checks for staging socket deadlines and application lifetime. */
final class StagedDrainScenarios {
  private static final int TIMEOUT = 4;
  private static final Duration SHORT_DRAIN = Duration.ofMillis(120);

  private StagedDrainScenarios() { }

  /**
   * Verify all.
   *
   * @throws Exception if the fixture operation fails
   */
  static void verifyAll() throws Exception {
    validatesDurationBeforeBinding();
    rawSocketDeadlineIsNotExtended();
    armedSocketCanDrainAnAdmittedWrite();
    blockedFactoryDoesNotKeepSocketOpen();
    stoppedQueuedFactoryIsNotInvoked();
  }

  /**
   * Validates duration before binding.
   */
  static void validatesDurationBeforeBinding() {
    for (Duration invalid : new Duration[] {
        Duration.ZERO, Duration.ofNanos(-1), Duration.ofSeconds(5).plusNanos(1),
        Duration.ofSeconds(Long.MAX_VALUE)}) {
      try {
        new StreamPacketEndpoint.DrainPolicy(invalid);
        throw new AssertionError("invalid drain duration accepted: " + invalid);
      } catch (IllegalArgumentException expected) {
        // Validated before any bind or nanosecond conversion.
      }
    }
    require(StreamPacketEndpoint.DrainPolicy.defaults().socketDrainLimit()
        .equals(Duration.ofSeconds(5)), "default transport budget");
    new StreamPacketEndpoint.DrainPolicy(Duration.ofNanos(1));
  }

  /**
   * Raw socket deadline is not extended.
   *
   * @throws Exception if the fixture operation fails
   */
  static void rawSocketDeadlineIsNotExtended() throws Exception {
    withRawConnection((peer, connection) -> {
      connection.beginDrain(SHORT_DRAIN);
      connection.beginDrain(Duration.ofSeconds(5));
      require(peer.getInputStream().read() == -1, "deadline closes even an unbound stream");
      expectFailure(connection.closeAsync(), TransportDrainDeadlineException.class);
    });
  }

  /**
   * Armed socket can drain an admitted write.
   *
   * @throws Exception if the fixture operation fails
   */
  static void armedSocketCanDrainAnAdmittedWrite() throws Exception {
    withRawConnection((peer, connection) -> {
      try {
        var stream = get(connection.streams().orElseThrow().openBidirectionalStream());
        connection.beginDrain(Duration.ofSeconds(2));
        get(stream.write(ByteBuffer.wrap(new byte[] {11, 12, 13})));
        require(peer.getInputStream().read() == 11, "first admitted byte");
        require(peer.getInputStream().read() == 12, "second admitted byte");
        require(peer.getInputStream().read() == 13, "third admitted byte");
      } finally {
        get(connection.closeAsync());
      }
      require(peer.getInputStream().read() == -1, "clean close reaches the peer");
    });
  }

  /**
   * Test raw connection check used by {@code StagedDrainScenarios}, with {@code run} operations.
   */
  @FunctionalInterface
  private interface RawConnectionCheck {
    void run(Socket peer, DrainableTransportConnection connection) throws Exception;
  }

  private static void withRawConnection(RawConnectionCheck check) throws Exception {
    var accepted = new CompletableFuture<DrainableTransportConnection>();
    var server = new NioTcpStreamTransportProvider()
        .createServer(new TransportServerConfig("127.0.0.1", 0, Map.of()));
    server.setListener(new TransportListener() {
      @Override public void onConnection(TransportConnection connection) {
        accepted.complete((DrainableTransportConnection) connection);
      }

      @Override public void onFailure(Throwable failure) {
        accepted.completeExceptionally(failure);
      }
    });
    try {
      get(server.start());
      try (var peer = connect(server.localAddress().orElseThrow())) {
        var connection = get(accepted);
        try {
          check.run(peer, connection);
        } finally {
          get(connection.closeAsync().handle((done, error) -> null));
        }
      }
    } finally {
      get(server.stop());
    }
  }

  /**
   * Blocked factory does not keep socket open.
   *
   * @throws Exception if the fixture operation fails
   */
  static void blockedFactoryDoesNotKeepSocketOpen() throws Exception {
    var factoryEntered = new CountDownLatch(1);
    var releaseFactory = new CountDownLatch(1);
    var cleanupEntered = new CountDownLatch(1);
    var releaseCleanup = new CountDownLatch(1);
    var cleanupCauses = new LinkedBlockingQueue<Throwable>();
    var reported = new LinkedBlockingQueue<Throwable>();
    try (var executor = Executors.newSingleThreadExecutor()) {
      var staged = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
          new StagedPlayerEndpoint.Settings(true, 0, 1, 8, 1024), executor, (conn, player) -> {
            factoryEntered.countDown();
            await(releaseFactory);
            player.associate("approved-fixture");
            return new StreamPacketEndpoint.ApplicationBinding() {
              @Override public void onBytes(byte[] data) {
                throw new AssertionError("new input is not delivered during staging drain");
              }

              @Override public void onClosed(Throwable cause) {
                cleanupCauses.add(cause);
                cleanupEntered.countDown();
                await(releaseCleanup);
              }
            };
          }, reported::add, new StreamPacketEndpoint.DrainPolicy(SHORT_DRAIN)).orElseThrow();
      var listenerReady = false;
      try {
        get(staged.start());
        listenerReady = true;
        try (var peer = connect(staged.localAddress().orElseThrow())) {
          await(factoryEntered);
          expectFailure(staged.stopWithin(Duration.ofMillis(10)), TimeoutException.class);
          var stop = staged.stop();
          require(peer.getInputStream().read() == -1, "socket closed while factory remains blocked");
          require(!stop.toCompletableFuture().isDone(), "factory still owns the slot");
          require(staged.activeRoutes() == 1, "closing slot retained");
          releaseFactory.countDown();
          await(cleanupEntered);
          require(cleanupCauses.peek() instanceof TransportDrainDeadlineException,
              "cleanup gets the physical deadline");
          require(!stop.toCompletableFuture().isDone(), "active cleanup cannot be abandoned");
          releaseCleanup.countDown();
          expectFailure(stop, TransportDrainDeadlineException.class);
          require(staged.owner("approved-fixture").isEmpty(), "cleanup retired the exact owner");
          require(staged.activeRoutes() == 0 && staged.retiredAfterDrainDeadline() == 1,
              "deadline route retired and counted once");
          require(reported.poll(TIMEOUT, TimeUnit.SECONDS) == cleanupCauses.peek(),
              "observer receives the same primary failure");
        }
      } finally {
        releaseFactory.countDown();
        releaseCleanup.countDown();
        if (listenerReady) {
          staged.stop().toCompletableFuture().handle((done, error) -> null)
              .get(TIMEOUT, TimeUnit.SECONDS);
        }
      }
    }
  }

  /**
   * Stopped queued factory is not invoked.
   *
   * @throws Exception if the fixture operation fails
   */
  static void stoppedQueuedFactoryIsNotInvoked() throws Exception {
    var releaseExecutor = new CountDownLatch(1);
    var factoryCalls = new AtomicInteger();
    try (var executor = Executors.newSingleThreadExecutor()) {
      executor.execute(() -> await(releaseExecutor));
      var endpoint = StreamPacketEndpoint.withApplicationLifecycle(new NioTcpStreamTransportProvider(),
              0, 1, 8, 1024, executor,
          conn -> {
            factoryCalls.incrementAndGet();
            return data -> { };
          }, ignored -> { }, new StreamPacketEndpoint.DrainPolicy(SHORT_DRAIN));
      try {
        get(endpoint.start());
        try (var peer = connect(endpoint.localAddress().orElseThrow())) {
          long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
          while (endpoint.routeSnapshot().active() != 1 && System.nanoTime() - limit < 0) {
            Thread.sleep(5);
          }
          require(endpoint.routeSnapshot().active() == 1, "queued setup owns capacity");
          var stopped = endpoint.stop();
          require(peer.getInputStream().read() == -1, "queued binding cannot delay socket close");
          releaseExecutor.countDown();
          expectFailure(stopped, TransportDrainDeadlineException.class);
          require(factoryCalls.get() == 0, "queued factory never called after stop");
          require(endpoint.retiredAfterDrainDeadline() == 1, "queued deadline retired exactly once");
        }
      } finally {
        releaseExecutor.countDown();
        endpoint.stop().toCompletableFuture().handle((done, error) -> null)
            .get(TIMEOUT, TimeUnit.SECONDS);
      }
    }
  }

  private static Socket connect(InetSocketAddress address) throws Exception {
    var peer = new Socket();
    try {
      peer.setSoTimeout(TIMEOUT * 1000);
      peer.connect(address, TIMEOUT * 1000);
      return peer;
    } catch (Exception failure) {
      peer.close();
      throw failure;
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      require(latch.await(TIMEOUT, TimeUnit.SECONDS), "application latch timed out");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  private static <T> T get(CompletionStage<T> stage) throws Exception {
    return stage.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
  }

  private static void expectFailure(CompletionStage<?> stage, Class<? extends Throwable> expected)
      throws Exception {
    try {
      get(stage);
      throw new AssertionError("Expected " + expected.getSimpleName());
    } catch (ExecutionException failed) {
      require(expected.isInstance(failed.getCause()), "Wrong cause: " + failed.getCause());
    }
  }

  private static void require(boolean valid, String explanation) {
    if (!valid) {
      throw new AssertionError(explanation);
    }
  }
}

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

package com.tenio.core.transport.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.api.TransportProviderRegistry;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.api.TransportProvider;
import com.tenio.core.transport.api.TransportServer;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.channels.ServerSocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * Exercises managed transport endpoint behavior through {@code listenerAndExactConfigurationAreAppliedBeforeStart},
 * {@code duplicateStartSharesOneProviderAndTheSameReadinessStage}, {@code
 * stopBeforeStartDoesNotCreateServerAndPreventsRestart} and related scenarios.
 */
class ManagedTransportEndpointTest {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 5;

    /**
     * Future wait seconds for this fixture.
     */
    private static final int FUTURE_WAIT_SECONDS = 2;

    /**
     * Creates a test instance for JUnit.
     */
    ManagedTransportEndpointTest() {
    }

  private static final TransportServerConfig CONFIG =
      new TransportServerConfig("127.0.0.1", 0, Map.of("profile", "fixture"));
  private static final TransportListener LISTENER = new TransportListener() {
    @Override public void onConnection(TransportConnection connection) { }
    @Override public void onFailure(Throwable cause) { }
  };

  /**
   * Tests listener and exact configuration are applied before start.
   */
  @Test
  void listenerAndExactConfigurationAreAppliedBeforeStart() {
    Fixture fixture = new Fixture();
    assertEquals(ManagedTransportEndpoint.State.NEW, fixture.endpoint.state());
    assertTrue(fixture.events.isEmpty());

    var startup = fixture.endpoint.start();

    assertEquals(List.of("create", "listener", "start"), fixture.events);
    assertEquals(ManagedTransportEndpoint.State.STARTING, fixture.endpoint.state());
    assertFalse(startup.toCompletableFuture().isDone());
    fixture.started.complete(null);
    startup.toCompletableFuture().join();
    assertEquals(ManagedTransportEndpoint.State.RUNNING, fixture.endpoint.state());
  }

  /**
   * Tests duplicate start shares one provider and the same readiness stage.
   */
  @Test
  void duplicateStartSharesOneProviderAndTheSameReadinessStage() {
    Fixture fixture = new Fixture();
    var first = fixture.endpoint.start();
    assertSame(first, fixture.endpoint.start());
    fixture.started.complete(null);
    assertSame(first, fixture.endpoint.start());
    assertEquals(List.of("create", "listener", "start"), fixture.events);
  }

  /**
   * Tests stop before start does not create server and prevents restart.
   */
  @Test
  void stopBeforeStartDoesNotCreateServerAndPreventsRestart() {
    Fixture fixture = new Fixture();
    var stop = fixture.endpoint.stop();
    stop.toCompletableFuture().join();
    assertSame(stop, fixture.endpoint.stop());
    assertEquals(ManagedTransportEndpoint.State.STOPPED, fixture.endpoint.state());
    assertInstanceOf(IllegalStateException.class, failure(fixture.endpoint.start()));
    assertTrue(fixture.events.isEmpty());
  }

  /**
   * Tests stop during startup waits for startup before calling provider stop.
   */
  @Test
  void stopDuringStartupWaitsForStartupBeforeCallingProviderStop() {
    Fixture fixture = new Fixture();
    var start = fixture.endpoint.start();
    var stop = fixture.endpoint.stop();
    assertSame(stop, fixture.endpoint.stop());
    assertFalse(stop.toCompletableFuture().isDone());
    assertEquals(List.of("create", "listener", "start"), fixture.events);
    assertInstanceOf(IllegalStateException.class, failure(fixture.endpoint.start()));

    fixture.started.complete(null);
    start.toCompletableFuture().join();
    assertEquals(List.of("create", "listener", "start", "stop"), fixture.events);
    assertEquals(ManagedTransportEndpoint.State.STOPPING, fixture.endpoint.state());
    fixture.stopped.complete(null);
    stop.toCompletableFuture().join();
    assertEquals(ManagedTransportEndpoint.State.STOPPED, fixture.endpoint.state());
  }

  /**
   * Tests duplicate stop calls provider only once and settles after cleanup.
   */
  @Test
  void duplicateStopCallsProviderOnlyOnceAndSettlesAfterCleanup() {
    Fixture fixture = runningFixture();
    var stop = fixture.endpoint.stop();
    assertSame(stop, fixture.endpoint.stop());
    assertFalse(stop.toCompletableFuture().isDone());
    assertEquals(ManagedTransportEndpoint.State.STOPPING, fixture.endpoint.state());
    fixture.stopped.complete(null);
    stop.toCompletableFuture().join();
    assertSame(stop, fixture.endpoint.stop());
    assertEquals(List.of("create", "listener", "start", "stop"), fixture.events);
  }

  /**
   * Tests cancelling start and stop observations does not cancel provider operations.
   */
  @Test
  void cancellingStartAndStopObservationsDoesNotCancelProviderOperations() {
    Fixture fixture = new Fixture();
    var start = fixture.endpoint.start();
    assertTrue(start.toCompletableFuture().cancel(false));
    assertFalse(start.toCompletableFuture().isDone());
    var stop = fixture.endpoint.stop();
    assertTrue(stop.toCompletableFuture().cancel(false));
    assertFalse(stop.toCompletableFuture().isDone());

    fixture.started.complete(null);
    fixture.stopped.complete(null);
    start.toCompletableFuture().join();
    stop.toCompletableFuture().join();
    assertEquals(ManagedTransportEndpoint.State.STOPPED, fixture.endpoint.state());
  }

  /**
   * Tests missing provider leaves no resource to stop.
   */
  @Test
  void missingProviderLeavesNoResourceToStop() {
    var endpoint = endpoint(new TransportProviderRegistry());
    assertInstanceOf(IllegalArgumentException.class, failure(endpoint.start()));
    endpoint.stop().toCompletableFuture().join();
    assertEquals(ManagedTransportEndpoint.State.FAILED, endpoint.state());
  }

  /**
   * Tests throwing factory settles startup and empty cleanup.
   */
  @Test
  void throwingFactorySettlesStartupAndEmptyCleanup() {
    var error = new IllegalStateException("synthetic factory failure");
    var endpoint = endpoint(registry(config -> {
      throw error;
    }));
    assertSame(error, failure(endpoint.start()));
    endpoint.stop().toCompletableFuture().join();
    assertEquals(ManagedTransportEndpoint.State.FAILED, endpoint.state());
  }

  /**
   * Tests null factory result is not treated as ready.
   */
  @Test
  void nullFactoryResultIsNotTreatedAsReady() {
    var endpoint = endpoint(registry(config -> null));
    assertInstanceOf(NullPointerException.class, failure(endpoint.start()));
    endpoint.stop().toCompletableFuture().join();
    assertEquals(ManagedTransportEndpoint.State.FAILED, endpoint.state());
  }

  /**
   * Tests listener failure rolls back created server without starting it.
   */
  @Test
  void listenerFailureRollsBackCreatedServerWithoutStartingIt() {
    Fixture fixture = new Fixture();
    fixture.listenerFailure = new IllegalStateException("synthetic listener failure");
    var start = fixture.endpoint.start();
    assertEquals(List.of("create", "listener", "stop"), fixture.events);
    assertFalse(start.toCompletableFuture().isDone());
    fixture.stopped.complete(null);
    assertSame(fixture.listenerFailure, failure(start));
  }

  /**
   * Tests synchronous start failure rolls back created server.
   */
  @Test
  void synchronousStartFailureRollsBackCreatedServer() {
    Fixture fixture = new Fixture();
    fixture.startFailure = new IllegalStateException("synthetic start failure");
    var start = fixture.endpoint.start();
    assertEquals(List.of("create", "listener", "start", "stop"), fixture.events);
    assertFalse(start.toCompletableFuture().isDone());
    fixture.stopped.complete(null);
    assertSame(fixture.startFailure, failure(start));
  }

  /**
   * Tests null start stage triggers cleanup.
   */
  @Test
  void nullStartStageTriggersCleanup() {
    Fixture fixture = new Fixture();
    fixture.nullStart = true;
    var start = fixture.endpoint.start();
    assertEquals(List.of("create", "listener", "start", "stop"), fixture.events);
    fixture.stopped.complete(null);
    assertInstanceOf(NullPointerException.class, failure(start));
  }

  /**
   * Tests failed startup includes cleanup failure and stop reports own failure.
   */
  @Test
  void failedStartupIncludesCleanupFailureAndStopReportsOwnFailure() {
    Fixture fixture = new Fixture();
    var start = fixture.endpoint.start();
    var stop = fixture.endpoint.stop();
    var bindFailure = new IOException("synthetic bind failure");
    var stopFailure = new IOException("synthetic rollback failure");
    fixture.started.completeExceptionally(bindFailure);
    assertFalse(start.toCompletableFuture().isDone());
    fixture.stopped.completeExceptionally(stopFailure);
    assertSame(bindFailure, failure(start));
    assertSame(stopFailure, bindFailure.getSuppressed()[0]);
    assertSame(stopFailure, failure(stop));
    assertEquals(ManagedTransportEndpoint.State.FAILED, fixture.endpoint.state());
  }

  /**
   * Tests shared start and cleanup failure is not suppressed onto itself.
   */
  @Test
  void sharedStartAndCleanupFailureIsNotSuppressedOntoItself() {
    Fixture fixture = new Fixture();
    var start = fixture.endpoint.start();
    var same = new IOException("the same provider failure");
    fixture.started.completeExceptionally(same);
    fixture.stopped.completeExceptionally(same);
    assertSame(same, failure(start));
    assertSame(same, failure(fixture.endpoint.stop()));
    assertEquals(0, same.getSuppressed().length);
  }

  /**
   * Tests synchronous stop failure is returned and not retried.
   */
  @Test
  void synchronousStopFailureIsReturnedAndNotRetried() {
    Fixture fixture = runningFixture();
    fixture.stopFailure = new IllegalStateException("synthetic stop failure");
    var stop = fixture.endpoint.stop();
    assertSame(fixture.stopFailure, failure(stop));
    assertSame(stop, fixture.endpoint.stop());
    assertEquals(ManagedTransportEndpoint.State.FAILED, fixture.endpoint.state());
    assertEquals(List.of("create", "listener", "start", "stop"), fixture.events);
  }

  /**
   * Tests null stop stage is not treated as successful cleanup.
   */
  @Test
  void nullStopStageIsNotTreatedAsSuccessfulCleanup() {
    Fixture fixture = runningFixture();
    fixture.nullStop = true;
    assertInstanceOf(NullPointerException.class, failure(fixture.endpoint.stop()));
    assertEquals(ManagedTransportEndpoint.State.FAILED, fixture.endpoint.state());
  }

  /**
   * Tests concurrent caller can request stop while factory is running.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void concurrentCallerCanRequestStopWhileFactoryIsRunning() throws Exception {
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Fixture fixture = new Fixture();
    var endpoint = endpoint(registry(config -> {
      arrived.countDown();
      try {
        assertTrue(release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      } catch (InterruptedException error) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(error);
      }
      return fixture.server;
    }));
    try (var pool = Executors.newFixedThreadPool(2)) {
      var pendingStartCall = pool.submit(endpoint::start);
      try {
        assertTrue(arrived.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        var stop = pool.submit(endpoint::stop).get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertFalse(stop.toCompletableFuture().isDone());
        release.countDown();
        var start = pendingStartCall.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        fixture.started.complete(null);
        fixture.stopped.complete(null);
        start.toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        stop.toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals(ManagedTransportEndpoint.State.STOPPED, endpoint.state());
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests real loopback fixture is bound before readiness and released on stop.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void realLoopbackFixtureIsBoundBeforeReadinessAndReleasedOnStop() throws Exception {
    try (ServerSocketChannel socket = ServerSocketChannel.open()) {
      var endpoint = endpoint(registry(config -> socketServer(socket, config)));
      endpoint.start().toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      try (Socket client = new Socket()) {
        client.connect(socket.getLocalAddress(), 2000);
        assertTrue(client.isConnected());
      }
      endpoint.stop().toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      assertFalse(socket.isOpen());
      assertEquals(ManagedTransportEndpoint.State.STOPPED, endpoint.state());
    }
  }

  /**
   * Tests real bind conflict closes only the fixture owned socket.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void realBindConflictClosesOnlyTheFixtureOwnedSocket() throws Exception {
    try (ServerSocketChannel occupied = ServerSocketChannel.open();
         ServerSocketChannel candidate = ServerSocketChannel.open()) {
      occupied.bind(new InetSocketAddress("127.0.0.1", 0));
      int port = ((InetSocketAddress) occupied.getLocalAddress()).getPort();
      var config = new TransportServerConfig("127.0.0.1", port, Map.of());
      var endpoint = new ManagedTransportEndpoint(
          registry(input -> socketServer(candidate, input)), "fixture", config, LISTENER);

      assertInstanceOf(BindException.class, failure(endpoint.start()));
      endpoint.stop().toCompletableFuture().join();

      assertFalse(candidate.isOpen());
      assertEquals(ManagedTransportEndpoint.State.FAILED, endpoint.state());
      try (Socket client = new Socket()) {
        client.connect(occupied.getLocalAddress(), 2000);
        assertTrue(client.isConnected());
      }
    }
  }

  private static TransportServer socketServer(ServerSocketChannel socket,
                                              TransportServerConfig config) {
    return new TransportServer() {
      @Override public void setListener(TransportListener listener) {
        assertSame(LISTENER, listener);
      }
      @Override public CompletionStage<Void> start() {
        try {
          socket.bind(new InetSocketAddress(config.bindAddress(), config.port()));
          return CompletableFuture.completedStage(null);
        } catch (IOException error) {
          return CompletableFuture.failedStage(error);
        }
      }
      @Override public CompletionStage<Void> stop() {
        try {
          socket.close();
          return CompletableFuture.completedStage(null);
        } catch (IOException error) {
          return CompletableFuture.failedStage(error);
        }
      }
    };
  }

  /**
   * Tests registry lookup uses the same provider id normalization as registration.
   */
  @Test
  void registryLookupUsesTheSameProviderIdNormalizationAsRegistration() {
    var registry = registry(config -> null);
    assertSame(registry.find("fixture").orElseThrow(), registry.find(" fixture ").orElseThrow());
    assertTrue(registry.find(" ").isEmpty());
  }

  private static Throwable failure(CompletionStage<Void> stage) {
    var future = stage.toCompletableFuture();
    assertTrue(future.isDone(), "expected an already settled stage");
    return assertThrows(CompletionException.class, future::join).getCause();
  }

  private static Fixture runningFixture() {
    Fixture fixture = new Fixture();
    fixture.endpoint.start();
    fixture.started.complete(null);
    return fixture;
  }

  private static ManagedTransportEndpoint endpoint(TransportProviderRegistry registry) {
    return new ManagedTransportEndpoint(registry, "fixture", CONFIG, LISTENER);
  }

  private static TransportProviderRegistry registry(
      Function<TransportServerConfig, TransportServer> factory) {
    var registry = new TransportProviderRegistry();
    registry.register(new TransportProvider() {
      @Override public String id() { return " fixture "; }
      @Override public TransportCapabilities capabilities() {
        return TransportCapabilities.reliableOrdered(false);
      }
      @Override public TransportServer createServer(TransportServerConfig config) {
        return factory.apply(config);
      }
    });
    return registry;
  }

  /**
   * Test fixture carrying {@code events}, {@code started}, {@code stopped}, {@code listenerFailure}, {@code
   * startFailure} for {@code ManagedTransportEndpointTest}.
   */
  private static final class Fixture {
    final List<String> events;
    final CompletableFuture<Void> started;
    final CompletableFuture<Void> stopped;
    RuntimeException listenerFailure;
    RuntimeException startFailure;
    RuntimeException stopFailure;
    boolean nullStart;
    boolean nullStop;
    final TransportServer server;
    final ManagedTransportEndpoint endpoint;

    /** Creates independent transport fixture state. */
    private Fixture() {
      this.events = new ArrayList<>();
      this.started = new CompletableFuture<>();
      this.stopped = new CompletableFuture<>();
      this.server = new TransportServer() {
        @Override public void setListener(TransportListener listener) {
          assertSame(LISTENER, listener);
          events.add("listener");
          if (listenerFailure != null) {
            throw listenerFailure;
          }
        }
        @Override public CompletionStage<Void> start() {
          events.add("start");
          if (startFailure != null) {
            throw startFailure;
          }
          return nullStart ? null : started;
        }
        @Override public CompletionStage<Void> stop() {
          events.add("stop");
          if (stopFailure != null) {
            throw stopFailure;
          }
          return nullStop ? null : stopped;
        }
      };
      this.endpoint = endpoint(registry(config -> {
        assertSame(CONFIG, config);
        events.add("create");
        return server;
      }));
    }
  }
}

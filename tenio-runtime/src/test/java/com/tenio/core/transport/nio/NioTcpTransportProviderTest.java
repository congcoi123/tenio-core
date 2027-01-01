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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.api.TransportProviderRegistry;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.lifecycle.ManagedTransportEndpoint;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Exercises nio tcp transport provider behavior through {@code
 * stableIdAndLifecycleOnlyCapabilitiesMatchAcceptedConnection}, {@code
 * creationDoesNotBindAndDifferentServersAreIndependent}, {@code
 * rejectsUnsupportedOptionsAndInvalidBacklogWithoutStarting} and related scenarios.
 */
class NioTcpTransportProviderTest {

    /**
     * Creates a test instance for JUnit.
     */
    NioTcpTransportProviderTest() {
    }

  /**
   * Loopback address used for the provider fixture.
   */
  private static final String LOOPBACK = "127.0.0.1";
  /**
   * Maximum wait for a fixture operation to complete.
   */
  private static final int TIMEOUT = 4;
  private static final NioTcpTransportProvider PROVIDER = new NioTcpTransportProvider();

  /**
   * Tests stable id and lifecycle only capabilities match accepted connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stableIdAndLifecycleOnlyCapabilitiesMatchAcceptedConnection() throws Exception {
    assertEquals("nio-tcp", PROVIDER.id());
    assertFalse(PROVIDER.capabilities().reliableOrderedStream());
    assertFalse(PROVIDER.capabilities().unreliableDatagrams());
    try (Fixture fixture = new Fixture(); Socket peer = fixture.connect()) {
      var accepted = fixture.take();
      assertEquals(PROVIDER.capabilities(), accepted.capabilities());
      assertTrue(accepted.streams().isEmpty());
      assertTrue(accepted.messages().isEmpty());
      assertTrue(accepted.datagrams().isEmpty());
      assertTrue(peer.isConnected());
    }
  }

  /**
   * Tests creation does not bind and different servers are independent.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void creationDoesNotBindAndDifferentServersAreIndependent() throws Exception {
    var first = PROVIDER.createServer(config(0));
    var second = PROVIDER.createServer(config(0));
    assertNotEquals(first, second);
    assertTrue(first.localAddress().isEmpty());
    assertTrue(second.localAddress().isEmpty());
    complete(first.stop());
    complete(second.stop());
  }

  /**
   * Tests rejects unsupported options and invalid backlog without starting.
   */
  @Test
  void rejectsUnsupportedOptionsAndInvalidBacklogWithoutStarting() {
    assertThrows(IllegalArgumentException.class, () -> PROVIDER.createServer(
        new TransportServerConfig(LOOPBACK, 0, Map.of("unknown", "1"))));
    for (String invalid : List.of("0", "-1", "x", "99999999999")) {
      assertThrows(IllegalArgumentException.class, () -> PROVIDER.createServer(
          new TransportServerConfig(LOOPBACK, 0, Map.of("backlog", invalid))));
    }
  }

  /**
   * Tests accepts A configured backlog and publishes the actual ephemeral address.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void acceptsAConfiguredBacklogAndPublishesTheActualEphemeralAddress() throws Exception {
    var config = new TransportServerConfig(LOOPBACK, 0, Map.of("backlog", "8"));
    var probe = new Probe();
    var server = PROVIDER.createServer(config);
    try {
      server.setListener(probe);
      complete(server.start());
      var bound = server.localAddress().orElseThrow();
      assertTrue(bound.getPort() > 0);
      assertTrue(bound.getAddress().isLoopbackAddress());
    } finally {
      complete(server.stop());
    }
    assertTrue(server.localAddress().isEmpty());
  }

  /**
   * Tests missing listener fails before bind and can be corrected.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void missingListenerFailsBeforeBindAndCanBeCorrected() throws Exception {
    var server = PROVIDER.createServer(config(0));
    try {
      assertInstanceOf(IllegalStateException.class, failure(server.start()));
      assertTrue(server.localAddress().isEmpty());
      assertThrows(NullPointerException.class, () -> server.setListener(null));
      server.setListener(new Probe());
      complete(server.start());
    } finally {
      complete(server.stop());
    }
  }

  /**
   * Tests running server does not allow listener replacement.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void runningServerDoesNotAllowListenerReplacement() throws Exception {
    try (Fixture fixture = new Fixture()) {
      assertThrows(IllegalStateException.class, () -> fixture.server.setListener(new Probe()));
    }
  }

  /**
   * Tests repeated start uses the same readiness and does not rebind.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void repeatedStartUsesTheSameReadinessAndDoesNotRebind() throws Exception {
    var server = PROVIDER.createServer(config(0));
    server.setListener(new Probe());
    try {
      var first = server.start();
      assertSame(first, server.start());
      complete(first);
      var address = server.localAddress().orElseThrow();
      assertSame(first, server.start());
      assertEquals(address, server.localAddress().orElseThrow());
    } finally {
      complete(server.stop());
    }
  }

  /**
   * Tests stop before start is idempotent and makes the server single use.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopBeforeStartIsIdempotentAndMakesTheServerSingleUse() throws Exception {
    var server = PROVIDER.createServer(config(0));
    var stop = server.stop();
    complete(stop);
    assertSame(stop, server.stop());
    assertInstanceOf(IllegalStateException.class, failure(server.start()));
    assertThrows(IllegalStateException.class, () -> server.setListener(new Probe()));
  }

  /**
   * Tests idle stop wakes selector and clears bound address.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void idleStopWakesSelectorAndClearsBoundAddress() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var stop = fixture.server.stop();
      complete(stop);
      assertSame(stop, fixture.server.stop());
      assertTrue(fixture.server.localAddress().isEmpty());
      assertInstanceOf(IllegalStateException.class, failure(fixture.server.start()));
    }
  }

  /**
   * Tests accepted connection reports the client endpoint and closes physically.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void acceptedConnectionReportsTheClientEndpointAndClosesPhysically() throws Exception {
    try (Fixture fixture = new Fixture(); Socket peer = fixture.connect()) {
      var accepted = fixture.take();
      assertEquals(peer.getLocalSocketAddress(), accepted.remoteAddress().orElseThrow());
      complete(accepted.closeAsync());
      assertEquals(-1, peer.getInputStream().read());
    }
  }

  /**
   * Tests multiple accepted connections have distinct physical ids.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void multipleAcceptedConnectionsHaveDistinctPhysicalIds() throws Exception {
    try (Fixture fixture = new Fixture(); Socket firstPeer = fixture.connect();
         Socket secondPeer = fixture.connect()) {
      var first = fixture.take();
      var second = fixture.take();
      assertNotEquals(first.id(), second.id());
      assertTrue(firstPeer.isConnected());
      assertTrue(secondPeer.isConnected());
      assertTrue(fixture.probe.connections.isEmpty());
    }
  }

  /**
   * Tests stopping does not close already transferred connections.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stoppingDoesNotCloseAlreadyTransferredConnections() throws Exception {
    try (Fixture fixture = new Fixture(); Socket peer = fixture.connect()) {
      var accepted = fixture.take();
      complete(fixture.server.stop());
      assertTrue(accepted.remoteAddress().isPresent());
      complete(accepted.closeAsync());
      assertEquals(-1, peer.getInputStream().read());
    }
  }

  /**
   * Tests occupied port fails startup without taking the other listeners socket.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void occupiedPortFailsStartupWithoutTakingTheOtherListenersSocket() throws Exception {
    try (ServerSocketChannel occupied = ServerSocketChannel.open()) {
      occupied.bind(new InetSocketAddress(LOOPBACK, 0));
      var address = (InetSocketAddress) occupied.getLocalAddress();
      var probe = new Probe();
      var failed = PROVIDER.createServer(config(address.getPort()));
      failed.setListener(probe);

      assertInstanceOf(BindException.class, failure(failed.start()));
      complete(failed.stop());
      assertTrue(failed.localAddress().isEmpty());
      assertTrue(probe.failures.isEmpty());
      try (Socket peer = connect(address); SocketChannel other = occupied.accept()) {
        assertTrue(peer.isConnected());
        assertTrue(other.isOpen());
      }
    }
  }

  /**
   * Tests throwing listener closes untransferred socket and reports original failure.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void throwingListenerClosesUntransferredSocketAndReportsOriginalFailure() throws Exception {
    var exception = new IllegalStateException("synthetic application callback failure");
    var probe = new Probe();
    probe.callback = ignored -> {
      throw exception;
    };
    var server = PROVIDER.createServer(config(0));
    server.setListener(probe);
    complete(server.start());
    try (Socket peer = connect(server.localAddress().orElseThrow())) {
      assertSame(exception, probe.failures.poll(TIMEOUT, TimeUnit.SECONDS));
      assertEquals(-1, peer.getInputStream().read());
      assertSame(exception, failure(server.stop()));
      assertTrue(server.localAddress().isEmpty());
    } finally {
      server.stop();
    }
  }

  /**
   * Tests secondary failure during failure notification is suppressed.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void secondaryFailureDuringFailureNotificationIsSuppressed() throws Exception {
    var first = new IllegalStateException("synthetic application callback failure");
    var next = new IllegalStateException("synthetic failure observer error");
    var server = PROVIDER.createServer(config(0));
    server.setListener(new TransportListener() {
      @Override public void onConnection(TransportConnection ignored) { throw first; }
      @Override public void onFailure(Throwable ignored) { throw next; }
    });
    complete(server.start());
    try (Socket peer = connect(server.localAddress().orElseThrow())) {
      assertEquals(-1, peer.getInputStream().read());
      assertSame(first, failure(server.stop()));
      assertEquals(1, first.getSuppressed().length);
      assertSame(next, first.getSuppressed()[0]);
    } finally {
      server.stop();
    }
  }

  /**
   * Tests stop waits for admitted callback but leaves handed off socket alone.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopWaitsForAdmittedCallbackButLeavesHandedOffSocketAlone() throws Exception {
    var probe = new Probe();
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    probe.callback = ignored -> {
      arrived.countDown();
      await(release);
    };
    try (Fixture fixture = new Fixture(probe); Socket peer = fixture.connect()) {
      try {
        assertTrue(arrived.await(TIMEOUT, TimeUnit.SECONDS));
        var stop = fixture.server.stop();
        assertFalse(stop.toCompletableFuture().isDone());
        release.countDown();
        var accepted = fixture.take();
        complete(stop);
        assertTrue(accepted.remoteAddress().isPresent());
        complete(accepted.closeAsync());
        assertEquals(-1, peer.getInputStream().read());
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests listener can request asynchronous stop from within its callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void listenerCanRequestAsynchronousStopFromWithinItsCallback() throws Exception {
    var probe = new Probe();
    var server = PROVIDER.createServer(config(0));
    AtomicReference<CompletionStage<Void>> stop = new AtomicReference<>();
    probe.callback = ignored -> stop.set(server.stop());
    server.setListener(probe);
    complete(server.start());
    try (Socket peer = connect(server.localAddress().orElseThrow())) {
      var accepted = probe.connections.poll(TIMEOUT, TimeUnit.SECONDS);
      assertNotNull(accepted);
      try {
        complete(stop.get());
        assertSame(stop.get(), server.stop());
      } finally {
        complete(accepted.closeAsync());
      }
      assertEquals(-1, peer.getInputStream().read());
    } finally {
      complete(server.stop());
    }
  }

  /**
   * Tests detached stop cancellation does not cancel selector cleanup.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void detachedStopCancellationDoesNotCancelSelectorCleanup() throws Exception {
    var probe = new Probe();
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    probe.callback = ignored -> {
      arrived.countDown();
      await(release);
    };
    try (Fixture fixture = new Fixture(probe); Socket peer = fixture.connect()) {
      try {
        assertTrue(arrived.await(TIMEOUT, TimeUnit.SECONDS));
        var stop = fixture.server.stop();
        assertTrue(stop.toCompletableFuture().cancel(false));
        assertFalse(stop.toCompletableFuture().isDone());
        release.countDown();
        complete(stop);
        complete(fixture.take().closeAsync());
        assertEquals(-1, peer.getInputStream().read());
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests stop releases the bound port for another independent server.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stopReleasesTheBoundPortForAnotherIndependentServer() throws Exception {
    InetSocketAddress bound;
    try (Fixture fixture = new Fixture()) {
      bound = fixture.server.localAddress().orElseThrow();
      complete(fixture.server.stop());
    }
    var replacement = PROVIDER.createServer(config(bound.getPort()));
    replacement.setListener(new Probe());
    try {
      complete(replacement.start());
      assertEquals(bound, replacement.localAddress().orElseThrow());
    } finally {
      complete(replacement.stop());
    }
  }

  /**
   * Tests repeated accept and close cycles use distinct ids and do not leak callbacks.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void repeatedAcceptAndCloseCyclesUseDistinctIdsAndDoNotLeakCallbacks() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var ids = new HashSet<>();
      for (int i = 0; i < 24; i++) {
        try (Socket peer = fixture.connect()) {
          var connection = fixture.take();
          assertTrue(ids.add(connection.id()));
          complete(connection.closeAsync());
          assertEquals(-1, peer.getInputStream().read());
        }
      }
      assertEquals(24, ids.size());
      assertTrue(fixture.probe.connections.isEmpty());
      assertTrue(fixture.probe.failures.isEmpty());
    }
  }

  /**
   * Tests concurrent lifecycle calls complete without leaving listening address.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void concurrentLifecycleCallsCompleteWithoutLeavingListeningAddress() throws Exception {
    for (int i = 0; i < 12; i++) {
      var server = PROVIDER.createServer(config(0));
      server.setListener(new Probe());
      try (var executor = Executors.newFixedThreadPool(2)) {
        var startCall = executor.submit(server::start);
        var stopCall = executor.submit(server::stop);
        var startup = startCall.get(TIMEOUT, TimeUnit.SECONDS);
        complete(stopCall.get(TIMEOUT, TimeUnit.SECONDS));
        startup.handle((value, error) -> null).toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        assertTrue(server.localAddress().isEmpty());
      } finally {
        complete(server.stop());
      }
    }
  }

  /**
   * Tests explicitly registered provider works with managed endpoint.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void explicitlyRegisteredProviderWorksWithManagedEndpoint() throws Exception {
    var registry = new TransportProviderRegistry();
    assertTrue(registry.providers().isEmpty());
    registry.register(PROVIDER);
    var endpoint = new ManagedTransportEndpoint(registry, PROVIDER.id(), config(0), new Probe());
    try {
      complete(endpoint.start());
      assertEquals(ManagedTransportEndpoint.State.RUNNING, endpoint.state());
    } finally {
      complete(endpoint.stop());
    }
    assertEquals(ManagedTransportEndpoint.State.STOPPED, endpoint.state());
  }

  private static TransportServerConfig config(int port) {
    return new TransportServerConfig(LOOPBACK, port, Map.of());
  }

  private static Socket connect(InetSocketAddress address) throws Exception {
    var peer = new Socket();
    try {
      peer.connect(address, TIMEOUT * 1000);
      peer.setSoTimeout(TIMEOUT * 1000);
      return peer;
    } catch (Exception failure) {
      peer.close();
      throw failure;
    }
  }

  private static void complete(CompletionStage<Void> stage)
      throws InterruptedException, ExecutionException, TimeoutException {
    stage.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
  }

  private static Throwable failure(CompletionStage<Void> stage) throws Exception {
    var outcome = stage.handle((value, error) -> error).toCompletableFuture()
        .get(TIMEOUT, TimeUnit.SECONDS);
    assertNotNull(outcome);
    return outcome instanceof CompletionException wrapped ? wrapped.getCause() : outcome;
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(TIMEOUT, TimeUnit.SECONDS));
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(error);
    }
  }

  /**
   * Test probe used by {@code NioTcpTransportProviderTest}, with {@code onConnection}, {@code onFailure} operations.
   */
  private static final class Probe implements TransportListener {
    final LinkedBlockingQueue<TransportConnection> connections;
    final LinkedBlockingQueue<Throwable> failures;
    Consumer<TransportConnection> callback;

    /** Creates the connection, failure, and callback observations for this probe. */
    private Probe() {
      this.connections = new LinkedBlockingQueue<>();
      this.failures = new LinkedBlockingQueue<>();
      this.callback = ignored -> { };
    }

    @Override
    public void onConnection(TransportConnection connection) {
      callback.accept(connection);
      connections.add(connection);
    }

    @Override
    public void onFailure(Throwable cause) {
      failures.add(cause);
    }
  }

  /**
   * Test fixture used by {@code NioTcpTransportProviderTest}, with {@code connect}, {@code take}, {@code close}
   * operations.
   */
  private static final class Fixture implements AutoCloseable {
    final NioTcpTransportServer server;
    final Probe probe;
    final List<TransportConnection> accepted;

    Fixture() throws Exception {
      this(new Probe());
    }

    Fixture(Probe probe) throws Exception {
      this.accepted = new ArrayList<>();
      this.probe = probe;
      server = PROVIDER.createServer(config(0));
      server.setListener(probe);
      try {
        complete(server.start());
      } catch (Exception failure) {
        try {
          complete(server.stop());
        } catch (Exception cleanup) {
          failure.addSuppressed(cleanup);
        }
        throw failure;
      }
    }

    Socket connect() throws Exception {
      return NioTcpTransportProviderTest.connect(server.localAddress().orElseThrow());
    }

    TransportConnection take() throws Exception {
      var connection = probe.connections.poll(TIMEOUT, TimeUnit.SECONDS);
      assertNotNull(connection);
      accepted.add(connection);
      return connection;
    }

    @Override
    public void close() {
      try {
        complete(server.stop());
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException(interrupted);
      } catch (ExecutionException | TimeoutException failure) {
        throw new IllegalStateException(failure);
      } finally {
        probe.connections.drainTo(accepted);
        for (TransportConnection connection : accepted) {
          connection.closeAsync().toCompletableFuture().join();
        }
      }
    }
  }
}

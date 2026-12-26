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

import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Loopback-only checks usable without Maven dependencies. */
final class LocalStagingPilotScenarios {
  private static final int TIMEOUT_SECONDS = 5;

  private LocalStagingPilotScenarios() { }

  /**
   * Verify all.
   *
   * @throws Exception if the fixture operation fails
   */
  static void verifyAll() throws Exception {
    disabledDoesNotOpenOrCallApplication();
    planRejectsOversizedEnvelope();
    System.out.println(healthyConcurrentClientsAndRebind().line());
    bindConflictDoesNotBecomeReady();
    stopBeforeStartDoesNotBind();
    observedTimeoutDoesNotPermitRestart();
    concurrentStartAndStopAlwaysTerminates();
  }

  /**
   * Disabled does not open or call application.
   *
   * @throws Exception if the fixture operation fails
   */
  static void disabledDoesNotOpenOrCallApplication() throws Exception {
    var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), LocalStagingPilot.Plan.disabled(),
        runnable -> { throw new AssertionError("disabled pilot dispatched work"); },
        (connection, player) -> { throw new AssertionError("disabled pilot opened binding"); },
        failure -> { throw new AssertionError("disabled pilot reported a transport error"); });
    require(pilot.snapshot().state() == LocalStagingPilot.State.DISABLED, "disabled initially");
    expectFailure(pilot.start(), IllegalStateException.class);
    get(pilot.stop());
    var after = pilot.snapshot();
    require(after.state() == LocalStagingPilot.State.DISABLED, "disabled remains disabled");
    require(after.address().isEmpty() && after.routes().admitted() == 0, "no listener or routes");
  }

  /**
   * Plan rejects oversized envelope.
   */
  static void planRejectsOversizedEnvelope() {
    for (var settings : List.of(
        new StagedPlayerEndpoint.Settings(true, 0, 65, 16, 1024),
        new StagedPlayerEndpoint.Settings(true, 0, 1, 257, 1024),
        new StagedPlayerEndpoint.Settings(true, 0, 64, 16, 1024 * 1024),
        new StagedPlayerEndpoint.Settings(true, 0, 1, 16, Integer.MAX_VALUE))) {
      try {
        new LocalStagingPilot.Plan(settings, StreamPacketEndpoint.DrainPolicy.defaults());
        throw new AssertionError("oversized pilot accepted: " + settings);
      } catch (IllegalArgumentException expected) {
        // Rejected before creating a server or starting an executor.
      }
    }
    require(plan(0, 4).accountedBufferBytes() == 4L * (64 + 528) * 1024,
        "envelope uses configured route count and long arithmetic");
  }

  /**
   * Supplies healthy concurrent clients and rebind for the fixture.
   *
   * @return the workload supplied by the fixture
   * @throws Exception if the fixture operation fails
   */
  static Workload healthyConcurrentClientsAndRebind() throws Exception {
    int peers = 4;
    int rounds = 24;
    var activeClients = new CountDownLatch(peers);
    var finishClients = new CountDownLatch(1);
    var receiverIds = new AtomicInteger();
    var errors = new LinkedBlockingQueue<Throwable>();
    List<Long> timings = Collections.synchronizedList(new ArrayList<>());
    try (var application = Executors.newFixedThreadPool(peers);
         var clients = Executors.newVirtualThreadPerTaskExecutor()) {
      StagedPlayerEndpoint.ApplicationFactory echo = (connection, player) -> {
        player.associate("fixture-" + receiverIds.incrementAndGet());
        return bytes -> player.write(ByteBuffer.wrap(bytes));
      };
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(),
              plan(0, peers), application, echo, errors::add);
      int boundPort;
      try {
        get(pilot.start());
        get(pilot.start());
        var ready = pilot.snapshot();
        require(ready.state() == LocalStagingPilot.State.READY, "pilot ready after bind");
        var address = ready.address().orElseThrow();
        require(address.getAddress().isLoopbackAddress(), "only loopback");
        boundPort = address.getPort();
        var work = new ArrayList<Future<Void>>();
        for (int id = 0; id < peers; id++) {
          final int clientId = id;
          work.add(clients.submit(() -> {
            try (var socket = connect(address)) {
              for (int round = 0; round < rounds; round++) {
                byte[] request = {(byte) clientId, (byte) round, 31, 63};
                long start = System.nanoTime();
                socket.getOutputStream().write(request);
                byte[] reply = socket.getInputStream().readNBytes(request.length);
                require(Arrays.equals(request, reply), "exact isolated FIFO echo");
                timings.add(System.nanoTime() - start);
              }
              activeClients.countDown();
              await(finishClients);
            }
            return null;
          }));
        }
        try {
          await(activeClients);
          var inFlight = pilot.snapshot();
          require(inFlight.routes().active() == peers && inFlight.routes().peak() == peers,
              "all expected peers were connected simultaneously");
          require(inFlight.identities().active() == peers, "each peer had independent identity");
          require(timings.size() == peers * rounds, "all expected exchanges completed");
          require(timings.stream().allMatch(nanos -> nanos >= 0), "monotonic timing samples");
        } finally {
          finishClients.countDown();
        }
        for (var client : work) {
          client.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (pilot.snapshot().routes().active() != 0 && System.nanoTime() - deadline < 0) {
          Thread.sleep(5);
        }
        require(pilot.snapshot().routes().active() == 0, "peer EOF retired all routes");
      } finally {
        finishClients.countDown();
        get(pilot.stop());
      }
      var terminal = pilot.snapshot();
      require(terminal.state() == LocalStagingPilot.State.STOPPED, "stopped after real retirement");
      require(terminal.address().isEmpty() && terminal.routes().active() == 0,
          "no tracked routes after stop");
      require(terminal.routes().admitted() == peers && terminal.routes().retired() == peers,
          "every accepted route retired");
      require(terminal.identities().dormant() == peers && terminal.identities().active() == 0,
          "terminal identity snapshot has only dormant state");
      require(terminal.routes().failed() == 0 && terminal.drainDeadlineRetirements() == 0
          && errors.isEmpty(), "healthy pilot did not report failures");
      expectFailure(pilot.start(), IllegalStateException.class);
      var replacement = new LocalStagingPilot(new NioTcpStreamTransportProvider(),
              plan(boundPort, peers), application, echo, errors::add);
      try {
        get(replacement.start());
        var fresh = replacement.snapshot();
        require(fresh.address().orElseThrow().getPort() == boundPort, "clean port reuse");
        require(fresh.routes().admitted() == 0 && fresh.identities().dormant() == 0,
            "no inherited state on explicit replacement");
      } finally {
        get(replacement.stop());
      }
    }
    List<Long> sorted = timings.stream().sorted().toList();
    return new Workload(peers, sorted.size(), percentile(sorted, 50), percentile(sorted, 95),
        sorted.getLast());
  }

  private static long percentile(List<Long> values, int percentile) {
    return values.get((values.size() * percentile + 99) / 100 - 1);
  }

  /**
   * Carries {@code peers}, {@code exchanges}, {@code p50Nanos}, {@code p95Nanos}, {@code maxNanos} for {@code
   * LocalStagingPilotScenarios}.
   *
   * @param peers number of connected clients
   * @param exchanges number of completed request and response exchanges
   * @param p50Nanos median round-trip latency in nanoseconds
   * @param p95Nanos 95th-percentile round-trip latency in nanoseconds
   * @param maxNanos longest observed round-trip time in nanoseconds
   */
  record Workload(int peers, int exchanges, long p50Nanos, long p95Nanos, long maxNanos) {
    /**
     * Supplies line for the fixture.
     *
     * @return the string supplied by the fixture
     */
    String line() {
      return "pilot-workload peers=" + peers + " exchanges=" + exchanges
          + " p50Nanos=" + p50Nanos + " p95Nanos=" + p95Nanos + " maxNanos=" + maxNanos;
    }
  }

  /**
   * Bind conflict does not become ready.
   *
   * @throws Exception if the fixture operation fails
   */
  static void bindConflictDoesNotBecomeReady() throws Exception {
    var loopback = new InetSocketAddress("127.0.0.1", 0);
    try (var owner = ServerSocketChannel.open();
         var app = Executors.newSingleThreadExecutor()) {
      owner.bind(loopback);
      var address = (InetSocketAddress) owner.getLocalAddress();
      var factoryCalls = new AtomicInteger();
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(),
              plan(address.getPort(), 1), app, (connection, player) -> {
        factoryCalls.incrementAndGet();
        return bytes -> { };
      }, ignored -> { });
      expectFailure(pilot.start(), BindException.class);
      expectFailure(pilot.stop(), BindException.class);
      var finalState = pilot.snapshot();
      require(finalState.state() == LocalStagingPilot.State.FAILED && finalState.address().isEmpty(),
          "bind conflict is terminal and does not fall back");
      require(factoryCalls.get() == 0, "bind conflict did not call application");
      require(owner.isOpen() && owner.getLocalAddress().equals(address), "owner remains unchanged");
    }
  }

  /**
   * Stop before start does not bind.
   *
   * @throws Exception if the fixture operation fails
   */
  static void stopBeforeStartDoesNotBind() throws Exception {
    try (var app = Executors.newSingleThreadExecutor()) {
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan(0, 1), app,
          (connection, player) -> { throw new AssertionError("stopped pilot called factory"); },
          ignored -> { });
      require(pilot.snapshot().state() == LocalStagingPilot.State.NEW, "initial state is unbound");
      var stop = pilot.stop();
      require(stop == pilot.stop(), "repeated stop observes the same real result");
      get(stop);
      expectFailure(pilot.start(), IllegalStateException.class);
      require(pilot.snapshot().state() == LocalStagingPilot.State.STOPPED, "permanent stop");
    }
  }

  /**
   * Observed timeout does not permit restart.
   *
   * @throws Exception if the fixture operation fails
   */
  static void observedTimeoutDoesNotPermitRestart() throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    try (var app = Executors.newSingleThreadExecutor()) {
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan(0, 1), app,
          (connection, player) -> new StreamPacketEndpoint.ApplicationBinding() {
            @Override
            public void onBytes(byte[] bytes) {
              entered.countDown();
              await(release);
            }
          }, ignored -> { });
      try {
        get(pilot.start());
        try (var peer = connect(pilot.snapshot().address().orElseThrow())) {
          peer.getOutputStream().write(1);
          await(entered);
          expectFailure(pilot.stopWithin(Duration.ofMillis(15)), TimeoutException.class);
          require(pilot.snapshot().state() == LocalStagingPilot.State.DRAINING,
              "observer timeout is not terminal");
          require(pilot.snapshot().address().isEmpty(), "no readiness advertised during drain");
          expectFailure(pilot.start(), IllegalStateException.class);
          release.countDown();
        }
      } finally {
        release.countDown();
        get(pilot.stop());
      }
      require(pilot.snapshot().state() == LocalStagingPilot.State.STOPPED, "cleanup settled");
    }
  }

  /**
   * Concurrent start and stop always terminates.
   *
   * @throws Exception if the fixture operation fails
   */
  static void concurrentStartAndStopAlwaysTerminates() throws Exception {
    try (var app = Executors.newSingleThreadExecutor();
         var operators = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int attempt = 0; attempt < 8; attempt++) {
        var signal = new CountDownLatch(1);
        var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan(0, 1), app,
            (connection, player) -> bytes -> { }, ignored -> { });
        var starter = operators.submit(() -> {
          await(signal);
          return pilot.start();
        });
        var stopper = operators.submit(() -> {
          await(signal);
          return pilot.stop();
        });
        signal.countDown();
        get(stopper.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        var observedStart = starter.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        observedStart.handle((value, error) -> null).toCompletableFuture()
            .get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        var finalState = pilot.snapshot();
        require(finalState.state() == LocalStagingPilot.State.STOPPED
            && finalState.address().isEmpty(), "startup race left no bound listener");
        expectFailure(pilot.start(), IllegalStateException.class);
      }
    }
  }

  private static LocalStagingPilot.Plan plan(int port, int maxConnections) {
    return new LocalStagingPilot.Plan(
        new StagedPlayerEndpoint.Settings(true, port, maxConnections, 32, 64 * 1024),
        StreamPacketEndpoint.DrainPolicy.defaults());
  }

  private static Socket connect(InetSocketAddress address) throws Exception {
    var socket = new Socket();
    try {
      socket.setSoTimeout(TIMEOUT_SECONDS * 1000);
      socket.connect(address, TIMEOUT_SECONDS * 1000);
      return socket;
    } catch (Exception failure) {
      socket.close();
      throw failure;
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      require(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "test latch timed out");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  private static void get(CompletionStage<?> stage) throws Exception {
    stage.toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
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

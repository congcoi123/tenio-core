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

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import com.tenio.core.transport.nio.LocalDatagramDelivery;
import com.tenio.core.transport.nio.NioDatagramServer;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.protocol.OrderedReliablePacketWriter;
import com.tenio.core.transport.protocol.StagedPacketRoute;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Portable staging checks shared by the independent JDK runner and Maven. */
public final class StagedRolloutScenarios {
  private static final int TIMEOUT_SECONDS = 5;

  private StagedRolloutScenarios() { }

  /**
   * Runs the staged rollout scenarios in a separate JVM.
   *
   * @param args unused command-line arguments
   * @throws Exception if a workload cannot start or complete
   */
  public static void main(String[] args) throws Exception {
    boundedWriterKeepsOrderAndRejectsWithoutPoisoningTail();
    passed("transport", "boundedWriterKeepsOrderAndRejectsWithoutPoisoningTail");
    failedWriterDrainsItsRepresentedWork();
    passed("fault-injection", "failedWriterDrainsItsRepresentedWork");
    boundedDirectoryRetainsOwnersAndEvictsLeastRecentlyDetached();
    passed("reconnection", "boundedDirectoryRetainsOwnersAndEvictsLeastRecentlyDetached");
    replacementAndExplicitForgetMaintainAccounting();
    passed("reconnection", "replacementAndExplicitForgetMaintainAccounting");
    slowFactoryDoesNotBlockAnotherConnection();
    passed("fault-injection", "slowFactoryDoesNotBlockAnotherConnection");
    stoppingWithAnOpeningBindingWaitsForItsCleanup();
    passed("rollout", "stoppingWithAnOpeningBindingWaitsForItsCleanup");
    rejectedSetupReleasesConnectionCapacity();
    passed("fault-injection", "rejectedSetupReleasesConnectionCapacity");
    freshEndpointRebindsWithNoPriorOwnership();
    passed("rollout", "freshEndpointRebindsWithNoPriorOwnership");
    peerCloseRejectsLateWriteWithoutFailingTheRoute();
    passed("reconnection", "peerCloseRejectsLateWriteWithoutFailingTheRoute");
    rejectedWriteDuringCloseAwaitsPhysicalOutcome();
    passed("reconnection", "rejectedWriteDuringCloseAwaitsPhysicalOutcome");
    StagedDrainScenarios.validatesDurationBeforeBinding();
    passed("fault-injection", "validatesDurationBeforeBinding");
    StagedDrainScenarios.rawSocketDeadlineIsNotExtended();
    passed("fault-injection", "rawSocketDeadlineIsNotExtended");
    StagedDrainScenarios.armedSocketCanDrainAnAdmittedWrite();
    passed("transport", "armedSocketCanDrainAnAdmittedWrite");
    StagedDrainScenarios.blockedFactoryDoesNotKeepSocketOpen();
    passed("fault-injection", "blockedFactoryDoesNotKeepSocketOpen");
    StagedDrainScenarios.stoppedQueuedFactoryIsNotInvoked();
    passed("fault-injection", "stoppedQueuedFactoryIsNotInvoked");
    LocalStagingPilotScenarios.disabledDoesNotOpenOrCallApplication();
    passed("rollout", "disabledDoesNotOpenOrCallApplication");
    LocalStagingPilotScenarios.planRejectsOversizedEnvelope();
    passed("fault-injection", "planRejectsOversizedEnvelope");
    System.out.println(LocalStagingPilotScenarios.healthyConcurrentClientsAndRebind().line());
    passed("transport", "healthyConcurrentClientsAndRebind");
    LocalStagingPilotScenarios.bindConflictDoesNotBecomeReady();
    passed("fault-injection", "bindConflictDoesNotBecomeReady");
    LocalStagingPilotScenarios.stopBeforeStartDoesNotBind();
    passed("rollout", "stopBeforeStartDoesNotBind");
    LocalStagingPilotScenarios.observedTimeoutDoesNotPermitRestart();
    passed("fault-injection", "observedTimeoutDoesNotPermitRestart");
    LocalStagingPilotScenarios.concurrentStartAndStopAlwaysTerminates();
    passed("rollout", "concurrentStartAndStopAlwaysTerminates");
    LocalPilotProcessScenarios.reversibleRouteRehearsal();
    System.out.println("switchback-rehearsal scope=loopback-jvms outcome=passed");
    passed("rollout", "reversibleRouteRehearsal");
    LocalPilotRecoveryScenarios.sequentialWavesRetireAndReuseCapacity();
    System.out.println("recovery-workload scope=loopback-only outcome=passed");
    passed("reconnection", "sequentialWavesRetireAndReuseCapacity");
    stagedTrafficStatisticsHaveBoundedPercentiles();
    passed("transport", "stagedTrafficStatisticsHaveBoundedPercentiles");
    stagedCapacityWorkloadMeasuresTraffic();
    passed("transport", "stagedCapacityWorkloadMeasuresTraffic");
    stagedSettingsBoundAndExerciseLargerCapacity();
    passed("transport", "stagedSettingsBoundAndExerciseLargerCapacity");
    StagedRetirementScenarios.awaitExecutorEvenWhenCleanupCompletesOnItsOwnThread();
    passed("rollout", "awaitExecutorEvenWhenCleanupCompletesOnItsOwnThread");
    StagedRetirementScenarios.failedCleanupFencesReplacementButDrainsExecutor();
    passed("fault-injection", "failedCleanupFencesReplacementButDrainsExecutor");
    StagedRetirementScenarios.synchronousStopFailureDoesNotCancelUnconfirmedLiveApplication();
    passed("fault-injection", "synchronousStopFailureDoesNotCancelUnconfirmedLiveApplication");
    defaultNioOmitsLocalCompanion();
    passed("rollout", "defaultNioOmitsLocalCompanion");
    invalidTransportSelectionsCannotEnableAListener();
    passed("fault-injection", "invalidTransportSelectionsCannotEnableAListener");
    companionSelectionRejectsListenerConflicts();
    passed("fault-injection", "companionSelectionRejectsListenerConflicts");
    replacementSelectionOwnsOnlyTheConfiguredPort();
    passed("rollout", "replacementSelectionOwnsOnlyTheConfiguredPort");
    replacementRejectsNonLocalOrUnsupportedConfiguration();
    passed("fault-injection", "replacementRejectsNonLocalOrUnsupportedConfiguration");
    replacementRejectsInvalidModesAndBounds();
    passed("fault-injection", "replacementRejectsInvalidModesAndBounds");
    localDatagramDeliveryPreservesPacketAndBufferBoundaries();
    passed("transport", "localDatagramDeliveryPreservesPacketAndBufferBoundaries");
    localDatagramDeliveryRejectsUnsupportedPeersAndBuffers();
    passed("fault-injection", "localDatagramDeliveryRejectsUnsupportedPeersAndBuffers");
    replacementUdpRequiresAnIndependentBoundedLocalConfiguration();
    passed("rollout", "replacementUdpRequiresAnIndependentBoundedLocalConfiguration");
    exclusiveLocalDatagramBindsAndReusesTheExactPort();
    passed("transport", "exclusiveLocalDatagramBindsAndReusesTheExactPort");
    exclusiveLocalDatagramRefusesExistingOwner();
    passed("fault-injection", "exclusiveLocalDatagramRefusesExistingOwner");
    independentUdpAndTcpCarryConcurrentTraffic();
    passed("transport", "independentUdpAndTcpCarryConcurrentTraffic");
    replacementHttpRequiresDistinctFixedEndpoint();
    passed("rollout", "replacementHttpRequiresDistinctFixedEndpoint");
    System.out.println("43 staging rollout scenarios passed");
  }

  private static void passed(String category, String test) {
    System.out.println("benchmark-case category=" + category + " name=" + test);
  }

  /**
   * Default nio omits local companion.
   */
  static void defaultNioOmitsLocalCompanion() {
    for (String value : new String[] {null, "nio-default", " nio-default "}) {
      var selection = HistoricalSelection.parse(value);
      require(selection.localStaged().isEmpty(), "default NIO must not open a staged listener");
      selection.validateListeners(false, 19005);
    }
    var selection = HistoricalSelection.parse("nio-with-local-staged:19005:32");
    require(selection.localStaged().orElseThrow().equals(new HistoricalCapacity(19005, 32)),
        "explicit port and capacity");
    selection.validateListeners(true, 19001, 19002, 19003, 19004);
    require(HistoricalSelection.parse("nio-with-local-staged:65535:64")
        .localStaged().orElseThrow().maxConnections() == 64, "upper configured bound");
  }

  /**
   * Invalid transport selections cannot enable A listener.
   */
  static void invalidTransportSelectionsCannotEnableAListener() {
    for (String value : List.of("", " ", "auto", "local-staged", "nio", "legacy", "legacy-with-local-staged:19005:32",
        "legacy:19005:8", "nio-with-local-staged:0:8", "nio-with-local-staged:65536:8",
        "nio-with-local-staged:19005:0", "nio-with-local-staged:19005:65",
        "nio-with-local-staged:19005", "nio-with-local-staged:0.0.0.0:19005:8",
        "nio-with-local-staged:19005:8:extra", "nio-with-local-staged:+19005:8")) {
      try {
        HistoricalSelection.parse(value);
        throw new AssertionError("invalid selection accepted: " + value);
      } catch (IllegalArgumentException expected) {
        // Invalid selection cannot start or silently select a different transport.
      }
    }
  }

  /**
   * Companion selection rejects listener conflicts.
   */
  static void companionSelectionRejectsListenerConflicts() {
    var selection = HistoricalSelection.parse("nio-with-local-staged:19005:8");
    for (int position = 0; position < 4; position++) {
      int[] ports = {19001, 19002, 19003, 19004};
      ports[position] = 19005;
      try {
        selection.validateListeners(true, ports);
        throw new AssertionError("duplicate listener port accepted");
      } catch (IllegalArgumentException expected) {
        // The entire selection is rejected before any listener starts.
      }
    }
    try {
      selection.validateListeners(false, 19002);
      throw new AssertionError("companion accepted without primary TCP");
    } catch (IllegalArgumentException expected) {
      // No replacement or staged-only startup path is exposed.
    }
  }

  /**
   * Replacement selection owns only the configured port.
   */
  static void replacementSelectionOwnsOnlyTheConfiguredPort() {
    var selection = HistoricalSelection.parse("local-staged-replacement:19005:32");
    require(selection.replacesPrimaryTcp(), "replacement suppresses the primary TCP listener");
    require("local-staged-replacement".equals(selection.modeName()), "replacement diagnostic");
    require(selection.localStaged().orElseThrow().equals(new HistoricalCapacity(19005, 32)),
        "replacement uses the explicit configured TCP port and capacity");
    selection.validateReplacement("127.0.0.1", 19005, false, false, -1);
    selection.validateReplacement("127.0.0.1", 19005, false, false, 19004);
    require(!HistoricalSelection.parse("nio-with-local-staged:19005:32").replacesPrimaryTcp(),
        "companion preserves the primary TCP listener");
    require(!HistoricalSelection.parse("nio-default").replacesPrimaryTcp(), "NIO remains default");
  }

  /**
   * Replacement rejects non local or unsupported configuration.
   */
  static void replacementRejectsNonLocalOrUnsupportedConfiguration() {
    var selection = HistoricalSelection.parse("local-staged-replacement:19005:8");
    for (String address : new String[] {null, "0.0.0.0", "localhost", "::1", "127.0.0.2"}) {
      expectInvalid(() -> selection.validateReplacement(address, 19005, false, false, -1));
    }
    expectInvalid(() -> selection.validateReplacement("127.0.0.1", 0, false, false, -1));
    expectInvalid(() -> selection.validateReplacement("127.0.0.1", 19006, false, false, -1));
    expectInvalid(() -> selection.validateReplacement("127.0.0.1", 19005, true, false, -1));
    expectInvalid(() -> selection.validateReplacement("127.0.0.1", 19005, false, true, -1));
    expectInvalid(() -> selection.validateReplacement("127.0.0.1", 19005, false, false, 0));
    expectInvalid(() -> selection.validateReplacement("127.0.0.1", 19005, false, false, 19005));
    expectInvalid(() -> selection.validateListeners(true, 19004));
    expectInvalid(() -> HistoricalSelection.parse("nio-default").validateReplacement(
        "127.0.0.1", 19005, false, false, -1));
  }

  /**
   * Replacement rejects invalid modes and bounds.
   */
  static void replacementRejectsInvalidModesAndBounds() {
    for (String value : List.of("replacement", "local-staged-replacement",
        "local-staged-replacement:0:8", "local-staged-replacement:65536:8",
        "local-staged-replacement:19005:0", "local-staged-replacement:19005:65",
        "local-staged-replacement:127.0.0.1:19005:8", "local-staged-replacement:19005:8:extra")) {
      expectInvalid(() -> HistoricalSelection.parse(value));
    }
  }

  private static void expectInvalid(Runnable action) {
    try {
      action.run();
      throw new AssertionError("Invalid replacement setting was accepted");
    } catch (IllegalArgumentException expected) {
      // Rejected without opening a socket or selecting a fallback transport.
    }
  }

  /**
   * Local datagram delivery preserves packet and buffer boundaries.
   *
   * @throws Exception if the fixture operation fails
   */
  static void localDatagramDeliveryPreservesPacketAndBufferBoundaries() throws Exception {
    var loopback = InetAddress.getByName("127.0.0.1");
    try (var sender = DatagramChannel.open();
         var receiver = new DatagramSocket(0, loopback)) {
      sender.bind(new InetSocketAddress(loopback, 0));
      sender.configureBlocking(false);
      receiver.setSoTimeout(2000);
      var tcpPeer = new InetSocketAddress(loopback, 12345);
      var target = new InetSocketAddress(loopback, receiver.getLocalPort());
      var bytes = ByteBuffer.wrap(new byte[] {11, 22, 33, 44});
      bytes.position(1);
      require(LocalDatagramDelivery.send(sender, tcpPeer, target, bytes), "complete datagram send");
      require(bytes.position() == 1 && bytes.limit() == 4, "caller buffer preserved");
      var packet = new DatagramPacket(new byte[8], 8);
      receiver.receive(packet);
      require(Arrays.equals(Arrays.copyOf(packet.getData(), packet.getLength()),
          new byte[] {22, 33, 44}), "exact UDP datagram without a stream prefix");
      require(sender.isOpen(), "shared channel remains open");
    }
  }

  /**
   * Local datagram delivery rejects unsupported peers and buffers.
   *
   * @throws Exception if the fixture operation fails
   */
  static void localDatagramDeliveryRejectsUnsupportedPeersAndBuffers() throws Exception {
    var loopback = new InetSocketAddress("127.0.0.1", 12345);
    var other = new InetSocketAddress("127.0.0.2", 12345);
    require(!LocalDatagramDelivery.matchesLoopbackPeer(loopback, other), "different local IP");
    require(!LocalDatagramDelivery.matchesLoopbackPeer(loopback,
        InetSocketAddress.createUnresolved("127.0.0.1", 12345)), "unresolved endpoint");
    require(!LocalDatagramDelivery.matchesLoopbackPeer(loopback,
        new InetSocketAddress("127.0.0.1", 0)), "zero port");
    require(!LocalDatagramDelivery.matchesLoopbackPeer(
        new InetSocketAddress("192.0.2.1", 12345),
        new InetSocketAddress("192.0.2.1", 12346)), "non-loopback");
    try (var sender = DatagramChannel.open()) {
      require(!LocalDatagramDelivery.send(sender, loopback, loopback, ByteBuffer.wrap(new byte[1])),
          "blocking channel rejected");
      sender.configureBlocking(false);
      require(!LocalDatagramDelivery.send(sender, loopback, loopback, ByteBuffer.wrap(new byte[1])),
          "unbound channel rejected");
      sender.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
      require(!LocalDatagramDelivery.send(sender, loopback, other, ByteBuffer.wrap(new byte[1])),
          "wrong IP rejected before send");
      require(!LocalDatagramDelivery.send(sender, loopback, loopback, ByteBuffer.allocate(0)),
          "empty datagram rejected");
      require(!LocalDatagramDelivery.send(sender, loopback, loopback,
          ByteBuffer.allocate(LocalDatagramDelivery.MAX_PAYLOAD_BYTES + 1)), "oversized datagram");
      require(sender.isOpen(), "rejection cannot close shared channel");
    }
  }

  /**
   * Replacement udp requires an independent bounded local configuration.
   */
  static void replacementUdpRequiresAnIndependentBoundedLocalConfiguration() {
    var selection = HistoricalSelection.parse("local-staged-replacement:19005:32");
    selection.validateReplacementWithUdp("127.0.0.1", 19005, 19006, 1, 1, 1024, false, 19004);
    selection.validateReplacementWithUdp("127.0.0.1", 19005, -1, 0, 0, 0, false, -1);
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "0.0.0.0", 19005, 19006, 1, 1, 1024, false, -1));
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "127.0.0.1", 19005, 19006, 1, 1, 1024, true, -1));
    for (int port : new int[] {0, 19005, 19004, 65536}) {
      expectInvalid(() -> selection.validateReplacementWithUdp(
          "127.0.0.1", 19005, port, 1, 1, 1024, false, 19004));
    }
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "127.0.0.1", 19005, 19006, 2, 1, 1024, false, -1));
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "127.0.0.1", 19005, 19006, 1, 2, 1024, false, -1));
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "127.0.0.1", 19005, 19006, 1, 1, 0, false, -1));
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "127.0.0.1", 19005, 19006, 1, 1, 65508, false, -1));
  }

  /**
   * Replacement http requires distinct fixed endpoint.
   */
  static void replacementHttpRequiresDistinctFixedEndpoint() {
    var selection = HistoricalSelection.parse("local-staged-replacement:19005:32");
    selection.validateReplacementListeners("127.0.0.1", 19005, 19006, 1, 1, 1024, 19007, 19004);
    selection.validateReplacementListeners("127.0.0.1", 19005, -1, 0, 0, 0, 19007, -1);
    selection.validateReplacementListeners("127.0.0.1", 19005, -1, 0, 0, 0, -1, -1);
    for (int http : new int[] {0, -2, 65_536, 19005, 19006, 19004}) {
      expectInvalid(() -> selection.validateReplacementListeners(
          "127.0.0.1", 19005, 19006, 1, 1, 1024, http, 19004));
    }
    expectInvalid(() -> selection.validateReplacementListeners(
        "0.0.0.0", 19005, -1, 0, 0, 0, 19007, -1));
    expectInvalid(() -> selection.validateReplacementListeners(
        "127.0.0.1", 19005, 19006, 2, 1, 1024, 19007, 19004));
    expectInvalid(() -> HistoricalSelection.parse("nio-default").validateReplacementListeners(
        "127.0.0.1", 19005, -1, 0, 0, 0, 19007, -1));
    // Older boolean validation overloads deliberately retain their former contract.
    expectInvalid(() -> selection.validateReplacementWithUdp(
        "127.0.0.1", 19005, 19006, 1, 1, 1024, true, 19004));
  }

  /**
   * Exclusive local datagram binds and reuses the exact port.
   *
   * @throws Exception if the fixture operation fails
   */
  static void exclusiveLocalDatagramBindsAndReusesTheExactPort() throws Exception {
    var loopback = InetAddress.getByName("127.0.0.1");
    int port;
    try (var reserve = new DatagramSocket(0, loopback)) {
      port = reserve.getLocalPort();
    }
    try (var channel = LocalDatagramDelivery.bindExclusive(port);
         var sender = new DatagramSocket(0, loopback)) {
      require(channel.getLocalAddress().equals(new InetSocketAddress(loopback, port)),
          "exclusive UDP owns the exact configured endpoint");
      require(!channel.isBlocking(), "independent UDP remains nonblocking");
      require(!channel.getOption(StandardSocketOptions.SO_REUSEADDR),
          "private UDP does not share addresses");
      byte[] proof = {12, 34, 56};
      sender.send(new DatagramPacket(proof, proof.length, new InetSocketAddress(loopback, port)));
      var received = ByteBuffer.allocate(16);
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      SocketAddress address = null;
      do {
        address = channel.receive(received);
        if (address != null) {
          break;
        }
        Thread.sleep(5);
      } while (System.nanoTime() - deadline < 0);
      require(address != null && received.position() == proof.length, "real UDP arrived");
      require(Arrays.equals(proof, Arrays.copyOf(received.array(), received.position())),
          "independent UDP preserves exact bytes");
    }
    try (var replacement = LocalDatagramDelivery.bindExclusive(port)) {
      require(replacement.getLocalAddress().equals(new InetSocketAddress(loopback, port)),
          "closed owner permits an explicit same-port UDP rebind");
    }
    var endpoint = new InetSocketAddress(loopback, port);
    var group = LocalDatagramDelivery.bindConfiguredGroup("127.0.0.1", port, 4);
    try (var sender = new DatagramSocket(0, loopback)) {
      require(group.size() == 4, "all requested UDP channels are bound");
      for (var channel : group) {
        require(endpoint.equals(channel.getLocalAddress()) && !channel.isBlocking(), "group owns exact port");
      }
      byte[] proof = {21, 43, 65};
      sender.send(new DatagramPacket(proof, proof.length, endpoint));
      boolean echoed = false;
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (!echoed && System.nanoTime() - deadline < 0) {
        for (var channel : group) {
          var bytes = ByteBuffer.allocate(16);
          var peer = channel.receive(bytes);
          if (peer != null) {
            require(Arrays.equals(proof, Arrays.copyOf(bytes.array(), bytes.position())), "group exact datagram");
            bytes.flip();
            require(LocalDatagramDelivery.sendAuthenticated(channel, peer, peer, bytes), "group reply accepted");
            echoed = true;
            break;
          }
        }
        if (!echoed) {
          Thread.sleep(5);
        }
      }
      require(echoed, "at least one configured socket received the datagram");
      sender.setSoTimeout(2000);
      var reply = new DatagramPacket(new byte[16], 16);
      sender.receive(reply);
      require(endpoint.equals(reply.getSocketAddress()), "reply uses configured UDP port");
      require(Arrays.equals(proof, Arrays.copyOf(reply.getData(), reply.getLength())), "group reply bytes");
    } finally {
      for (var channel : group) {
        channel.close();
      }
    }
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      require(endpoint.equals(rebound.getLocalAddress()), "group released every channel");
    }
    independentNioDatagramLifecycle(port, endpoint);
  }

  private static void independentNioDatagramLifecycle(int port, InetSocketAddress endpoint)
      throws Exception {
    var received = new AtomicInteger();
    var dropped = new CountDownLatch(1);
    var failures = new ConcurrentLinkedQueue<Exception>();
    var listener = new NioDatagramServer.Listener() {
      @Override
      public void received(int bytes) {
        received.incrementAndGet();
      }

      @Override
      public void dropped() {
        dropped.countDown();
      }

      @Override
      public void packet(DatagramChannel channel, SocketAddress remote, byte[] bytes) {
        try {
          if (!LocalDatagramDelivery.sendAuthenticated(channel, remote, remote, ByteBuffer.wrap(bytes))) {
            failures.add(new IOException("UDP echo not accepted"));
          }
        } catch (IOException failure) {
          failures.add(failure);
        }
      }

      @Override
      public void failed(Exception failure) {
        failures.add(failure);
      }
    };
    try (var server = NioDatagramServer.bind(endpoint.getHostString(), port, 2, 2, 16, listener);
         var sender = new DatagramSocket(0, endpoint.getAddress())) {
      require(server.channelCount() == 4, "provider owns all four channels");
      require(received.get() == 0, "bound provider does not dispatch before activation");
      byte[] proof = {11, 22, 33};
      sender.send(new DatagramPacket(proof, proof.length, endpoint));
      sender.setSoTimeout(200);
      try {
        sender.receive(new DatagramPacket(new byte[16], 16));
        throw new AssertionError("UDP provider dispatched before activation");
      } catch (SocketTimeoutException expected) {
        // Bound but inactive is not a ready listener.
      }
      require(received.get() == 0, "inactive receiver did not consume the packet");
      server.activate();
      sender.setSoTimeout(2000);
      var reply = new DatagramPacket(new byte[16], 16);
      sender.receive(reply);
      require(endpoint.equals(reply.getSocketAddress()), "provider uses original UDP port");
      require(Arrays.equals(proof, Arrays.copyOf(reply.getData(), reply.getLength())),
          "provider returned complete packet bytes");
      byte[] oversized = new byte[17];
      sender.send(new DatagramPacket(oversized, oversized.length, endpoint));
      require(dropped.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "oversize packet rejected");
      sender.send(new DatagramPacket(proof, proof.length, endpoint));
      reply.setLength(reply.getData().length);
      sender.receive(reply);
      require(Arrays.equals(proof, Arrays.copyOf(reply.getData(), reply.getLength())),
          "oversized packet did not produce a truncated reply");
      require(received.get() == 3 && failures.isEmpty(), "physical UDP observations reconcile");
    }
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      require(endpoint.equals(rebound.getLocalAddress()), "provider retired every UDP socket");
    }
    try (var neverActivated = NioDatagramServer.bind(endpoint.getHostString(), port, 1, 1, 16, listener)) {
      require(neverActivated.channelCount() == 1, "provider can bind again without activation");
    }
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      require(rebound.isOpen(), "bound-only provider releases its port");
    }
    independentNioDatagramBackpressure(port, endpoint);
  }

  private static void independentNioDatagramBackpressure(int port, InetSocketAddress endpoint)
      throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var dropped = new CountDownLatch(1);
    var observed = new AtomicInteger();
    var delivered = new AtomicInteger();
    var failures = new ConcurrentLinkedQueue<Exception>();
    var listener = new NioDatagramServer.Listener() {
      @Override
      public void received(int bytes) {
        observed.incrementAndGet();
      }

      @Override
      public void dropped() {
        dropped.countDown();
      }

      @Override
      public void packet(DatagramChannel channel, SocketAddress remote, byte[] bytes) {
        entered.countDown();
        try {
          release.await();
          delivered.incrementAndGet();
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
        }
      }

      @Override
      public void failed(Exception failure) {
        failures.add(failure);
      }
    };
    try (var server = NioDatagramServer.bind(endpoint.getHostString(), port, 1, 1, 16, listener);
         var sender = new DatagramSocket(0, endpoint.getAddress())) {
      server.activate();
      var packet = new DatagramPacket(new byte[] {1}, 1, endpoint);
      sender.send(packet);
      try {
        require(entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "UDP dispatch started");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (dropped.getCount() != 0 && System.nanoTime() - deadline < 0) {
          for (int index = 0; index < 32; index++) {
            sender.send(packet);
          }
          Thread.sleep(5);
        }
        require(dropped.getCount() == 0, "UDP receive continued through bounded queue saturation");
        require(observed.get() >= 258 && delivered.get() == 0,
            "slow consumer did not block the NIO receive worker");
      } finally {
        release.countDown();
      }
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
      while (delivered.get() < 257 && System.nanoTime() - deadline < 0) {
        Thread.sleep(5);
      }
      require(delivered.get() >= 257 && failures.isEmpty(), "queued work resumes after pressure");
    }
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      require(rebound.isOpen(), "saturated provider releases socket on shutdown");
    }
  }

  /**
   * Exclusive local datagram refuses existing owner.
   *
   * @throws Exception if the fixture operation fails
   */
  static void exclusiveLocalDatagramRefusesExistingOwner() throws Exception {
    var loopback = InetAddress.getByName("127.0.0.1");
    try (var occupied = new DatagramSocket(0, loopback);
         var sender = new DatagramSocket(0, loopback)) {
      int port = occupied.getLocalPort();
      try (var unexpected = LocalDatagramDelivery.bindExclusive(port)) {
        throw new AssertionError("UDP bind stole or shared the existing owner: " + unexpected);
      } catch (IOException expected) {
        // No fallback or implicit retry is permitted.
      }
      try {
        var unexpected = LocalDatagramDelivery.bindConfiguredGroup("127.0.0.1", port, 4);
        for (var channel : unexpected) {
          channel.close();
        }
        throw new AssertionError("Group bind shared an already owned port");
      } catch (IOException expected) {
        // Explicit sharing must preflight the existing owner and fail rather than steal it.
      }
      occupied.setSoTimeout(2000);
      byte[] proof = {42};
      sender.send(new DatagramPacket(proof, proof.length, new InetSocketAddress(loopback, port)));
      var received = new DatagramPacket(new byte[8], 8);
      occupied.receive(received);
      require(received.getLength() == 1 && received.getData()[0] == 42,
          "existing UDP listener still owns data path");
    }
  }

  /**
   * Independent udp and tcp carry concurrent traffic.
   *
   * @throws Exception if the fixture operation fails
   */
  static void independentUdpAndTcpCarryConcurrentTraffic() throws Exception {
    var loopback = InetAddress.getByName("127.0.0.1");
    int port;
    try (var reserve = new DatagramSocket(0, loopback)) {
      port = reserve.getLocalPort();
    }
    var errors = new LinkedBlockingQueue<Throwable>();
    var verified = new AtomicInteger();
    int rounds = 100;
    try (var app = Executors.newFixedThreadPool(2);
         var udp = LocalDatagramDelivery.bindExclusive(port);
         var clients = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 2, 8, 1024, app,
          (id, replies) -> bytes -> replies.write(ByteBuffer.wrap(bytes)), errors::add);
      try {
        get(endpoint.start());
        var server = clients.submit(() -> {
          var payload = ByteBuffer.allocate(16);
          long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
          int received = 0;
          while (received < rounds * 2 + 1 && System.nanoTime() - deadline < 0) {
            payload.clear();
            var remote = udp.receive(payload);
            if (remote == null) {
              Thread.sleep(1);
              continue;
            }
            require(remote instanceof InetSocketAddress && payload.position() == 16,
                "exact local datagram");
            var peer = (InetSocketAddress) remote;
            payload.flip();
            require(LocalDatagramDelivery.send(udp, peer, peer, payload), "complete UDP echo");
            received++;
          }
          return received;
        });
        List<Callable<Integer>> streams = new ArrayList<>();
        for (int index = 0; index < 2; index++) {
          final int identity = index;
          streams.add(() -> {
            try (var peer = connect(endpoint)) {
              for (int round = 0; round < rounds; round++) {
                assertEcho(peer, identity, round, 16);
                verified.incrementAndGet();
              }
              peer.shutdownOutput();
              require(peer.getInputStream().read() == -1, "orderly mixed TCP EOF");
            }
            return rounds;
          });
          streams.add(() -> {
            try (var peer = new DatagramSocket(0, loopback)) {
              peer.setSoTimeout(2000);
              for (int round = 0; round < rounds; round++) {
                assertDatagramEcho(peer, loopback, port, identity, round);
                verified.incrementAndGet();
              }
            }
            return rounds;
          });
        }
        for (var result : clients.invokeAll(streams, 8, TimeUnit.SECONDS)) {
          require(!result.isCancelled() && result.get() == rounds, "mixed stream completion");
        }
        eventually(() -> endpoint.routeSnapshot().active() == 0);
        get(endpoint.stop());
        require(endpoint.routeSnapshot().retired() == 2 && errors.isEmpty(),
            "TCP retirement is independent of UDP");
        try (var after = new DatagramSocket(0, loopback)) {
          after.setSoTimeout(2000);
          assertDatagramEcho(after, loopback, port, 2, 0);
          verified.incrementAndGet();
        }
        require(server.get(TIMEOUT_SECONDS, TimeUnit.SECONDS) == rounds * 2 + 1,
            "all UDP exchanges completed, including after TCP stop");
      } finally {
        get(endpoint.stop());
      }
    }
    require(verified.get() == 401, "no unverified mixed exchanges");
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      require(rebound.getLocalAddress().equals(new InetSocketAddress(loopback, port)),
          "independent UDP releases its exact port");
    }
    System.out.println("independent-mixed-workload tcpEchoes=200 udpEchoes=201");
  }

  private static void assertDatagramEcho(DatagramSocket socket, InetAddress address, int port,
      int identity, int round) throws IOException {
    byte[] request = ByteBuffer.allocate(16).putInt(identity).putInt(round)
        .putLong(0x0123456789ABCDEFL).array();
    var destination = new InetSocketAddress(address, port);
    socket.send(new DatagramPacket(request, request.length, destination));
    var reply = new DatagramPacket(new byte[17], 17);
    socket.receive(reply);
    require(destination.equals(reply.getSocketAddress()) && reply.getLength() == request.length
        && Arrays.equals(request, Arrays.copyOf(reply.getData(), reply.getLength())),
        "exact isolated UDP echo from selected endpoint");
  }

  /**
   * Bounded writer keeps order and rejects without poisoning tail.
   *
   * @throws Exception if the fixture operation fails
   */
  static void boundedWriterKeepsOrderAndRejectsWithoutPoisoningTail() throws Exception {
    var stream = new HeldStream();
    var writer = new OrderedReliablePacketWriter(stream, 2, 4);
    var first = writer.write(ByteBuffer.wrap(new byte[] {1, 2}));
    var source = ByteBuffer.wrap(new byte[] {5, 6, 7});
    source.position(1);
    var second = writer.write(source);
    require(source.position() == 1, "caller position");
    source.put(1, (byte) 99);
    requireFailure(writer.write(ByteBuffer.wrap(new byte[] {9})), RejectedExecutionException.class);
    require(stream.bytes.equals(List.of(1)), "only first write reaches the delegate");
    stream.pending.getFirst().complete(null);
    get(first);
    require(stream.bytes.equals(List.of(1, 6)), "copied FIFO data from caller offset");
    var third = writer.write(ByteBuffer.wrap(new byte[] {8}));
    var stopped = writer.closeAsync();
    requireFailure(writer.write(ByteBuffer.wrap(new byte[] {10})), IllegalStateException.class);
    require(!stream.closed, "close waits behind accepted writes");
    stream.pending.get(1).complete(null);
    get(second);
    require(stream.bytes.equals(List.of(1, 6, 8)), "later write uses released credits");
    stream.pending.get(2).complete(null);
    get(third);
    get(stopped);
    require(stream.closed, "drained close reaches stream");
  }

  /**
   * Failed writer drains its represented work.
   *
   * @throws Exception if the fixture operation fails
   */
  static void failedWriterDrainsItsRepresentedWork() throws Exception {
    var stream = new HeldStream();
    var writer = new OrderedReliablePacketWriter(stream, 3, 5);
    requireFailure(writer.write(ByteBuffer.allocate(6)), RejectedExecutionException.class);
    var first = writer.write(ByteBuffer.wrap(new byte[] {1, 2, 3}));
    requireFailure(writer.write(ByteBuffer.wrap(new byte[] {9, 9, 9})),
        RejectedExecutionException.class);
    var second = writer.write(ByteBuffer.wrap(new byte[] {4}));
    var cancelledObserver = second.toCompletableFuture();
    cancelledObserver.cancel(true);
    stream.pending.getFirst().completeExceptionally(new IllegalArgumentException("write failed"));
    requireFailure(first, IllegalArgumentException.class);
    requireFailure(second, IllegalArgumentException.class);
    requireFailure(writer.closeAsync(), IllegalArgumentException.class);
    require(stream.bytes.equals(List.of(1)), "failed prefix is not skipped");
  }

  /**
   * Bounded directory retains owners and evicts least recently detached.
   */
  static void boundedDirectoryRetainsOwnersAndEvictsLeastRecentlyDetached() {
    var directory = new StagedPlayerDirectory(2);
    var one = attach(directory, 1);
    one.associate("one");
    var two = attach(directory, 2);
    two.associate("two");
    var three = attach(directory, 3);
    try {
      three.associate("three");
      throw new AssertionError("active owners cannot be evicted");
    } catch (RejectedExecutionException expected) {
      require(directory.owner("one").isPresent(), "first active owner");
      require(directory.owner("two").isPresent(), "second active owner");
    }
    one.retire();
    two.retire();
    three.associate("three");
    require(!directory.forget("one"), "oldest dormant owner evicted");
    require(directory.forget("two"), "next dormant owner retained");
    require(directory.identitySnapshot().equals(
        new StagedPlayerDirectory.IdentitySnapshot(1, 0, 1, 1)), "accounting after eviction");
    three.retire();
  }

  /**
   * Replacement and explicit forget maintain accounting.
   *
   * @throws Exception if the fixture operation fails
   */
  static void replacementAndExplicitForgetMaintainAccounting() throws Exception {
    var directory = new StagedPlayerDirectory(1);
    var one = attach(directory, 1);
    var two = attach(directory, 2);
    long generation = one.associate("known").generation();
    var replacement = two.associate("known");
    require(replacement.generation() > generation, "generation advances");
    require(!directory.forget("known"), "active identity not forgettable");
    one.retire();
    require(directory.identitySnapshot().active() == 1, "stale close keeps replacement");
    requireFailure(one.write(ByteBuffer.allocate(1)), IllegalStateException.class);
    two.retire();
    require(directory.identitySnapshot().dormant() == 1, "current owner detaches once");
    var three = attach(directory, 3);
    try {
      three.associate("x".repeat(257));
      throw new AssertionError("oversized identity accepted");
    } catch (IllegalArgumentException expected) {
      require(directory.identitySnapshot().dormant() == 1, "invalid key leaves retention unchanged");
    }
    require(directory.forget("known"), "explicit dormant removal");
    require(!directory.forget("known"), "no duplicate forget");
    require(three.associate("known").generation() > replacement.generation(),
        "global generation not reset on forget");
    three.retire();
  }

  /**
   * Slow factory does not block another connection.
   *
   * @throws Exception if the fixture operation fails
   */
  static void slowFactoryDoesNotBlockAnotherConnection() throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var errors = new LinkedBlockingQueue<Throwable>();
    var starts = new AtomicInteger();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 2, 8, 1024, executor,
          (id, replies) -> {
            if (starts.getAndIncrement() == 0) {
              entered.countDown();
              await(release);
            }
            return data -> replies.write(ByteBuffer.wrap(data));
          }, errors::add);
      try {
        get(endpoint.start());
        try (var first = connect(endpoint)) {
          await(entered);
          first.getOutputStream().write(33);
          try (var second = connect(endpoint)) {
            second.getOutputStream().write(42);
            require(second.getInputStream().read() == 42, "other route accepted during slow factory");
            try (var excess = connect(endpoint)) {
              require(excess.getInputStream().read() == -1, "excess route must be refused");
            }
            require(endpoint.routeSnapshot().active() == 2, "opening is counted");
            require(endpoint.routeSnapshot().rejectedCapacity() == 1, "capacity counter");
            release.countDown();
            require(first.getInputStream().read() == 33, "pre-binding input was not lost");
          }
        }
        eventually(() -> endpoint.routeSnapshot().retired() == 2);
        var snapshot = endpoint.routeSnapshot();
        require(snapshot.active() == 0 && snapshot.peak() == 2 && snapshot.admitted() == 2,
            "consistent route totals");
        require(snapshot.failed() == 0 && errors.isEmpty(), "healthy routes");
      } finally {
        release.countDown();
        get(endpoint.stop());
      }
    }
  }

  /**
   * Stopping with an opening binding waits for its cleanup.
   *
   * @throws Exception if the fixture operation fails
   */
  static void stoppingWithAnOpeningBindingWaitsForItsCleanup() throws Exception {
    var opening = new CountDownLatch(1);
    var allowOpen = new CountDownLatch(1);
    var cleaning = new CountDownLatch(1);
    var allowClean = new CountDownLatch(1);
    try (var executor = Executors.newSingleThreadExecutor()) {
      var endpoint = StreamPacketEndpoint.withApplicationLifecycle(new NioTcpStreamTransportProvider(),
              0, 1, 8, 1024, executor,
          connection -> {
            opening.countDown();
            await(allowOpen);
            return new StreamPacketEndpoint.ApplicationBinding() {
              @Override public void onBytes(byte[] bytes) { }

              @Override public void onClosed(Throwable cause) {
                cleaning.countDown();
                await(allowClean);
              }
            };
          }, ignored -> { });
      try {
        get(endpoint.start());
        try (var peer = connect(endpoint)) {
          await(opening);
          var stopping = endpoint.stop();
          require(!stopping.toCompletableFuture().isDone(), "opening still owns a slot");
          allowOpen.countDown();
          await(cleaning);
          require(peer.getInputStream().read() == -1, "socket is closed before cleanup finishes");
          require(endpoint.routeSnapshot().active() == 1, "still cleaning");
          allowClean.countDown();
          get(stopping);
          require(endpoint.routeSnapshot().retired() == 1, "one final retirement");
          requireFailure(endpoint.start(), IllegalStateException.class);
        }
      } finally {
        allowOpen.countDown();
        allowClean.countDown();
        get(endpoint.stop());
      }
    }
  }

  /**
   * Rejected setup releases connection capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  static void rejectedSetupReleasesConnectionCapacity() throws Exception {
    var errors = new LinkedBlockingQueue<Throwable>();
    var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), 0, 1, 8, 1024,
        command -> { throw new RejectedExecutionException("not accepting"); },
        (id, replies) -> { throw new AssertionError("rejected factory must not run"); },
        errors::add);
    try {
      get(endpoint.start());
      for (int attempt = 1; attempt <= 2; attempt++) {
        try (var peer = connect(endpoint)) {
          require(peer.getInputStream().read() == -1, "refused setup closes socket");
          require(errors.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS) instanceof RejectedExecutionException,
              "setup rejection reported");
          require(endpoint.routeSnapshot().failed() == attempt, "one failure per refused setup");
          require(endpoint.routeSnapshot().active() == 0, "setup did not leak a slot");
        }
      }
      require(endpoint.routeSnapshot().admitted() == 2, "slot is reusable");
    } finally {
      get(endpoint.stop());
    }
  }

  /**
   * Fresh endpoint rebinds with no prior ownership.
   *
   * @throws Exception if the fixture operation fails
   */
  static void freshEndpointRebindsWithNoPriorOwnership() throws Exception {
    var errors = new LinkedBlockingQueue<Throwable>();
    try (var executor = Executors.newSingleThreadExecutor()) {
      StagedPlayerEndpoint.ApplicationFactory factory = (connection, player) -> {
        player.associate("approved-fixture");
        return data -> player.write(ByteBuffer.wrap(data));
      };
      require(StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
              StagedPlayerEndpoint.Settings.disabled(),
          executor, factory, errors::add).isEmpty(), "disabled mode does not start a listener");
      var first = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
          new StagedPlayerEndpoint.Settings(true, 0, 1, 8, 1024),
          executor, factory, errors::add).orElseThrow();
      int port;
      try {
        get(first.start());
        var address = first.localAddress().orElseThrow();
        port = address.getPort();
        try (var peer = new Socket()) {
          peer.setSoTimeout(TIMEOUT_SECONDS * 1000);
          peer.connect(address, TIMEOUT_SECONDS * 1000);
          peer.getOutputStream().write(64);
          require(peer.getInputStream().read() == 64, "approved reply before restart");
          require(first.owner("approved-fixture").isPresent(), "first endpoint owns player");
        }
        eventually(() -> first.routeSnapshot().active() == 0);
        require(first.forgetDormant("approved-fixture"), "operator can forget dormant staging state");
      } finally {
        get(first.stop());
      }
      require(first.localAddress().isEmpty(), "first listener stopped");
      var next = StagedPlayerEndpoint.createIfEnabled(new NioTcpStreamTransportProvider(),
          new StagedPlayerEndpoint.Settings(true, port, 1, 8, 1024),
          executor, factory, errors::add).orElseThrow();
      try {
        get(next.start());
        require(next.localAddress().orElseThrow().getPort() == port, "same staging port can be rebound");
        require(next.owner("approved-fixture").isEmpty(), "no inherited association");
        require(next.routeSnapshot().admitted() == 0, "route counters reset per instance");
      } finally {
        get(next.stop());
      }
      require(errors.isEmpty(), "no errors during explicit staging replacement");
    }
  }

  /**
   * Peer close rejects late write without failing the route.
   *
   * @throws Exception if the fixture operation fails
   */
  static void peerCloseRejectsLateWriteWithoutFailingTheRoute() throws Exception {
    var opened = new LinkedBlockingQueue<StreamPacketEndpoint.ApplicationConnection>();
    var errors = new LinkedBlockingQueue<Throwable>();
    try (var executor = Executors.newSingleThreadExecutor()) {
      var endpoint = StreamPacketEndpoint.withApplicationLifecycle(new NioTcpStreamTransportProvider(),
              0, 1, 8, 1024, executor,
          connection -> {
            opened.add(connection);
            return data -> connection.write(ByteBuffer.wrap(data));
          }, errors::add);
      try {
        get(endpoint.start());
        StreamPacketEndpoint.ApplicationConnection connection;
        try (var peer = connect(endpoint)) {
          connection = opened.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
          require(connection != null, "connection was accepted");
          peer.getOutputStream().write(64);
          require(peer.getInputStream().read() == 64, "route can write before peer close");
        }
        eventually(() -> endpoint.routeSnapshot().retired() == 1);
        requireFailure(connection.write(ByteBuffer.allocate(1)), WriteAfterCloseException.class);
        var snapshot = endpoint.routeSnapshot();
        require(snapshot.active() == 0 && snapshot.failed() == 0 && errors.isEmpty(),
            "a late write after normal peer close does not fail the retired route");
      } finally {
        get(endpoint.stop());
      }
    }
  }

  /**
   * Rejected write during close awaits physical outcome.
   *
   * @throws Exception if the fixture operation fails
   */
  static void rejectedWriteDuringCloseAwaitsPhysicalOutcome() throws Exception {
    for (boolean broken : List.of(false, true)) {
      var stream = new ClosingStream();
      var route = new StagedPacketRoute(stream, Runnable::run, ignored -> { }, 1, 16);
      var write = route.write(ByteBuffer.wrap(new byte[] {1}));
      var retirement = route.closeAsync();
      stream.write.completeExceptionally(new WriteAfterCloseException());
      requireFailure(write, WriteAfterCloseException.class);
      require(stream.closeRequested, "failed writer tail must request physical close");
      require(!retirement.toCompletableFuture().isDone(), "retirement must await physical close");
      if (broken) {
        stream.closed.completeExceptionally(new IOException("fixture physical close failed"));
        requireFailure(retirement, IOException.class);
      } else {
        stream.closed.complete(null);
        get(retirement);
      }
      require(retirement == route.termination(), "one shared terminal result");
    }
  }

  /**
   * Test closing stream used by {@code StagedRolloutScenarios}, with {@code id}, {@code setListener}, {@code write}
   * operations.
   */
  private static final class ClosingStream implements ReliableStream {
    private final CompletableFuture<Void> write = new CompletableFuture<>();
    private final CompletableFuture<Void> closed = new CompletableFuture<>();
    private boolean closeRequested;

    @Override public StreamId id() { return new StreamId(1); }

    @Override public void setListener(StreamListener listener) {
      // The fixture delays close until its explicitly controlled physical result.
    }

    @Override public CompletionStage<Void> write(ByteBuffer data) {
      return write;
    }

    @Override public CompletionStage<Void> closeAsync() {
      closeRequested = true;
      return closed;
    }
  }

  /**
   * Staged traffic statistics have bounded percentiles.
   */
  static void stagedTrafficStatisticsHaveBoundedPercentiles() {
    var statistics = new StagedTrafficStatistics();
    require(statistics.snapshot().callbackP99UpperNanos() == 0, "empty callback histogram");
    for (int i = 0; i < 99; i++) {
      statistics.recordInput(10, 100, true);
    }
    statistics.recordInput(11, 8000, false);
    statistics.recordWrite(5, null);
    statistics.recordWrite(9, new WriteAfterCloseException());
    statistics.recordWrite(9, new IOException("fixture write failure"));
    var snapshot = statistics.snapshot();
    require(snapshot.inputChunks() == 100 && snapshot.inputBytes() == 1001,
        "callback counters include attempted failed input");
    require(snapshot.failedCallbacks() == 1, "failed callback accounted");
    require(snapshot.callbackP99UpperNanos() == 127 && snapshot.callbackMaxNanos() == 8000,
        "p99 upper bucket and exact maximum");
    require(snapshot.completedWrites() == 1 && snapshot.completedWriteBytes() == 5,
        "only completed writes contribute bytes");
    require(snapshot.rejectedClosingWrites() == 1 && snapshot.otherFailedWrites() == 1,
        "close rejection distinguished from other failure");
  }

  /**
   * Staged capacity workload measures traffic.
   *
   * @throws Exception if the fixture operation fails
   */
  static void stagedCapacityWorkloadMeasuresTraffic() throws Exception {
    capacityWorkload(HistoricalCapacity.defaults(0), 64, "staged-capacity-workload");
  }

  /**
   * Staged settings bound and exercise larger capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  static void stagedSettingsBoundAndExerciseLargerCapacity() throws Exception {
    var defaults = HistoricalCapacity.defaults(0);
    require(defaults.maxConnections() == 8, "default remains eight");
    var upper = new HistoricalCapacity(65_535, 64);
    require(upper.accountedTransportBytes() == 64L * 592 * 1024, "buffer allowance");
    for (int[] invalid : List.of(new int[] {-1, 8}, new int[] {65_536, 8},
        new int[] {0, 0}, new int[] {0, 65}, new int[] {0, Integer.MAX_VALUE})) {
      try {
        new HistoricalCapacity(invalid[0], invalid[1]);
        throw new AssertionError("invalid pilot settings accepted");
      } catch (IllegalArgumentException expected) {
        // No endpoint or executor was constructed.
      }
    }
    capacityWorkload(new HistoricalCapacity(0, 16), 32, "configured-capacity-workload");
  }

  private static void capacityWorkload(HistoricalCapacity settings, int rounds, String label)
      throws Exception {
    int peers = settings.maxConnections();
    int bytesPerRequest = 16;
    var active = new CountDownLatch(peers);
    var release = new CountDownLatch(1);
    var failures = new LinkedBlockingQueue<Throwable>();
    var verified = new AtomicInteger();
    try (var app = Executors.newFixedThreadPool(peers);
         var clients = Executors.newVirtualThreadPerTaskExecutor()) {
      var endpoint = new StreamPacketEndpoint(new NioTcpStreamTransportProvider(), settings.port(), peers,
          HistoricalCapacity.MAX_INPUT_CHUNKS, HistoricalCapacity.MAX_INPUT_BYTES, app,
          (id, replies) -> bytes -> replies.write(ByteBuffer.wrap(bytes)), failures::add);
      try {
        get(endpoint.start());
        var futures = new ArrayList<Future<Void>>();
        for (int peer = 0; peer < peers; peer++) {
          final int identity = peer;
          futures.add(clients.submit(() -> {
            try (var socket = connect(endpoint)) {
              assertEcho(socket, identity, 0, bytesPerRequest);
              verified.incrementAndGet();
              active.countDown();
              await(release);
              for (int round = 1; round < rounds; round++) {
                assertEcho(socket, identity, round, bytesPerRequest);
                verified.incrementAndGet();
              }
              socket.shutdownOutput();
              require(socket.getInputStream().read() == -1, "orderly peer EOF");
            }
            return null;
          }));
        }
        try {
          await(active);
          require(endpoint.routeSnapshot().active() == peers, "full staged route capacity");
          try (var rejected = connect(endpoint)) {
            require(rejected.getInputStream().read() == -1, "extra socket denied at capacity");
          }
          eventually(() -> endpoint.routeSnapshot().rejectedCapacity() == 1);
        } finally {
          release.countDown();
        }
        for (var future : futures) {
          future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        eventually(() -> endpoint.routeSnapshot().active() == 0);
        try (var replacement = connect(endpoint)) {
          assertEcho(replacement, peers, 0, bytesPerRequest);
          verified.incrementAndGet();
          replacement.shutdownOutput();
          require(replacement.getInputStream().read() == -1, "replacement retires");
        }
        eventually(() -> endpoint.routeSnapshot().active() == 0);
      } finally {
        release.countDown();
        get(endpoint.stop());
      }
      var routes = endpoint.routeSnapshot();
      int expected = peers * rounds + 1;
      long expectedBytes = (long) expected * bytesPerRequest;
      require(verified.get() == expected, "all expected echoes verified");
      require(routes.admitted() == peers + 1 && routes.retired() == peers + 1
          && routes.peak() == peers && routes.rejectedCapacity() == 1
          && routes.failed() == 0 && failures.isEmpty(), "capacity and retirement accounting");
      var traffic = endpoint.trafficSnapshot();
      require(traffic.inputBytes() == expectedBytes
          && traffic.completedWriteBytes() == expectedBytes,
          "exact echoed bytes observed by endpoint");
      require(traffic.inputChunks() > 0 && traffic.completedWrites() > 0
          && traffic.failedCallbacks() == 0 && traffic.rejectedClosingWrites() == 0
          && traffic.otherFailedWrites() == 0, "healthy staged traffic");
      require(traffic.callbackP99UpperNanos() <= traffic.callbackMaxNanos(),
          "bounded callback p99");
      System.out.println(label + " peers=" + peers + " echoes=" + expected
          + " bytes=" + expectedBytes + " rejectedCapacity=" + routes.rejectedCapacity()
          + " retired=" + routes.retired() + " callbackP99UpperNanos="
          + traffic.callbackP99UpperNanos() + " callbackMaxNanos=" + traffic.callbackMaxNanos());
    }
  }

  private static void assertEcho(Socket socket, int identity, int round, int bytes)
      throws Exception {
    byte[] request = ByteBuffer.allocate(bytes).putInt(identity).putInt(round)
        .putLong(0x0123456789ABCDEFL).array();
    socket.getOutputStream().write(request);
    require(Arrays.equals(request, socket.getInputStream().readNBytes(bytes)),
        "exact isolated echo");
  }

  private static StagedPlayerDirectory.Attachment attach(StagedPlayerDirectory directory, int id) {
    return directory.attach(new ConnectionId("check-" + id),
        data -> CompletableFuture.completedStage(null));
  }

  private static Socket connect(StreamPacketEndpoint endpoint) throws Exception {
    var socket = new Socket();
    try {
      socket.setSoTimeout(TIMEOUT_SECONDS * 1000);
      socket.connect(endpoint.localAddress().orElseThrow(), TIMEOUT_SECONDS * 1000);
      return socket;
    } catch (Exception failure) {
      socket.close();
      throw failure;
    }
  }

  private static void eventually(BooleanSupplier condition) throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
    while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
      Thread.sleep(5);
    }
    require(condition.getAsBoolean(), "condition not reached");
  }

  private static void await(CountDownLatch latch) {
    try {
      require(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "latch timed out");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  private static void get(CompletionStage<?> stage) throws Exception {
    stage.toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
  }

  private static void requireFailure(CompletionStage<?> stage, Class<? extends Throwable> expected)
      throws Exception {
    try {
      get(stage);
      throw new AssertionError("expected " + expected.getSimpleName());
    } catch (ExecutionException failed) {
      require(expected.isInstance(failed.getCause()), "unexpected failure: " + failed.getCause());
    }
  }

  private static void require(boolean valid, String explanation) {
    if (!valid) {
      throw new AssertionError(explanation);
    }
  }

  /**
   * Test held stream used by {@code StagedRolloutScenarios}, with {@code id}, {@code setListener}, {@code write}
   * operations.
   */
  private static final class HeldStream implements ReliableStream {
    private final List<CompletableFuture<Void>> pending = new ArrayList<>();
    private final List<Integer> bytes = new ArrayList<>();
    private boolean closed;

    @Override public StreamId id() { return new StreamId(1); }

    @Override public void setListener(StreamListener listener) {
      throw new AssertionError("writer should not bind a listener");
    }

    @Override public CompletionStage<Void> write(ByteBuffer data) {
      bytes.add((int) data.get(data.position()));
      var completion = new CompletableFuture<Void>();
      pending.add(completion);
      return completion;
    }

    @Override public CompletionStage<Void> closeAsync() {
      closed = true;
      return CompletableFuture.completedStage(null);
    }
  }
}

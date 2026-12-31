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

package com.tenio.core.network;

import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.configuration.NamedDatagramPlan;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.nio.NioDatagramListenerProvider;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.core.api.ServerApi;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoderImpl;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoderImpl;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.network.datagram.policy.DefaultDatagramPacketPolicy;
import com.tenio.core.server.core.ConnectionLifecycleImpl;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import com.tenio.core.transport.nio.NioDatagramSender;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.DatagramChannel;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Exercises local staged tcp connection behavior through {@code stagedWritesRejectedByCloseDoNotHideRealFailures},
 * {@code stagedTcpUsesCoreLoginCommandReconnectAndFinalReply}, {@code
 * stagedUdpAssociationIsFixedToLiveAuthenticatedPhysicalConnection} and related scenarios.
 */
class StreamEndpointConnectionTest {

  /**
   * Future wait milliseconds for this fixture.
   */
  private static final int FUTURE_WAIT_MILLISECONDS = 75;

  /**
   * Retry pause milliseconds for this fixture.
   */
  private static final int RETRY_PAUSE_MILLISECONDS = 5;

  /**
   * Creates a test instance for JUnit.
   */
  StreamEndpointConnectionTest() {
  }
  /**
   * Identity of the player used in the test.
   */
  private static final String PLAYER = "approved-local-fixture";
  /**
   * Maximum wait for a fixture operation to complete.
   */
  private static final int TIMEOUT = 6;

  /**
   * Tests staged writes rejected by close do not hide real failures.
   */
  @Test
  void stagedWritesRejectedByCloseDoNotHideRealFailures() {
    assertNull(StreamEndpoint.outboundWarningCause(
        new CompletionException(new CompletionException(new WriteAfterCloseException()))));
    var failure = new IOException("fixture write failure");
    assertSame(failure, StreamEndpoint.outboundWarningCause(new CompletionException(failure)));
    var unexpected = new IllegalStateException("fixture unexpected state");
    assertSame(unexpected,
        StreamEndpoint.outboundWarningCause(new CompletionException(unexpected)));
  }

  /**
   * Tests staged tcp uses core login command reconnect and final reply.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stagedTcpUsesCoreLoginCommandReconnectAndFinalReply() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    var filter = new DefaultConnectionFilter();
    network.setConnectionFilterClass(filter, 4);
    network.setConnectionOutboundQueueSize(16);
    var reject = new AtomicBoolean();
    network.setConnectionOutboundQueuePolicy((ignored, packet, full) ->
        reject.get() ? Decision.REJECT_SILENTLY : Decision.ACCEPT);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    var manager = network.getConnectionManager();
    var players = mock(PlayerManager.class);
    Player player = mock(PlayerOwnership.class);
    var current = new AtomicReference<ReliableConnection>();
    var logical = new PlayerLifecycleManager();
    var logicalReference = new AtomicReference<PlayerIncarnation>();
    when(PlayerOwnership.require(player).getIncarnation()).thenAnswer(ignored -> Optional.ofNullable(logicalReference.get()));
    when(PlayerOwnership.require(player).compareAndSetIncarnation(nullable(PlayerIncarnation.class), nullable(PlayerIncarnation.class)))
        .thenAnswer(call -> logicalReference.compareAndSet(call.getArgument(0), call.getArgument(1)));
    when(player.getIdentity()).thenReturn(PLAYER);
    when(player.getConnection()).thenAnswer(ignored -> Optional.ofNullable(current.get()));
    doAnswer(call -> {
      current.set(call.getArgument(0));
      return null;
    }).when(PlayerOwnership.require(player)).setConnection(nullable(ReliableConnection.class));
    when(players.getPlayerByIdentity(PLAYER)).thenReturn(player);
    var processor = ConnectionLifecycleImpl.newInstance(events, mock(ServerApi.class),
        DatagramChannelManager.newInstance());
    processor.setPlayerManager(players);
    processor.setConnectionManager(manager);
    processor.setPlayerLifecycleManager(logical);
    processor.setMaxNumberPlayers(4);
    processor.setKeepPlayerOnDisconnection(false);
    processor.setAdmissionCapacity(1);
    processor.setNetworkReaderStatistic(network.getNetworkReaderStatistic());
    processor.setNetworkWriterStatistic(network.getNetworkWriterStatistic());

    DataCollection login = DataUtility.newZeroMap().putString("name", "fixture-login");
    DataCollection reconnect = DataUtility.newMsgMap().putString("name", "fixture-reconnect");
    DataCollection normal = DataUtility.newMsgMap().putString("name", "fixture-command");
    DataCollection goodbye = DataUtility.newZeroMap().putString("name", "fixture-goodbye");
    var loggedIn = new LinkedBlockingQueue<ReliableConnection>();
    var resumed = new LinkedBlockingQueue<ReliableConnection>();
    var commands = new LinkedBlockingQueue<DataCollection>();
    var holdClose = new AtomicReference<ReliableConnection>();
    var enteredClose = new CountDownLatch(1);
    var releaseClose = new CountDownLatch(1);
    events.on(ServerEvent.CONNECTION_WILL_BE_CLOSED, parameters -> {
      if (parameters[0] == holdClose.get()) {
        enteredClose.countDown();
        try {
          if (!releaseClose.await(TIMEOUT, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Fixture did not release Core cleanup");
          }
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException("Fixture cleanup interrupted", interrupted);
        }
      }
      return null;
    });
    events.on(ServerEvent.PLAYER_CONNECTION_RETRY, parameters -> {
      var proposed = (ReliableConnection) parameters[0];
      var request = (DataCollection) parameters[1];
      if (!Arrays.equals(reconnect.toBinaries(), request.toBinaries())) {
        return Optional.empty();
      }
      ConnectionContext.require(proposed).setName(PLAYER);
      return Optional.of(player);
    });
    events.on(ServerEvent.CONNECTION_ESTABLISHED_RESULT, parameters -> {
      var admission = (ConnectionAdmission<?>) parameters[0];
      assertEquals(ConnectionEstablishedResult.SUCCESS, admission.result());
      var connection = admission.connection().orElseThrow();
      var message = admission.message().orElseThrow();
      assertArrayEquals(login.toBinaries(), message.toBinaries());
      ConnectionContext.require(connection).setName(PLAYER);
      assertTrue(ConnectionContext.require(connection).associatePlayer(player));
      logical.login(player, connection, manager.getConnectionBinding(connection.getId()).orElseThrow());
      loggedIn.add(connection);
      return null;
    });
    events.on(ServerEvent.PLAYER_CONNECTION_RESUMED, parameters -> {
      resumed.add((ReliableConnection) parameters[1]);
      return null;
    });
    events.on(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, parameters -> {
      assertSame(player, parameters[0]);
      commands.add((DataCollection) parameters[1]);
      return null;
    });

    processor.initialize();
    processor.subscribe(true, false);
    events.subscribe();
    assertThrows(IllegalStateException.class, () -> openStream(network, 0, 32));
    network.initialize();
    processor.start();
    processor.activate();
    network.activate();
    try {
      var staged = openStream(network, 0, 32);
      assertTrue(staged.localAddress().orElseThrow().getAddress().isLoopbackAddress());
      assertThrows(IllegalStateException.class, () -> openStream(network, 0, 32));
      try (var first = connect(staged.localAddress().orElseThrow())) {
        first.getOutputStream().write(encode(login));
        ReliableConnection original = loggedIn.poll(TIMEOUT, TimeUnit.SECONDS);
        assertNotNull(original);
        assertSame(original, manager.getConnectionById(original.getId()));
        PlayerIncarnation originalLogical = PlayerOwnership.incarnationOf(player).orElseThrow();
        assertTrue(ConnectionContext.hasManagedStream(original));
        assertEquals(TransportKind.STREAM, original.getTransportKind());
        assertTrue((original.getTransportKind() == TransportKind.STREAM));
        assertFalse(original.getDatagramConnection().isPresent());
        assertEquals("nio-tcp", manager.getConnectionBinding(original.getId()).orElseThrow()
            .clientConnection().orElseThrow().providerId());
        first.getOutputStream().write(encode(normal));
        assertArrayEquals(normal.toBinaries(), take(commands).toBinaries());

        try (var replacement = connect(staged.localAddress().orElseThrow())) {
          replacement.getOutputStream().write(encode(reconnect));
          ReliableConnection next = resumed.poll(TIMEOUT, TimeUnit.SECONDS);
          assertNotNull(next);
          assertNotEquals(original.getId(), next.getId());
          assertSame(next, current.get());
          assertSame(originalLogical, PlayerOwnership.incarnationOf(player).orElseThrow());
          assertEquals(next.getId(), logical.currentBinding(PLAYER)
              .orElseThrow().physicalConnectionId());
          assertEquals(-1, first.getInputStream().read());
          assertFalse(original.isActivated());

          replacement.getOutputStream().write(encode(normal));
          assertArrayEquals(normal.toBinaries(), take(commands).toBinaries());
          reject.set(true);
          network.write(ResponseImpl.newInstance().setContent(normal)
              .setRecipientConnection(next), false);
          reject.set(false);
          assertEquals(1L, staged.queueSnapshot().rejectedPolicy());
          holdClose.set(next);
          network.write(ResponseImpl.newInstance().setContent(goodbye).setRecipientConnection(next), true);
          byte[] encoded = encode(goodbye);
          assertArrayEquals(encoded, replacement.getInputStream().readNBytes(encoded.length));
          assertEquals(-1, replacement.getInputStream().read());
          assertTrue(enteredClose.await(TIMEOUT, TimeUnit.SECONDS));
          var draining = staged.stop().toCompletableFuture();
          try {
            assertThrows(IllegalStateException.class, () -> openStream(network, 0, 32));
            assertThrows(TimeoutException.class, () -> draining.get(FUTURE_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS),
                "Socket EOF must not complete stop while Core cleanup is in progress");
          } finally {
            releaseClose.countDown();
          }
          draining.get(TIMEOUT, TimeUnit.SECONDS);
        }
      }
      staged.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      assertEquals(2, staged.snapshot().retired());
      assertEquals(0, manager.getSnapshotConnectionCount());
      assertTrue(logical.currentBinding(PLAYER).isEmpty());
      assertTrue(logical.find(PLAYER).isEmpty());
      assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
      assertEquals(1L, network.getNetworkWriterStatistic().getWrittenPackets());
      var traffic = staged.trafficSnapshot();
      assertEquals(encode(login).length + encode(reconnect).length + 2L * encode(normal).length,
          traffic.inputBytes());
      assertEquals(encode(goodbye).length, traffic.completedWriteBytes());
      assertEquals(1L, traffic.completedWrites());
      assertEquals(0L, traffic.failedCallbacks());
      assertEquals(0L, traffic.otherFailedWrites());
      var queue = staged.queueSnapshot();
      assertEquals(1L, queue.admitted());
      assertEquals(1L, queue.rejectedPolicy());
      assertEquals(0L, queue.rejectedCapacity());
      assertEquals(0L, queue.rejectedOther());
    } finally {
      releaseClose.countDown();
      try {
        network.shutdown();
      } finally {
        processor.shutdown();
      }
    }
  }

  /**
   * Tests staged udp association is fixed to live authenticated physical connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stagedUdpAssociationIsFixedToLiveAuthenticatedPhysicalConnection() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    network.setConnectionFilterClass(new DefaultConnectionFilter(), 4);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    var manager = network.getConnectionManager();
    var observed = new LinkedBlockingQueue<ReliableConnection>();
    int companionPort;
    try (var reservation = DatagramChannel.open()) {
      reservation.bind(new InetSocketAddress("127.0.0.1", 0));
      companionPort = ((InetSocketAddress) reservation.getLocalAddress()).getPort();
    }
    network.configureDatagramListener(new NamedDatagramPlan("motion", List.of("game"),
        new ConfiguredDatagramListener(new NioDatagramListenerProvider(),
            new TransportServerConfig("127.0.0.1", companionPort,
                Map.of("reader-workers", "1", "cache-size", "1", "max-payload-bytes", "65507")), 1024)));
    events.on(ServerEvent.CONNECTION_REQUESTED, args -> {
      observed.add((ReliableConnection) args[0]);
      return null;
    });
    events.on(ServerEvent.CONNECTION_CLOSE_REQUESTED, args -> {
      manager.removeConnection((ReliableConnection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.setDatagramPacketPolicy(new DefaultDatagramPacketPolicy());
    network.start();
    network.activate();

    try (var udp = DatagramChannel.open()) {
      udp.bind(new InetSocketAddress("127.0.0.1", 0));
      udp.configureBlocking(false);
      var physical = new NioDatagramSender(udp);
      var peer = new InetSocketAddress("127.0.0.1", 20001);
      var route = openStream(network, 0, 32);
      ReliableConnection connection;
      DatagramSender sender;
      try (var client = connect(route.localAddress().orElseThrow())) {
        client.getOutputStream().write(encode(DataUtility.newZeroMap().putString("name", "udp")));
        connection = observed.poll(TIMEOUT, TimeUnit.SECONDS);
        assertNotNull(connection);
        sender = ConnectionContext.require(connection).namedReliableScope().sender(physical);
        assertFalse(manager.attachAuthenticatedDatagram(sender, 31, connection, peer).isPresent());
        assertTrue(ConnectionContext.require(connection).associatePlayer(mock(PlayerOwnership.class)));
        assertFalse(manager.attachAuthenticatedDatagram(
            sender, 31, connection, new InetSocketAddress("127.0.0.2", 20001)).isPresent());
        assertFalse(manager.attachAuthenticatedDatagram(physical, 31, connection, peer).isPresent());
        assertTrue(manager.attachAuthenticatedDatagram(sender, 31, connection, peer).isPresent());
        assertSame(connection, manager.getConnectionByDatagram(31));
        assertEquals(peer, connection.getDatagramConnection().orElseThrow().getRemoteAddress());
        assertFalse(manager.attachAuthenticatedDatagram(sender, 32, connection, peer).isPresent());
        assertNull(manager.getConnectionByDatagram(32));
        client.shutdownOutput();
      }
      awaitConnections(network, 0);
      assertNull(manager.getConnectionByDatagram(31));
      assertFalse(manager.attachAuthenticatedDatagram(sender, 33, connection, peer).isPresent());
      route.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      assertTrue(udp.isOpen());
    } finally {
      network.shutdown();
    }
  }

  /**
   * Tests staged tcp honors the active connection filter.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stagedTcpHonorsTheActiveConnectionFilter() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    var filter = new DefaultConnectionFilter();
    filter.addBannedAddress("127.0.0.1");
    network.setConnectionFilterClass(filter, 2);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    var observed = new LinkedBlockingQueue<ReliableConnection>();
    var results = new LinkedBlockingQueue<ConnectionAdmission<?>>();
    events.on(ServerEvent.CONNECTION_ESTABLISHED_RESULT, args -> {
      results.add((ConnectionAdmission<?>) args[0]);
      return null;
    });
    events.on(ServerEvent.CONNECTION_REQUESTED, args -> {
      observed.add((ReliableConnection) args[0]);
      return null;
    });
    events.on(ServerEvent.CONNECTION_CLOSE_REQUESTED, args -> {
      network.getConnectionManager().removeConnection((ReliableConnection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();
    try {
      var staged = openStream(network, 0, 32);
      try (var rejected = connect(staged.localAddress().orElseThrow())) {
        assertEquals(-1, rejected.getInputStream().read());
      }
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
      while (staged.snapshot().failed() == 0 && System.nanoTime() - deadline < 0) {
        Thread.sleep(RETRY_PAUSE_MILLISECONDS);
      }
      assertEquals(1, staged.snapshot().failed());
      staged.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      assertEquals(0, network.getConnectionManager().getSnapshotConnectionCount());
      assertTrue(observed.isEmpty());
      var result = results.poll(TIMEOUT, TimeUnit.SECONDS);
      assertNotNull(result);
      assertEquals(ConnectionEstablishedResult.ADDRESS_BANNED, result.result());
      assertTrue(result.connection().isEmpty());
      assertTrue(result.message().isEmpty());
      assertTrue(result.refusal().isPresent());
      assertTrue(results.isEmpty());
    } finally {
      network.shutdown();
    }
  }

  /**
   * Tests staged adapter uses explicit capacity without changing normal filter.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stagedAdapterUsesExplicitCapacityWithoutChangingNormalFilter() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    var filter = new DefaultConnectionFilter();
    network.setConnectionFilterClass(filter, 4);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    events.on(ServerEvent.CONNECTION_REQUESTED, args -> null);
    events.on(ServerEvent.CONNECTION_CLOSE_REQUESTED, args -> {
      network.getConnectionManager().removeConnection((ReliableConnection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();
    try {
      var staged = openStream(network, 0, 1);
      assertTrue(staged.localAddress().orElseThrow().getAddress().isLoopbackAddress());
      try (var first = connect(staged.localAddress().orElseThrow())) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
        while ((staged.snapshot().active() != 1
            || network.getConnectionManager().getSnapshotConnectionCount() != 1)
            && System.nanoTime() < deadline) {
          Thread.sleep(RETRY_PAUSE_MILLISECONDS);
        }
        assertEquals(1, staged.snapshot().active());
        assertEquals(1, network.getConnectionManager().getSnapshotConnectionCount());
        try (var rejected = connect(staged.localAddress().orElseThrow())) {
          assertEquals(-1, rejected.getInputStream().read());
        }
        assertEquals(1L, staged.snapshot().rejectedCapacity());
        assertEquals(1L, staged.snapshot().admitted());
      }
      staged.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      assertEquals(1L, staged.snapshot().retired());
      assertEquals(0L, staged.snapshot().failed());
      assertEquals(0, network.getConnectionManager().getSnapshotConnectionCount());
    } finally {
      network.shutdown();
    }
  }

  /**
   * Tests named stream requires fresh topology after retirement.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedStreamRequiresFreshTopologyAfterRetirement() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    prepareNamedNetwork(network, events);
    var nextEvents = EventManager.newInstance();
    var fresh = NetworkImpl.newInstance(nextEvents);
    prepareNamedNetwork(fresh, nextEvents);
    try {
      var first = openStream(network, 0, 32);
      var address = first.localAddress().orElseThrow();
      try (var peer = connect(address)) {
        awaitConnections(network, 1);
        assertThrows(IllegalStateException.class, () -> openStream(network, 0, 32));
        first.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        assertEquals(-1, peer.getInputStream().read());
      }
      assertEquals(0, network.getConnectionManager().getSnapshotConnectionCount());
      var replacement = openStream(fresh, 0, 2);
      var replacementAddress = replacement.localAddress().orElseThrow();
      assertTrue(replacementAddress.getAddress().isLoopbackAddress());
      assertEquals(0L, replacement.snapshot().admitted());
      assertEquals(1L, first.snapshot().retired());
      // An old handle must not stop or affect the replacement listener.
      first.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      try (var peer = connect(replacementAddress)) {
        awaitConnections(fresh, 1);
        assertEquals(1L, replacement.snapshot().admitted());
        replacement.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        assertEquals(-1, peer.getInputStream().read());
      }
      assertEquals(0, fresh.getConnectionManager().getSnapshotConnectionCount());
    } finally {
      fresh.shutdown();
      network.shutdown();
    }
    assertThrows(IllegalStateException.class, () -> openStream(network, 0, 32));
  }

  /**
   * Tests failed named bind preserves owner and allows fresh startup.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void failedNamedBindPreservesOwnerAndAllowsFreshStartup() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    prepareNamedNetwork(network, events);
    var nextEvents = EventManager.newInstance();
    var fresh = NetworkImpl.newInstance(nextEvents);
    prepareNamedNetwork(fresh, nextEvents);
    try (var occupied = new ServerSocket()) {
      occupied.bind(new InetSocketAddress("127.0.0.1", 0));
      int port = occupied.getLocalPort();
      assertThrows(IllegalStateException.class, () -> openStream(network, port, 32));
      // No automatic fallback and no effect on the socket owned by the operator.
      assertTrue(occupied.isBound());
      assertFalse(occupied.isClosed());
      try (var external = connect(new InetSocketAddress("127.0.0.1", port))) {
        occupied.setSoTimeout(TIMEOUT * 1000);
        try (var accepted = occupied.accept()) {
          external.getOutputStream().write(91);
          accepted.setSoTimeout(TIMEOUT * 1000);
          assertEquals(91, accepted.getInputStream().read());
        }
      }
      var replacement = openStream(fresh, 0, 32);
      assertTrue(replacement.localAddress().orElseThrow().getAddress().isLoopbackAddress());
      assertNotEquals(port, replacement.localAddress().orElseThrow().getPort());
      replacement.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
    } finally {
      fresh.shutdown();
      network.shutdown();
    }
  }

  /**
   * Supplies open stream for the fixture.
   *
   * @param network fixture network
   * @param port listener port used by the fixture
   * @param capacity fixture capacity
   * @return the stream endpoint supplied by the fixture
   * @throws Exception if the fixture operation fails
   */
  static StreamEndpoint openStream(Network network, int port, int capacity) throws Exception {
    if (port == 0) {
      try (var socket = new ServerSocket()) {
        socket.bind(new InetSocketAddress("127.0.0.1", 0));
        port = socket.getLocalPort();
      }
    }
    var plan = new ConfiguredStreamListener(new NioTcpStreamTransportProvider(),
        new TransportServerConfig("127.0.0.1", port, Map.of()), capacity);
    network.openNamedStreams(Map.of("game", plan));
    var field = NetworkImpl.class.getDeclaredField("namedStreams");
    field.setAccessible(true);
    return (StreamEndpoint) ((Map<?, ?>) field.get(network)).get("game");
  }

  private static void prepareNamedNetwork(Network network, EventManager events) {
    network.setConnectionFilterClass(new DefaultConnectionFilter(), 4);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    events.on(ServerEvent.CONNECTION_REQUESTED, args -> null);
    events.on(ServerEvent.CONNECTION_CLOSE_REQUESTED, args -> {
      network.getConnectionManager().removeConnection((ReliableConnection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();
  }

  private static void awaitConnections(Network network, int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
    while (network.getConnectionManager().getSnapshotConnectionCount() != expected
        && System.nanoTime() - deadline < 0) {
      Thread.sleep(RETRY_PAUSE_MILLISECONDS);
    }
    assertEquals(expected, network.getConnectionManager().getSnapshotConnectionCount());
  }

  private static Socket connect(InetSocketAddress address) throws Exception {
    var socket = new Socket();
    try {
      socket.setSoTimeout(TIMEOUT * 1000);
      socket.connect(address, TIMEOUT * 1000);
      return socket;
    } catch (Exception failure) {
      socket.close();
      throw failure;
    }
  }

  private static DataCollection take(LinkedBlockingQueue<DataCollection> values) throws Exception {
    var message = values.poll(TIMEOUT, TimeUnit.SECONDS);
    assertNotNull(message);
    return message;
  }

  private static byte[] encode(DataCollection value) {
    var packet = PacketImpl.newInstance();
    packet.hasLengthPrefixed(true);
    packet.setDataType(value.getType());
    packet.setData(value.toBinaries());
    return new BinaryPacketEncoderImpl().encode(packet).getData();
  }
}

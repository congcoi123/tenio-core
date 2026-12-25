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
import com.tenio.core.configuration.legacy.LocalStreamPilotSettings;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoderImpl;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoderImpl;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.zero.engine.manager.DatagramChannelManager;
import com.tenio.core.server.core.ZeroProcessorImpl;
import com.tenio.core.server.session.PlayerLifecycleManager;
import com.tenio.core.session.internal.PlayerIncarnation;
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
 * stagedUdpAssociationIsFixedToLiveAuthenticatedPhysicalSession} and related scenarios.
 */
class StreamEndpointConnectionTest {
  private static final String PLAYER = "approved-local-fixture";
  private static final int TIMEOUT = 6;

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

  @Test
  void stagedTcpUsesCoreLoginCommandReconnectAndFinalReply() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    var filter = new DefaultConnectionFilter();
    network.setConnectionFilterClass(filter, 4);
    network.setConnectionInboundQueueSize(16);
    network.setConnectionOutboundQueueSize(16);
    var reject = new AtomicBoolean();
    network.setConnectionOutboundQueuePolicy((ignored, packet, full) ->
        reject.get() ? Decision.REJECT_SILENTLY : Decision.ACCEPT);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    var manager = network.getConnectionManager();
    var players = mock(PlayerManager.class);
    Player player = mock(PlayerOwnership.class);
    var current = new AtomicReference<Connection>();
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
    }).when(PlayerOwnership.require(player)).setConnection(nullable(Connection.class));
    when(players.getPlayerByIdentity(PLAYER)).thenReturn(player);
    var processor = ZeroProcessorImpl.newInstance(events, mock(ServerApi.class),
        DatagramChannelManager.newInstance());
    processor.setPlayerManager(players);
    processor.setConnectionManager(manager);
    processor.setPlayerLifecycleManager(logical);
    processor.setMaxNumberPlayers(4);
    processor.setKeepPlayerOnDisconnection(false);
    processor.setThreadPoolSize(1);
    processor.setNetworkReaderStatistic(network.getNetworkReaderStatistic());
    processor.setNetworkWriterStatistic(network.getNetworkWriterStatistic());

    DataCollection login = DataUtility.newZeroMap().putString("name", "fixture-login");
    DataCollection reconnect = DataUtility.newMsgMap().putString("name", "fixture-reconnect");
    DataCollection normal = DataUtility.newMsgMap().putString("name", "fixture-command");
    DataCollection goodbye = DataUtility.newZeroMap().putString("name", "fixture-goodbye");
    var loggedIn = new LinkedBlockingQueue<Connection>();
    var resumed = new LinkedBlockingQueue<Connection>();
    var commands = new LinkedBlockingQueue<DataCollection>();
    var holdClose = new AtomicReference<Connection>();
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
      var proposed = (Connection) parameters[0];
      var request = (DataCollection) parameters[1];
      if (!Arrays.equals(reconnect.toBinaries(), request.toBinaries())) {
        return Optional.empty();
      }
      ConnectionContext.require(proposed).setName(PLAYER);
      return Optional.of(player);
    });
    events.on(ServerEvent.CONNECTION_ESTABLISHED_RESULT, parameters -> {
      assertEquals(ConnectionEstablishedResult.SUCCESS, parameters[2]);
      var session = (Connection) parameters[0];
      var message = (DataCollection) parameters[1];
      assertArrayEquals(login.toBinaries(), message.toBinaries());
      ConnectionContext.require(session).setName(PLAYER);
      assertTrue(ConnectionContext.require(session).associatePlayer(player));
      logical.login(player, session, manager.getConnectionBinding(session.getId()).orElseThrow());
      loggedIn.add(session);
      return null;
    });
    events.on(ServerEvent.PLAYER_CONNECTION_RESUMED, parameters -> {
      resumed.add((Connection) parameters[1]);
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
    assertThrows(IllegalStateException.class, () -> network.openLocalStreamPilot(0));
    network.initialize();
    processor.start();
    processor.activate();
    network.activate();
    try {
      var staged = network.openLocalStreamPilot(0);
      assertTrue(staged.localAddress().orElseThrow().getAddress().isLoopbackAddress());
      assertThrows(IllegalStateException.class, () -> network.openLocalStreamPilot(0));
      try (var first = connect(staged.localAddress().orElseThrow())) {
        first.getOutputStream().write(encode(login));
        Connection original = loggedIn.poll(TIMEOUT, TimeUnit.SECONDS);
        assertNotNull(original);
        assertSame(original, manager.getConnectionById(original.getId()));
        PlayerIncarnation originalLogical = PlayerOwnership.incarnationOf(player).orElseThrow();
        assertTrue(ConnectionContext.hasManagedStream(original));
        assertEquals(TransportKind.STREAM, original.getTransportKind());
        assertTrue(original.isStream());
        assertFalse(original.hasDatagramAssociation());
        assertEquals("staged-tcp", manager.getConnectionBinding(original.getId()).orElseThrow()
            .clientConnection().orElseThrow().providerId());
        first.getOutputStream().write(encode(normal));
        assertArrayEquals(normal.toBinaries(), take(commands).toBinaries());

        try (var replacement = connect(staged.localAddress().orElseThrow())) {
          replacement.getOutputStream().write(encode(reconnect));
          Connection next = resumed.poll(TIMEOUT, TimeUnit.SECONDS);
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
            assertThrows(IllegalStateException.class, () -> network.openLocalStreamPilot(0));
            assertThrows(TimeoutException.class, () -> draining.get(75, TimeUnit.MILLISECONDS),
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

  @Test
  void stagedUdpAssociationIsFixedToLiveAuthenticatedPhysicalSession() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    network.setConnectionFilterClass(new DefaultConnectionFilter(), 4);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    var manager = network.getConnectionManager();
    var observed = new LinkedBlockingQueue<Connection>();
    events.on(ServerEvent.SESSION_REQUEST_CONNECTION, args -> {
      observed.add((Connection) args[0]);
      return null;
    });
    events.on(ServerEvent.SESSION_WILL_BE_CLOSED, args -> {
      manager.removeConnection((Connection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();

    try (var udp = DatagramChannel.open()) {
      udp.bind(new InetSocketAddress("127.0.0.1", 0));
      udp.configureBlocking(false);
      var sender = new NioDatagramSender(udp);
      var peer = new InetSocketAddress("127.0.0.1", 20001);
      var route = network.openLocalStreamPilot(0);
      Connection session;
      try (var client = connect(route.localAddress().orElseThrow())) {
        client.getOutputStream().write(encode(DataUtility.newZeroMap().putString("name", "udp")));
        session = observed.poll(TIMEOUT, TimeUnit.SECONDS);
        assertNotNull(session);
        assertFalse(manager.attachAuthenticatedDatagram(sender, 31, session, peer));
        assertTrue(ConnectionContext.require(session).associatePlayer(mock(PlayerOwnership.class)));
        assertFalse(manager.attachAuthenticatedDatagram(
            sender, 31, session, new InetSocketAddress("127.0.0.2", 20001)));
        assertThrows(IllegalArgumentException.class,
            () -> manager.addDatagramForConnection(sender, 31, session));
        assertTrue(manager.attachAuthenticatedDatagram(sender, 31, session, peer));
        assertSame(session, manager.getConnectionByDatagram(31));
        assertEquals(peer, session.getDatagramRemoteAddress());
        assertFalse(manager.attachAuthenticatedDatagram(sender, 32, session, peer));
        assertNull(manager.getConnectionByDatagram(32));
        client.shutdownOutput();
      }
      awaitSessions(network, 0);
      assertNull(manager.getConnectionByDatagram(31));
      assertFalse(manager.attachAuthenticatedDatagram(sender, 33, session, peer));
      route.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      assertTrue(udp.isOpen());
    } finally {
      network.shutdown();
    }
  }

  @Test
  void stagedTcpHonorsTheActiveConnectionFilter() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    var filter = new DefaultConnectionFilter();
    filter.addBannedAddress("127.0.0.1");
    network.setConnectionFilterClass(filter, 2);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    var observed = new LinkedBlockingQueue<Connection>();
    events.on(ServerEvent.SESSION_REQUEST_CONNECTION, args -> {
      observed.add((Connection) args[0]);
      return null;
    });
    events.on(ServerEvent.SESSION_WILL_BE_CLOSED, args -> {
      network.getConnectionManager().removeConnection((Connection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();
    try {
      var staged = network.openLocalStreamPilot(0);
      try (var rejected = connect(staged.localAddress().orElseThrow())) {
        assertEquals(-1, rejected.getInputStream().read());
      }
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
      while (staged.snapshot().failed() == 0 && System.nanoTime() - deadline < 0) {
        Thread.sleep(5);
      }
      assertEquals(1, staged.snapshot().failed());
      staged.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      assertEquals(0, network.getConnectionManager().getSnapshotConnectionCount());
      assertTrue(observed.isEmpty());
    } finally {
      network.shutdown();
    }
  }

  @Test
  void stagedAdapterUsesExplicitCapacityWithoutChangingNormalFilter() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    var filter = new DefaultConnectionFilter();
    network.setConnectionFilterClass(filter, 4);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    events.on(ServerEvent.SESSION_REQUEST_CONNECTION, args -> null);
    events.on(ServerEvent.SESSION_WILL_BE_CLOSED, args -> {
      network.getConnectionManager().removeConnection((Connection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();
    try {
      var staged = network.openLocalStreamPilot(new LocalStreamPilotSettings(0, 1));
      assertTrue(staged.localAddress().orElseThrow().getAddress().isLoopbackAddress());
      try (var first = connect(staged.localAddress().orElseThrow())) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
        while ((staged.snapshot().active() != 1
            || network.getConnectionManager().getSnapshotConnectionCount() != 1)
            && System.nanoTime() < deadline) {
          Thread.sleep(5);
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

  @Test
  void stagedPilotReopensOnlyAfterSuccessfulRetirement() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    prepareLocalPilotNetwork(network, events);
    try {
      var first = network.openLocalStreamPilot(0);
      var address = first.localAddress().orElseThrow();
      try (var peer = connect(address)) {
        awaitSessions(network, 1);
        assertThrows(IllegalStateException.class, () -> network.openLocalStreamPilot(0));
        first.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        assertEquals(-1, peer.getInputStream().read());
      }
      assertEquals(0, network.getConnectionManager().getSnapshotConnectionCount());
      var replacement = network.openLocalStreamPilot(new LocalStreamPilotSettings(0, 2));
      var replacementAddress = replacement.localAddress().orElseThrow();
      assertTrue(replacementAddress.getAddress().isLoopbackAddress());
      assertEquals(0L, replacement.snapshot().admitted());
      assertEquals(1L, first.snapshot().retired());
      // An old handle must not stop or affect the replacement listener.
      first.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      try (var peer = connect(replacementAddress)) {
        awaitSessions(network, 1);
        assertEquals(1L, replacement.snapshot().admitted());
        replacement.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        assertEquals(-1, peer.getInputStream().read());
      }
      assertEquals(0, network.getConnectionManager().getSnapshotConnectionCount());
    } finally {
      network.shutdown();
    }
    assertThrows(IllegalStateException.class, () -> network.openLocalStreamPilot(0));
  }

  @Test
  void failedLocalBindDoesNotConsumeThePilotForTheLifetimeOfCore() throws Exception {
    var events = EventManager.newInstance();
    Network network = NetworkImpl.newInstance(events);
    prepareLocalPilotNetwork(network, events);
    try (var occupied = new ServerSocket()) {
      occupied.bind(new InetSocketAddress("127.0.0.1", 0));
      int port = occupied.getLocalPort();
      assertThrows(IllegalStateException.class, () -> network.openLocalStreamPilot(port));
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
      var replacement = network.openLocalStreamPilot(0);
      assertTrue(replacement.localAddress().orElseThrow().getAddress().isLoopbackAddress());
      assertNotEquals(port, replacement.localAddress().orElseThrow().getPort());
      replacement.stop().toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
    } finally {
      network.shutdown();
    }
  }

  private static void prepareLocalPilotNetwork(Network network, EventManager events) {
    network.setConnectionFilterClass(new DefaultConnectionFilter(), 4);
    network.setPacketDecoder(new BinaryPacketDecoderImpl());
    network.setPacketEncoder(new BinaryPacketEncoderImpl());
    events.on(ServerEvent.SESSION_REQUEST_CONNECTION, args -> null);
    events.on(ServerEvent.SESSION_WILL_BE_CLOSED, args -> {
      network.getConnectionManager().removeConnection((Connection) args[0]);
      return null;
    });
    events.subscribe();
    network.initialize();
    network.activate();
  }

  private static void awaitSessions(Network network, int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
    while (network.getConnectionManager().getSnapshotConnectionCount() != expected
        && System.nanoTime() - deadline < 0) {
      Thread.sleep(5);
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

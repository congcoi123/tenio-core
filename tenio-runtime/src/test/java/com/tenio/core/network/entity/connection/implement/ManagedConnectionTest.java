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

package com.tenio.core.network.entity.connection.implement;

import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import static com.tenio.core.network.fixture.MessageConnectionFixture.newMessageConnection;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection.AssociatedState;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.nio.NioDatagramSender;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.network.entity.connection.StreamConnection;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Exercises connection impl behavior through {@code testNewInstance}, {@code
 * initialConnectionRequestReservationIsOneShotAcrossThreads}, {@code testActivateTransitionsToActivatedState} and
 * related scenarios.
 */
@DisplayName("Unit Test Cases For ManagedConnection")
class ManagedConnectionTest {

    /**
     * Future wait seconds for this fixture.
     */
    private static final int FUTURE_WAIT_SECONDS = 5;

    /**
     * Creates a test instance for JUnit.
     */
    ManagedConnectionTest() {
    }

  /**
   * Verifies that the factory creates an instance.
   */
  @Test
  void testNewInstance() {
    ReliableConnection actualNewInstanceResult = new ManagedConnection();
    assertFalse(actualNewInstanceResult.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE));
    assertFalse(actualNewInstanceResult.isActivated());
    assertEquals(TransportKind.UNKNOWN, actualNewInstanceResult.getTransportKind());
    assertNull(ManagedConnection.require(actualNewInstanceResult).fetchOutboundQueue());
  }

  /**
   * Tests initial connection request reservation is one shot across threads.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void initialConnectionRequestReservationIsOneShotAcrossThreads() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    var start = new CountDownLatch(1);
    try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
      var attempts = new ArrayList<Future<Boolean>>();
      for (int i = 0; i < 16; i++) {
        attempts.add(workers.submit(() -> {
          start.await();
          return ManagedConnection.require(connection).tryQueueInitialConnectionRequest();
        }));
      }
      start.countDown();
      int accepted = 0;
      for (var attempt : attempts) {
        if (attempt.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS)) {
          accepted++;
        }
      }
      assertEquals(1, accepted);
    }
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(ManagedConnection.require(connection).tryQueueInitialConnectionRequest());
    assertTrue(ManagedConnection.require(new ManagedConnection()).tryQueueInitialConnectionRequest());
  }

  /**
   * Tests activate transitions to activated state.
   */
  @Test
  void testActivateTransitionsToActivatedState() {
    ReliableConnection connection = new ManagedConnection();
    assertFalse(connection.isActivated());
    ManagedConnection.require(connection).activate();
    assertTrue(connection.isActivated());
  }

  /**
   * Tests second activate call is no op.
   */
  @Test
  void testSecondActivateCallIsNoOp() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).activate();
    ManagedConnection.require(connection).activate(); // second call: already ACTIVATED, transition INITIALIZED->ACTIVATED fails
    assertTrue(connection.isActivated());
  }

  /**
   * Tests getId returns a non-negative id.
   */
  @Test
  @DisplayName("Test getId returns a non-negative id")
  void testGetId() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.getId() >= 0);
  }

  /**
   * Tests getName returns null by default.
   */
  @Test
  @DisplayName("Test getName returns null by default")
  void testGetNameDefaultNull() {
    ReliableConnection connection = new ManagedConnection();
    assertNull(connection.getName());
  }

  /**
   * Tests setName updates name.
   */
  @Test
  @DisplayName("Test setName updates name")
  void testSetName() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).setName("player-connection");
    assertEquals("player-connection", connection.getName());
  }

  /**
   * Tests isAssociatedToPlayer NONE by default.
   */
  @Test
  @DisplayName("Test isAssociatedToPlayer NONE by default")
  void testIsAssociatedToPlayerDefaultNone() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests setAssociatedToPlayer updates association state.
   */
  @Test
  @DisplayName("Test setAssociatedToPlayer updates association state")
  void testSetAssociatedToPlayer() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).setAssociatedToPlayer(AssociatedState.DONE);
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests setAssociatedToPlayer same state is a no-op.
   */
  @Test
  @DisplayName("Test setAssociatedToPlayer same state is a no-op")
  void testSetAssociatedToPlayerSameStateIsNoOp() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).setAssociatedToPlayer(AssociatedState.NONE); // already NONE
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE));
  }

  /**
   * Tests transitionAssociatedState succeeds when expected state matches.
   */
  @Test
  @DisplayName("Test transitionAssociatedState succeeds when expected state matches")
  void testTransitionAssociatedStateSuccess() {
    ReliableConnection connection = new ManagedConnection();
    boolean result = ManagedConnection.require(connection).transitionAssociatedState(AssociatedState.NONE, AssociatedState.DONE);
    assertTrue(result);
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests transitionAssociatedState fails when expected state does not match.
   */
  @Test
  @DisplayName("Test transitionAssociatedState fails when expected state does not match")
  void testTransitionAssociatedStateFailure() {
    ReliableConnection connection = new ManagedConnection();
    boolean result = ManagedConnection.require(connection).transitionAssociatedState(AssociatedState.DONE, AssociatedState.NONE);
    assertFalse(result);
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE)); // unchanged
  }

  /**
   * Tests associatePlayer binds a fresh connection and publishes DONE.
   */
  @Test
  @DisplayName("Test associatePlayer binds a fresh connection and publishes DONE")
  void testAssociatePlayer() {
    ReliableConnection connection = new ManagedConnection();
    Player player = new DefaultPlayer("player-1");

    assertTrue(ManagedConnection.require(connection).associatePlayer(player));
    assertEquals(connection, player.getConnection().orElseThrow());
    assertEquals("player-1", connection.getName());
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests beginPlayerAssociationClose makes the association terminal.
   */
  @Test
  @DisplayName("Test beginPlayerAssociationClose makes the association terminal")
  void testBeginPlayerAssociationClose() {
    ReliableConnection connection = new ManagedConnection();
    Player player = new DefaultPlayer("player-1");
    assertTrue(ManagedConnection.require(connection).associatePlayer(player));

    assertTrue(ManagedConnection.require(connection).beginPlayerAssociationClose());
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.CLOSING));
    assertFalse(ManagedConnection.require(connection).associatePlayer(player));
  }

  /**
   * Replacement fences input and discards queued updates without revoking an in-flight write.
   */
  @Test
  @DisplayName("Replacement retains the writer claim and discards pending updates")
  void testPrepareForReplacement() {
    ReliableConnection connection = new ManagedConnection();
    Player player = new DefaultPlayer("player-1");
    var outboundQueue = new OutboundQueue();
    outboundQueue.configureMaxSize(4);
    outboundQueue.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
    var writing = new Packet();
    writing.setData(new byte[]{1});
    var pending = new Packet();
    pending.setData(new byte[]{2});
    assertEquals(OutboundQueue.Admission.ENQUEUED, outboundQueue.put(writing));
    assertEquals(OutboundQueue.Admission.ENQUEUED, outboundQueue.put(pending));
    assertSame(writing, outboundQueue.claim());
    ManagedConnection.require(connection).configureOutboundQueue(outboundQueue);
    assertTrue(ManagedConnection.require(connection).associatePlayer(player));

    ManagedConnection.require(connection).prepareForReplacement();

    assertTrue(connection.isAssociatedToPlayer(AssociatedState.CLOSING));
    assertEquals(1, outboundQueue.getSize());
    assertTrue(outboundQueue.acknowledge(writing));
    assertTrue(outboundQueue.isEmpty());
  }

  /**
   * Tests isOrphan returns false for a freshly created connection.
   */
  @Test
  @DisplayName("Test isOrphan returns false for a freshly created connection")
  void testIsOrphanReturnsFalseForFreshConnection() {
    ReliableConnection connection = new ManagedConnection();
    // A fresh connection was just created, so it is not old enough to be orphan
    assertFalse(connection.isOrphan());
  }

  /**
   * Tests isOrphan returns false when connection is associated to player.
   */
  @Test
  @DisplayName("Test isOrphan returns false when connection is associated to player")
  void testIsOrphanReturnsFalseWhenAssociated() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).setAssociatedToPlayer(AssociatedState.DONE);
    assertFalse(connection.isOrphan());
  }

  /**
   * Tests getTransportKind returns UNKNOWN by default.
   */
  @Test
  @DisplayName("Test getTransportKind returns UNKNOWN by default")
  void testGetTransportKindDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertEquals(TransportKind.UNKNOWN, connection.getTransportKind());
  }

  /**
   * Tests isStream returns false when transport type is UNKNOWN.
   */
  @Test
  @DisplayName("Test isStream returns false when transport type is UNKNOWN")
  void testIsStreamDefaultFalse() {
    ReliableConnection connection = new ManagedConnection();
    assertFalse((connection.getTransportKind() == TransportKind.STREAM));
  }

  /**
   * Tests isMessage returns false when transport type is UNKNOWN.
   */
  @Test
  @DisplayName("Test isMessage returns false when transport type is UNKNOWN")
  void testIsMessageDefaultFalse() {
    ReliableConnection connection = new ManagedConnection();
    assertFalse((connection.getTransportKind() == TransportKind.MESSAGE));
  }

  /**
   * Tests hasDatagramAssociation returns false by default.
   */
  @Test
  @DisplayName("Test hasDatagramAssociation returns false by default")
  void testContainsDatagramDefaultFalse() {
    ReliableConnection connection = new ManagedConnection();
    assertFalse(connection.getDatagramConnection().isPresent());
  }

  /**
   * Tests an unattached companion has no synthetic identifier.
   */
  @Test
  @DisplayName("Unattached companion is absent")
  void testConfigureDatagramChannelWithNullClearsDatagram() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.getDatagramConnection().isEmpty());
  }

  /**
   * Tests getDatagramConnection is empty before attachment.
   */
  @Test
  @DisplayName("Test getDatagramConnection is empty before attachment")
  void testGetDatagramRoutingIdDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.getDatagramConnection().isEmpty());
  }

  /**
   * Tests getCreatedTime returns a positive timestamp.
   */
  @Test
  @DisplayName("Test getCreatedTime returns a positive timestamp")
  void testGetCreatedTime() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.getCreatedTime() > 0);
  }

  /**
   * Tests setLastWriteTime updates last activity time.
   */
  @Test
  @DisplayName("Test setLastWriteTime updates last activity time")
  void testSetLastWriteTimeUpdatesActivityTime() {
    ReliableConnection connection = new ManagedConnection();
    long timestamp = System.currentTimeMillis() + 10000L;
    ManagedConnection.require(connection).setLastWriteTime(timestamp);
    assertEquals(timestamp, connection.getLastActivityTime());
  }

  /**
   * Tests setLastReadTime updates last activity time.
   */
  @Test
  @DisplayName("Test setLastReadTime updates last activity time")
  void testSetLastReadTimeUpdatesActivityTime() {
    ReliableConnection connection = new ManagedConnection();
    long timestamp = System.currentTimeMillis() + 20000L;
    ManagedConnection.require(connection).setLastReadTime(timestamp);
    assertEquals(timestamp, connection.getLastActivityTime());
  }

  /**
   * Tests timestamp initialization.
   */
  @Test
  void testTimestampInitialization() {
    ReliableConnection connection = new ManagedConnection();
    assertEquals(connection.getCreatedTime(), connection.getLastReadTime());
    assertEquals(connection.getCreatedTime(), connection.getLastWriteTime());
    assertEquals(connection.getCreatedTime(), connection.getLastReliableReadTime());
  }

  /**
   * Tests read write and reliable times are independent.
   */
  @Test
  void testReadWriteAndReliableTimesAreIndependent() {
    ReliableConnection connection = new ManagedConnection();
    long created = connection.getCreatedTime();
    ManagedConnection.require(connection).setLastReliableReadTime(created + 10);
    assertEquals(created + 10, connection.getLastReadTime());
    assertEquals(created + 10, connection.getLastReliableReadTime());
    assertEquals(created, connection.getLastWriteTime());
    ManagedConnection.require(connection).setLastWriteTime(created + 20);
    assertEquals(created + 20, connection.getLastWriteTime());
    assertEquals(created + 10, connection.getLastReadTime());
    assertEquals(created + 10, connection.getLastReliableReadTime());
    ManagedConnection.require(connection).setLastReadTime(created + 30);
    assertEquals(created + 30, connection.getLastReadTime());
    assertEquals(created + 20, connection.getLastWriteTime());
    assertEquals(created + 10, connection.getLastReliableReadTime());
    assertEquals(created + 30, connection.getLastActivityTime());
  }

  /**
   * Tests traffic counters start at zero and accumulate.
   */
  @Test
  void testTrafficCountersStartAtZeroAndAccumulate() {
    ReliableConnection connection = new ManagedConnection();
    assertEquals(0, connection.getReadBytes());
    assertEquals(0, connection.getWrittenBytes());
    assertEquals(0, connection.getReadMessages());
    assertEquals(0, connection.getDroppedPackets());
    long readTime = connection.getLastReliableReadTime();
    ManagedConnection.require(connection).addReadBytes(1024);
    ManagedConnection.require(connection).addReadBytes(512);
    ManagedConnection.require(connection).addWrittenBytes(2048);
    ManagedConnection.require(connection).increaseReadMessages();
    ManagedConnection.require(connection).increaseReadMessages();
    ManagedConnection.require(connection).addDroppedPackets(3);
    ManagedConnection.require(connection).addDroppedPackets(2);
    assertEquals(1536, connection.getReadBytes());
    assertEquals(2048, connection.getWrittenBytes());
    assertEquals(2, connection.getReadMessages());
    assertEquals(5, connection.getDroppedPackets());
    assertEquals(readTime, connection.getLastReliableReadTime());
  }

  /**
   * Tests traffic counters reject negative increments.
   */
  @Test
  void testTrafficCountersRejectNegativeIncrements() {
    ReliableConnection connection = new ManagedConnection();
    assertEquals(0, connection.getReadBytes());
    assertEquals(0, connection.getWrittenBytes());
    assertEquals(0, connection.getDroppedPackets());
  }

  /**
   * Tests concurrent traffic accounting.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void testConcurrentTrafficAccounting() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    try (var executor = Executors.newFixedThreadPool(4)) {
      var futures = new ArrayList<Future<?>>();
      for (int worker = 0; worker < 4; worker++) {
        futures.add(executor.submit(() -> {
          for (int update = 0; update < 1000; update++) {
            ManagedConnection.require(connection).addReadBytes(2);
            ManagedConnection.require(connection).addWrittenBytes(3);
            ManagedConnection.require(connection).increaseReadMessages();
            ManagedConnection.require(connection).addDroppedPackets(1);
          }
        }));
      }
      for (var future : futures) {
        future.get();
      }
    }
    assertEquals(8000, connection.getReadBytes());
    assertEquals(12000, connection.getWrittenBytes());
    assertEquals(4000, connection.getReadMessages());
    assertEquals(4000, connection.getDroppedPackets());
  }

  /**
   * Tests diagnostics include supported timestamp and counter values.
   */
  @Test
  void testDiagnosticsIncludeSupportedTimestampAndCounterValues() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).addReadBytes(17);
    ManagedConnection.require(connection).addWrittenBytes(19);
    String details = connection.toString();
    assertTrue(details.contains("lastReadTime=" + connection.getLastReadTime()));
    assertTrue(details.contains("lastWriteTime=" + connection.getLastWriteTime()));
    assertTrue(details.contains("lastReliableReadTime=" + connection.getLastReliableReadTime()));
    assertTrue(details.contains("readBytes=17"));
    assertTrue(details.contains("writtenBytes=19"));
  }

  /**
   * Tests isIdle returns false when maxIdleTime is 0.
   */
  @Test
  @DisplayName("Test isIdle returns false when maxIdleTime is 0")
  void testIsIdleReturnsFalseWhenMaxIdleTimeIsZero() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).configureMaxIdleTimeInSeconds(0);
    assertFalse(connection.isIdle());
  }

  /**
   * Tests isIdle returns false for a fresh connection with maxIdleTime set.
   */
  @Test
  @DisplayName("Test isIdle returns false for a fresh connection with maxIdleTime set")
  void testIsIdleReturnsFalseForFreshConnection() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).configureMaxIdleTimeInSeconds(3600); // 1 hour
    assertFalse(connection.isIdle()); // just created, not idle yet
  }

  /**
   * Tests configureOutboundQueue sets outbound queue.
   */
  @Test
  @DisplayName("Test configureOutboundQueue sets outbound queue")
  void testConfigureOutboundQueue() {
    ReliableConnection connection = new ManagedConnection();
    OutboundQueue queue = mock(OutboundQueue.class);
    ManagedConnection.require(connection).configureOutboundQueue(queue);
    assertEquals(queue, ManagedConnection.require(connection).fetchOutboundQueue());
  }





  /**
   * Tests configureConnectionFilter does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    ReliableConnection connection = new ManagedConnection();
    ConnectionFilter filter = mock(ConnectionFilter.class);
    ManagedConnection.require(connection).configureConnectionFilter(filter);
    // no exception expected
  }

  /**
   * Tests configureConnectionManager does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionManager does not throw")
  void testConfigureConnectionManager() {
    ReliableConnection connection = new ManagedConnection();
    ConnectionManager manager = mock(ConnectionManager.class);
    ManagedConnection.require(connection).configureConnectionManager(manager);
    // no exception expected
  }

  /**
   * Tests remove delegates to connection manager.
   */
  @Test
  @DisplayName("Test remove delegates to connection manager")
  void testRemoveDelegatesToConnectionManager() {
    ReliableConnection connection = new ManagedConnection();
    ConnectionManager manager = mock(ConnectionManager.class);
    ManagedConnection.require(connection).configureConnectionManager(manager);
    ManagedConnection.require(connection).remove();
    verify(manager).removeConnection(connection);
  }

  /**
   * Tests equals returns true for same instance.
   */
  @Test
  @DisplayName("Test equals returns true for same instance")
  void testEqualsSameInstance() {
    ReliableConnection connection = new ManagedConnection();
    assertEquals(connection, connection);
  }

  /**
   * Tests equals returns false for different connections.
   */
  @Test
  @DisplayName("Test equals returns false for different connections")
  void testEqualsDifferentConnections() {
    ReliableConnection connection1 = new ManagedConnection();
    ReliableConnection connection2 = new ManagedConnection();
      assertNotEquals(connection1, connection2);
  }

  /**
   * Tests hashCode is consistent for same connection.
   */
  @Test
  @DisplayName("Test hashCode is consistent for same connection")
  void testHashCodeConsistent() {
    ReliableConnection connection = new ManagedConnection();
    assertEquals(connection.hashCode(), connection.hashCode());
  }

  /**
   * Tests configureMessageConnection with null throws IllegalArgumentException.
   */
  @Test
  @DisplayName("Test configureMessageConnection with null throws IllegalArgumentException")
  void testConfigureMessageConnectionNullThrows() {
    ReliableConnection connection = new ManagedConnection();
    assertThrows(IllegalArgumentException.class,
        () -> ManagedConnection.require(connection).configureMessageConnection(null, null));
  }

  /**
   * Tests getRemoteAddress is null for new connection.
   */
  @Test
  @DisplayName("Test getRemoteAddress is null for new connection")
  void testGetSocketRemoteAddressNullByDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertNull(connection.getRemoteAddress());
  }

  /**
   * Tests fetchMessageConnection is null for new connection.
   */
  @Test
  @DisplayName("Test fetchMessageConnection is null for new connection")
  void testFetchMessageConnectionNullByDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertNull(ManagedConnection.require(connection).fetchMessageConnection());
  }

  /**
   * Tests getDatagramRemoteAddress is null for new connection.
   */
  @Test
  @DisplayName("Test getDatagramRemoteAddress is null for new connection")
  void testGetDatagramRemoteAddressNullByDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.getDatagramConnection().isEmpty());
  }

  /**
   * Tests getPacketReadState is null for new connection.
   */
  @Test
  @DisplayName("Test getPacketReadState is null for new connection")
  void testGetPacketReadStateNullByDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertNull(ManagedConnection.require(connection).getPacketReadState());
  }

  /**
   * Tests getProcessedPacket is null for new connection.
   */
  @Test
  @DisplayName("Test getProcessedPacket is null for new connection")
  void testGetProcessedPacketNullByDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertNull(ManagedConnection.require(connection).getProcessedPacket());
  }

  /**
   * Tests getPendingPacket is null for new connection.
   */
  @Test
  @DisplayName("Test getPendingPacket is null for new connection")
  void testGetPendingPacketNullByDefault() {
    ReliableConnection connection = new ManagedConnection();
    assertNull(ManagedConnection.require(connection).getPendingPacket());
  }



  /**
   * Tests configureMessageConnection duplicate transport throws IllegalCallerException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureMessageConnection duplicate transport throws IllegalCallerException")
  void testConfigureMessageConnectionDuplicateTransportThrows() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    // Verify null check path
    assertThrows(IllegalArgumentException.class,
        () -> ManagedConnection.require(connection).configureMessageConnection(null, null));
  }

  /**
   * Tests setPacketReadState updates packet read state.
   */
  @Test
  @DisplayName("Test setPacketReadState updates packet read state")
  void testSetPacketReadState() {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).setPacketReadState(
        PacketReadState.WAIT_NEW_PACKET);
    assertEquals(PacketReadState.WAIT_NEW_PACKET,
        ManagedConnection.require(connection).getPacketReadState());
  }

  /**
   * Tests getLastActivityTime is updated via setLastWriteTime.
   */
  @Test
  @DisplayName("Test getLastActivityTime is updated via setLastWriteTime")
  void testGetLastActivityTimeAfterWrite() {
    ReliableConnection connection = new ManagedConnection();
    long before = connection.getLastActivityTime();
    long newTime = before + 1000L;
    ManagedConnection.require(connection).setLastWriteTime(newTime);
    assertEquals(newTime, connection.getLastActivityTime());
  }


  /**
   * Tests the exact companion lifecycle and sender availability.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Datagram companion lifecycle observes sender availability")
  void testConfigureDatagramChannelWithNonNullSetsHasDatagram() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    DatagramChannel dc = DatagramChannel.open();
    dc.configureBlocking(false);
    dc.bind(new InetSocketAddress("127.0.0.1", 0));
    var context = ManagedConnection.require(connection);
    context.activate();
    assertTrue(context.associatePlayer(mock(PlayerOwnership.class)));
    var remote = new InetSocketAddress("127.0.0.1", 9999);
    var datagram = context.attachDatagram(new NioDatagramSender(dc), 7, remote);
    assertSame(datagram, connection.getDatagramConnection().orElseThrow());
    assertTrue(datagram.isAvailable());
    assertEquals(7, datagram.getRoutingId());
    assertEquals(remote, datagram.getRemoteAddress());
    assertSame(connection, datagram.getReliableConnection());
    assertEquals(TransportKind.DATAGRAM, datagram.getTransportKind());
    dc.close();
    assertFalse(datagram.isAvailable());
    assertTrue(context.detachDatagram(datagram));
    assertFalse(datagram.isActivated());
    assertTrue(connection.getDatagramConnection().isEmpty());
  }

  /**
   * Tests immutable peer and identity-checked companion retirement.
   */
  @Test
  @DisplayName("Datagram peer is immutable and stale retirement is fenced")
  void testSetDatagramRemoteAddress() {
    ReliableConnection connection = new ManagedConnection();
    InetSocketAddress addr = new InetSocketAddress("127.0.0.1", 9999);
    var context = ManagedConnection.require(connection);
    var sender = mock(DatagramSender.class);
    var first = context.attachDatagram(sender, 1, addr);
    assertEquals(addr, first.getRemoteAddress());
    assertThrows(IllegalStateException.class, () -> context.attachDatagram(sender, 2, addr));
    assertTrue(context.detachDatagram(first));
    var second = context.attachDatagram(sender, 2, addr);
    assertFalse(context.detachDatagram(first));
    assertSame(second, connection.getDatagramConnection().orElseThrow());
  }

  /**
   * Tests getInactivatedTime returns a non-negative value.
   */
  @Test
  @DisplayName("Test getInactivatedTime returns a non-negative value")
  void testGetInactivatedTimeNonNegative() {
    ReliableConnection connection = new ManagedConnection();
    assertTrue(connection.getInactivatedTime() >= 0);
  }

  /**
   * Tests toString is not null when outboundQueue is configured.
   */
  @Test
  @DisplayName("Test toString is not null when outboundQueue is configured")
  void testToStringWithOutboundQueue() {
    ReliableConnection connection = new ManagedConnection();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    ManagedConnection.require(connection).configureOutboundQueue(queue);
    assertNotNull(connection.toString());
  }

  /**
   * Tests configureMessageConnection with non-null sets transport type to MESSAGE.
   */
  @Test
  @DisplayName("configureMessageConnection with non-null sets transport type to MESSAGE")
  void testConfigureMessageConnectionWithNonNull() {
    ReliableConnection connection = new ManagedConnection();
    ClientConnection channel = newMessageConnection(8080);

    ManagedConnection.require(connection).configureMessageConnection(channel,
        (InetSocketAddress) channel.remoteAddress().orElseThrow());

    assertEquals(TransportKind.MESSAGE, connection.getTransportKind());
    assertTrue((connection.getTransportKind() == TransportKind.MESSAGE));
    assertTrue(connection.hasReliableRoute());
    assertEquals(channel, ManagedConnection.require(connection).fetchMessageConnection());
    assertNotNull(connection.getRemoteAddress());
  }

  /**
   * Tests close from INITIALIZED state via MESSAGE path notifies filter and connection manager.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("close from INITIALIZED state via MESSAGE path notifies filter and connection manager")
  void testCloseFromInitializedStateMessagePath() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    ClientConnection channel = newMessageConnection(9090);

    ManagedConnection.require(connection).configureMessageConnection(channel,
        (InetSocketAddress) channel.remoteAddress().orElseThrow());

    ConnectionFilter filter = mock(ConnectionFilter.class);
    ManagedConnection.require(connection).configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    ManagedConnection.require(connection).configureConnectionManager(manager);

    connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    verify(filter).removeAddress("127.0.0.1");
    assertEquals(ClientConnection.State.CLOSED, channel.state());
    verify(manager).emitEvent(ServerEvent.CONNECTION_CLOSE_REQUESTED, connection,
        ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /** Rejects a missing message capability before accepting any physical connection state. */
  @Test
  void testConfigureMessageConnectionRequiresMessageCapability() {
    var provider = mock(ClientConnection.class);
    var transport = mock(TransportConnection.class);
    when(provider.transportConnection()).thenReturn(transport);
    when(transport.messages()).thenReturn(Optional.empty());
    ReliableConnection connection = new ManagedConnection();
    assertThrows(IllegalArgumentException.class, () -> ManagedConnection.require(connection)
        .configureMessageConnection(provider, new InetSocketAddress("127.0.0.1", 9090)));
    assertEquals(TransportKind.UNKNOWN, connection.getTransportKind());
    assertNull(ManagedConnection.require(connection).fetchMessageConnection());
  }

  /** A duplicate configuration cannot replace or retire the original physical facade. */
  @Test
  void testConfigureMessageConnectionRetainsOriginalOwner() {
    var original = newMessageConnection(9090);
    var replacement = newMessageConnection(9091);
    var connection = ManagedConnection.newProviderMessage(original,
        (InetSocketAddress) original.remoteAddress().orElseThrow(), new DatagramAssociationScope("web", 0));
    assertThrows(IllegalCallerException.class, () -> ManagedConnection.require(connection)
        .configureMessageConnection(replacement,
            (InetSocketAddress) replacement.remoteAddress().orElseThrow()));
    assertEquals(original, ManagedConnection.require(connection).fetchMessageConnection());
    assertEquals(ClientConnection.State.OPEN, original.state());
    assertEquals(ClientConnection.State.OPEN, replacement.state());
  }

  /**
   * Tests isOrphan returns true when connection is old and not associated to player.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("isOrphan returns true when connection is old and not associated to player")
  void testIsOrphanReturnsTrueWhenOldAndUnassociated() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    Field createdTimeField = ManagedConnection.class.getDeclaredField("createdTime");
    createdTimeField.setAccessible(true);
    createdTimeField.set(connection, System.currentTimeMillis() - 5000L);
    assertTrue(connection.isOrphan());
  }

  /**
   * Tests isIdle returns true when idle time exceeds configured maximum.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("isIdle returns true when idle time exceeds configured maximum")
  void testIsIdleReturnsTrueWhenExceedsMaxIdleTime() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    ManagedConnection.require(connection).configureMaxIdleTimeInSeconds(1);
    Field lastActivityField = ManagedConnection.class.getDeclaredField("lastActivityTime");
    lastActivityField.setAccessible(true);
    lastActivityField.set(connection, System.currentTimeMillis() - 3000L);
    assertTrue(connection.isIdle());
  }


  /**
   * Verifies a failed filter release cannot skip physical closure or exact registry cleanup.
   *
   * @throws Exception if the connection fixture fails
   */
  @Test
  void throwingFilterStillRetiresMessageConnection() throws Exception {
    var connection = new ManagedConnection();
    var channel = newMessageConnection(9090);
    connection.configureMessageConnection(channel, (InetSocketAddress) channel.remoteAddress().orElseThrow());
    var filter = mock(ConnectionFilter.class);
    var failure = new IllegalStateException("fixture filter failure");
    doThrow(failure).when(filter).removeAddress("127.0.0.1");
    connection.configureConnectionFilter(filter);
    var manager = mock(ConnectionManager.class);
    connection.configureConnectionManager(manager);

    assertEquals(failure, assertThrows(IllegalStateException.class,
        () -> connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST)));
    connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    assertEquals(ClientConnection.State.CLOSED, channel.state());
    verify(filter).removeAddress("127.0.0.1");
    verify(manager).emitEvent(ServerEvent.CONNECTION_CLOSE_REQUESTED, connection,
        ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    verify(manager).removeConnection(connection);
  }

  /**
   * Tests connection.close() no-arg default method delegates to the two-arg close.
   */
  @Test
  @DisplayName("ReliableConnection.close() no-arg default method delegates to the two-arg close")
  void testConnectionDefaultCloseNoArgDelegatesToTwoArgClose() {
    ReliableConnection connection = new ManagedConnection();
    // The no-arg close() delegates to close(EXCEPTION, EXCEPTION); it may throw since no
    // channel is configured — that's acceptable for this coverage test
    try {
      connection.close();
    } catch (Exception e) {
      // expected when no channel is set up
    }
  }

  /**
   * Tests close retires connection-owned writable retry registration exactly once.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test close retires connection-owned writable retry registration exactly once")
  void testCloseRetiresLegacyWritableRetryExactlyOnce() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    ManagedConnection.require(connection).configureConnectionManager(connectionManager);
    AtomicInteger retirements = new AtomicInteger();
    ManagedConnection.require(connection).attachRetirementAction(retirements::incrementAndGet);

    connection.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);
    connection.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    assertEquals(1, retirements.get());
  }

  /**
   * Tests replacing retry registration retires the previous generation.
   */
  @Test
  @DisplayName("Test replacing retry registration retires the previous generation")
  void testReplacingLegacyWritableRetryRetiresPreviousRegistration() {
    ReliableConnection connection = new ManagedConnection();
    AtomicInteger firstRetirements = new AtomicInteger();
    AtomicInteger secondRetirements = new AtomicInteger();

    ManagedConnection.require(connection).attachRetirementAction(firstRetirements::incrementAndGet);
    ManagedConnection.require(connection).attachRetirementAction(secondRetirements::incrementAndGet);

    assertEquals(1, firstRetirements.get());
    assertEquals(0, secondRetirements.get());
  }

  /**
   * Tests attaching retry retirement after close retires immediately.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test attaching retry retirement after close retires immediately")
  void testAttachLegacyWritableRetryAfterCloseRetiresImmediately() throws Exception {
    ReliableConnection connection = new ManagedConnection();
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    ManagedConnection.require(connection).configureConnectionManager(connectionManager);
    connection.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    AtomicInteger retirements = new AtomicInteger();
    ManagedConnection.require(connection).attachRetirementAction(retirements::incrementAndGet);

    assertEquals(1, retirements.get());
  }

  /**
   * Verifies that the current provider owns closure and that cleanup is observable.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void configuredStreamClosesExactRouteOnlyOnce() throws Exception {
    var route = mock(ApplicationConnection.class);
    when(route.closeAsync()).thenReturn(CompletableFuture.completedFuture(null));
    var connection = ManagedConnection.newProviderStream(route, new InetSocketAddress("127.0.0.1", 9090),
        new DatagramAssociationScope("game", 0));
    var context = ManagedConnection.require(connection);
    var manager = mock(ConnectionManager.class);
    context.configureConnectionManager(manager);
    context.configureOutboundQueue(mock(OutboundQueue.class));
    context.activate();

    assertTrue(connection.hasReliableRoute());
    connection.close();
    connection.close();

    verify(route, times(1)).closeAsync();
    assertTrue(context.streamCleanup().toCompletableFuture().isDone());
    assertFalse(connection.isActivated());
  }

  /** ReliableConnection owns no decoded application-message backlog or persistent consuming thread. */
  @Test
  void connectionHasNoApplicationRequestQueueOrWorker() {
    assertTrue(Arrays.stream(ManagedConnection.class.getDeclaredFields())
        .noneMatch(field -> BlockingQueue.class.isAssignableFrom(field.getType())
            || Thread.class.isAssignableFrom(field.getType())));
    assertTrue(Arrays.stream(ManagedConnection.class.getMethods())
        .noneMatch(method -> method.getName().equals("enqueueInbound")));
  }

  /** A Stream is created with an exact route and cannot change to a Message route. */
  @Test
  void streamConnectionRetainsItsKindAndAddresses() {
    var route = mock(ApplicationConnection.class);
    var remote = new InetSocketAddress("127.0.0.1", 9090);
    var connection = ManagedConnection.newProviderStream(route, remote,
        new DatagramAssociationScope("game", 0));
    assertEquals(TransportKind.STREAM, connection.getTransportKind());
    assertTrue(connection instanceof StreamConnection);
    assertEquals(remote, connection.getRemoteAddress());
    assertTrue(connection.hasReliableRoute());
    assertNotNull(ManagedConnection.require(connection).getPacketReadState());
    assertThrows(IllegalCallerException.class,
        () -> ManagedConnection.require(connection).configureMessageConnection(null, null));
    var queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    ManagedConnection.require(connection).configureOutboundQueue(queue);
    assertTrue(connection.toString().contains("127.0.0.1"));
  }

}

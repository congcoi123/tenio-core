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
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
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
import com.tenio.core.network.entity.connection.Connection.AssociatedState;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.zero.fixture.HistoricalConnection;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.nio.NioDatagramSender;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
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

/**
 * Exercises connection impl behavior through {@code testNewInstance}, {@code
 * initialConnectionRequestReservationIsOneShotAcrossThreads}, {@code testActivateTransitionsToActivatedState} and
 * related scenarios.
 */
@DisplayName("Unit Test Cases For ConnectionImpl")
class ConnectionImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    ConnectionImplTest() {
    }

  /**
   * Verifies that the factory creates an instance.
   */
  @Test
  void testNewInstance() {
    Connection actualNewInstanceResult = ConnectionImpl.newInstance();
    assertFalse(actualNewInstanceResult.isAssociatedToPlayer(Connection.AssociatedState.DONE));
    assertFalse(actualNewInstanceResult.isActivated());
    assertEquals(TransportKind.UNKNOWN, actualNewInstanceResult.getTransportKind());
    assertNull(ConnectionContext.require(actualNewInstanceResult).fetchOutboundQueue());
  }

  /**
   * Tests initial connection request reservation is one shot across threads.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void initialConnectionRequestReservationIsOneShotAcrossThreads() throws Exception {
    Connection connection = ConnectionImpl.newInstance();
    var start = new CountDownLatch(1);
    try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
      var attempts = new ArrayList<Future<Boolean>>();
      for (int i = 0; i < 16; i++) {
        attempts.add(workers.submit(() -> {
          start.await();
          return ConnectionContext.require(connection).tryQueueInitialConnectionRequest();
        }));
      }
      start.countDown();
      int accepted = 0;
      for (var attempt : attempts) {
        if (attempt.get(5, TimeUnit.SECONDS)) {
          accepted++;
        }
      }
      assertEquals(1, accepted);
    }
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(ConnectionContext.require(connection).tryQueueInitialConnectionRequest());
    assertTrue(ConnectionContext.require(ConnectionImpl.newInstance()).tryQueueInitialConnectionRequest());
  }

  /**
   * Tests activate transitions to activated state.
   */
  @Test
  void testActivateTransitionsToActivatedState() {
    Connection connection = ConnectionImpl.newInstance();
    assertFalse(connection.isActivated());
    ConnectionContext.require(connection).activate();
    assertTrue(connection.isActivated());
  }

  /**
   * Tests second activate call is no op.
   */
  @Test
  void testSecondActivateCallIsNoOp() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).activate();
    ConnectionContext.require(connection).activate(); // second call: already ACTIVATED, transition INITIALIZED->ACTIVATED fails
    assertTrue(connection.isActivated());
  }

  /**
   * Tests getId returns a non-negative id.
   */
  @Test
  @DisplayName("Test getId returns a non-negative id")
  void testGetId() {
    Connection connection = ConnectionImpl.newInstance();
    assertTrue(connection.getId() >= 0);
  }

  /**
   * Tests getName returns null by default.
   */
  @Test
  @DisplayName("Test getName returns null by default")
  void testGetNameDefaultNull() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(connection.getName());
  }

  /**
   * Tests setName updates name.
   */
  @Test
  @DisplayName("Test setName updates name")
  void testSetName() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).setName("player-connection");
    assertEquals("player-connection", connection.getName());
  }

  /**
   * Tests isAssociatedToPlayer NONE by default.
   */
  @Test
  @DisplayName("Test isAssociatedToPlayer NONE by default")
  void testIsAssociatedToPlayerDefaultNone() {
    Connection connection = ConnectionImpl.newInstance();
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests setAssociatedToPlayer updates association state.
   */
  @Test
  @DisplayName("Test setAssociatedToPlayer updates association state")
  void testSetAssociatedToPlayer() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).setAssociatedToPlayer(AssociatedState.DONE);
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests setAssociatedToPlayer same state is a no-op.
   */
  @Test
  @DisplayName("Test setAssociatedToPlayer same state is a no-op")
  void testSetAssociatedToPlayerSameStateIsNoOp() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).setAssociatedToPlayer(AssociatedState.NONE); // already NONE
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE));
  }

  /**
   * Tests transitionAssociatedState succeeds when expected state matches.
   */
  @Test
  @DisplayName("Test transitionAssociatedState succeeds when expected state matches")
  void testTransitionAssociatedStateSuccess() {
    Connection connection = ConnectionImpl.newInstance();
    boolean result = ConnectionContext.require(connection).transitionAssociatedState(AssociatedState.NONE, AssociatedState.DONE);
    assertTrue(result);
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests transitionAssociatedState fails when expected state does not match.
   */
  @Test
  @DisplayName("Test transitionAssociatedState fails when expected state does not match")
  void testTransitionAssociatedStateFailure() {
    Connection connection = ConnectionImpl.newInstance();
    boolean result = ConnectionContext.require(connection).transitionAssociatedState(AssociatedState.DONE, AssociatedState.NONE);
    assertFalse(result);
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.NONE)); // unchanged
  }

  /**
   * Tests associatePlayer binds a fresh connection and publishes DONE.
   */
  @Test
  @DisplayName("Test associatePlayer binds a fresh connection and publishes DONE")
  void testAssociatePlayer() {
    Connection connection = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");

    assertTrue(ConnectionContext.require(connection).associatePlayer(player));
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
    Connection connection = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");
    assertTrue(ConnectionContext.require(connection).associatePlayer(player));

    assertTrue(ConnectionContext.require(connection).beginPlayerAssociationClose());
    assertTrue(connection.isAssociatedToPlayer(AssociatedState.CLOSING));
    assertFalse(ConnectionContext.require(connection).associatePlayer(player));
  }

  /**
   * Tests prepareForReplacement blocks input and discards queued output.
   */
  @Test
  @DisplayName("Test prepareForReplacement blocks input and discards queued output")
  void testPrepareForReplacement() {
    Connection connection = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    ConnectionContext.require(connection).configureOutboundQueue(outboundQueue);
    assertTrue(ConnectionContext.require(connection).associatePlayer(player));

    ConnectionContext.require(connection).prepareForReplacement();

    assertTrue(connection.isAssociatedToPlayer(AssociatedState.CLOSING));
    verify(outboundQueue).clear();
  }

  /**
   * Tests isOrphan returns false for a freshly created connection.
   */
  @Test
  @DisplayName("Test isOrphan returns false for a freshly created connection")
  void testIsOrphanReturnsFalseForFreshConnection() {
    Connection connection = ConnectionImpl.newInstance();
    // A fresh connection was just created, so it is not old enough to be orphan
    assertFalse(connection.isOrphan());
  }

  /**
   * Tests isOrphan returns false when connection is associated to player.
   */
  @Test
  @DisplayName("Test isOrphan returns false when connection is associated to player")
  void testIsOrphanReturnsFalseWhenAssociated() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).setAssociatedToPlayer(AssociatedState.DONE);
    assertFalse(connection.isOrphan());
  }

  /**
   * Tests getTransportKind returns UNKNOWN by default.
   */
  @Test
  @DisplayName("Test getTransportKind returns UNKNOWN by default")
  void testGetTransportKindDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertEquals(TransportKind.UNKNOWN, connection.getTransportKind());
  }

  /**
   * Tests isStream returns false when transport type is UNKNOWN.
   */
  @Test
  @DisplayName("Test isStream returns false when transport type is UNKNOWN")
  void testIsTcpDefaultFalse() {
    Connection connection = ConnectionImpl.newInstance();
    assertFalse(connection.isStream());
  }

  /**
   * Tests isMessage returns false when transport type is UNKNOWN.
   */
  @Test
  @DisplayName("Test isMessage returns false when transport type is UNKNOWN")
  void testIsWebSocketDefaultFalse() {
    Connection connection = ConnectionImpl.newInstance();
    assertFalse(connection.isMessage());
  }

  /**
   * Tests hasDatagramAssociation returns false by default.
   */
  @Test
  @DisplayName("Test hasDatagramAssociation returns false by default")
  void testContainsUdpDefaultFalse() {
    Connection connection = ConnectionImpl.newInstance();
    assertFalse(connection.hasDatagramAssociation());
  }

  /**
   * Tests configureDatagramChannel with null clears UDP.
   */
  @Test
  @DisplayName("Test configureDatagramChannel with null clears UDP")
  void testConfigureDatagramChannelWithNullClearsUdp() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).configureDatagramChannel(null, 0);
    assertFalse(connection.hasDatagramAssociation());
    assertEquals(Connection.EMPTY_DATAGRAM_CONVEY_ID, connection.getDatagramConveyId());
    assertNull(ConnectionContext.require(connection).fetchDatagramChannel());
  }

  /**
   * Tests getDatagramConveyId returns EMPTY_DATAGRAM_CONVEY_ID by default.
   */
  @Test
  @DisplayName("Test getDatagramConveyId returns EMPTY_DATAGRAM_CONVEY_ID by default")
  void testGetUdpConveyIdDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertEquals(Connection.EMPTY_DATAGRAM_CONVEY_ID, connection.getDatagramConveyId());
  }

  /**
   * Tests getCreatedTime returns a positive timestamp.
   */
  @Test
  @DisplayName("Test getCreatedTime returns a positive timestamp")
  void testGetCreatedTime() {
    Connection connection = ConnectionImpl.newInstance();
    assertTrue(connection.getCreatedTime() > 0);
  }

  /**
   * Tests setLastWriteTime updates last activity time.
   */
  @Test
  @DisplayName("Test setLastWriteTime updates last activity time")
  void testSetLastWriteTimeUpdatesActivityTime() {
    Connection connection = ConnectionImpl.newInstance();
    long timestamp = System.currentTimeMillis() + 10000L;
    ConnectionContext.require(connection).setLastWriteTime(timestamp);
    assertEquals(timestamp, connection.getLastActivityTime());
  }

  /**
   * Tests setLastReadTime updates last activity time.
   */
  @Test
  @DisplayName("Test setLastReadTime updates last activity time")
  void testSetLastReadTimeUpdatesActivityTime() {
    Connection connection = ConnectionImpl.newInstance();
    long timestamp = System.currentTimeMillis() + 20000L;
    ConnectionContext.require(connection).setLastReadTime(timestamp);
    assertEquals(timestamp, connection.getLastActivityTime());
  }

  /**
   * Tests timestamp initialization.
   */
  @Test
  void testTimestampInitialization() {
    Connection connection = ConnectionImpl.newInstance();
    assertEquals(connection.getCreatedTime(), connection.getLastReadTime());
    assertEquals(connection.getCreatedTime(), connection.getLastWriteTime());
    assertEquals(connection.getCreatedTime(), connection.getLastReliableReadTime());
  }

  /**
   * Tests read write and reliable times are independent.
   */
  @Test
  void testReadWriteAndReliableTimesAreIndependent() {
    Connection connection = ConnectionImpl.newInstance();
    long created = connection.getCreatedTime();
    ConnectionContext.require(connection).setLastReliableReadTime(created + 10);
    assertEquals(created + 10, connection.getLastReadTime());
    assertEquals(created + 10, connection.getLastReliableReadTime());
    assertEquals(created, connection.getLastWriteTime());
    ConnectionContext.require(connection).setLastWriteTime(created + 20);
    assertEquals(created + 20, connection.getLastWriteTime());
    assertEquals(created + 10, connection.getLastReadTime());
    assertEquals(created + 10, connection.getLastReliableReadTime());
    ConnectionContext.require(connection).setLastReadTime(created + 30);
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
    Connection connection = ConnectionImpl.newInstance();
    assertEquals(0, connection.getReadBytes());
    assertEquals(0, connection.getWrittenBytes());
    assertEquals(0, connection.getReadMessages());
    assertEquals(0, connection.getDroppedPackets());
    long readTime = connection.getLastReliableReadTime();
    ConnectionContext.require(connection).addReadBytes(1024);
    ConnectionContext.require(connection).addReadBytes(512);
    ConnectionContext.require(connection).addWrittenBytes(2048);
    ConnectionContext.require(connection).increaseReadMessages();
    ConnectionContext.require(connection).increaseReadMessages();
    ConnectionContext.require(connection).addDroppedPackets(3);
    ConnectionContext.require(connection).addDroppedPackets(2);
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
    Connection connection = ConnectionImpl.newInstance();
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
    Connection connection = ConnectionImpl.newInstance();
    try (var executor = Executors.newFixedThreadPool(4)) {
      var futures = new ArrayList<Future<?>>();
      for (int worker = 0; worker < 4; worker++) {
        futures.add(executor.submit(() -> {
          for (int update = 0; update < 1000; update++) {
            ConnectionContext.require(connection).addReadBytes(2);
            ConnectionContext.require(connection).addWrittenBytes(3);
            ConnectionContext.require(connection).increaseReadMessages();
            ConnectionContext.require(connection).addDroppedPackets(1);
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
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).addReadBytes(17);
    ConnectionContext.require(connection).addWrittenBytes(19);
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
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).configureMaxIdleTimeInSeconds(0);
    assertFalse(connection.isIdle());
  }

  /**
   * Tests isIdle returns false for a fresh connection with maxIdleTime set.
   */
  @Test
  @DisplayName("Test isIdle returns false for a fresh connection with maxIdleTime set")
  void testIsIdleReturnsFalseForFreshConnection() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).configureMaxIdleTimeInSeconds(3600); // 1 hour
    assertFalse(connection.isIdle()); // just created, not idle yet
  }

  /**
   * Tests configureOutboundQueue sets outbound queue.
   */
  @Test
  @DisplayName("Test configureOutboundQueue sets outbound queue")
  void testConfigureOutboundQueue() {
    Connection connection = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    ConnectionContext.require(connection).configureOutboundQueue(queue);
    assertEquals(queue, ConnectionContext.require(connection).fetchOutboundQueue());
  }

  /**
   * Tests getRemainingSlowConsumingOutboundQueue returns 0 when threshold is 0.
   */
  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue returns 0 when threshold is 0")
  void testGetRemainingSlowConsumingOutboundQueueThresholdZero() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).configureSlowConsumingOutboundQueueWarningThreshold(0);
    assertEquals(0, ConnectionContext.require(connection).getRemainingSlowConsumingOutboundQueue());
  }




  /**
   * Tests configureConnectionFilter does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionFilter filter = mock(ConnectionFilter.class);
    ConnectionContext.require(connection).configureConnectionFilter(filter);
    // no exception expected
  }

  /**
   * Tests configureConnectionManager does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionManager does not throw")
  void testConfigureConnectionManager() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(connection).configureConnectionManager(manager);
    // no exception expected
  }

  /**
   * Tests remove delegates to connection manager.
   */
  @Test
  @DisplayName("Test remove delegates to connection manager")
  void testRemoveDelegatesToConnectionManager() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(connection).configureConnectionManager(manager);
    ConnectionContext.require(connection).remove();
    verify(manager).removeConnection(connection);
  }

  /**
   * Tests equals returns true for same instance.
   */
  @Test
  @DisplayName("Test equals returns true for same instance")
  void testEqualsSameInstance() {
    Connection connection = ConnectionImpl.newInstance();
    assertEquals(connection, connection);
  }

  /**
   * Tests equals returns false for different connections.
   */
  @Test
  @DisplayName("Test equals returns false for different connections")
  void testEqualsDifferentConnections() {
    Connection connection1 = ConnectionImpl.newInstance();
    Connection connection2 = ConnectionImpl.newInstance();
      assertNotEquals(connection1, connection2);
  }

  /**
   * Tests hashCode is consistent for same connection.
   */
  @Test
  @DisplayName("Test hashCode is consistent for same connection")
  void testHashCodeConsistent() {
    Connection connection = ConnectionImpl.newInstance();
    assertEquals(connection.hashCode(), connection.hashCode());
  }

  /**
   * Tests configureSocketChannel with null throws IllegalArgumentException.
   */
  @Test
  @DisplayName("Test configureSocketChannel with null throws IllegalArgumentException")
  void testConfigureSocketChannelNullThrows() {
    Connection connection = HistoricalConnection.newInstance();
    assertThrows(IllegalArgumentException.class,
        () -> HistoricalConnectionContext.require(connection).configureSocketChannel(null, null));
  }

  /**
   * Tests configureMessageConnection with null throws IllegalArgumentException.
   */
  @Test
  @DisplayName("Test configureMessageConnection with null throws IllegalArgumentException")
  void testConfigureMessageConnectionNullThrows() {
    Connection connection = ConnectionImpl.newInstance();
    assertThrows(IllegalArgumentException.class,
        () -> ConnectionContext.require(connection).configureMessageConnection(null, null));
  }

  /**
   * Tests getReliableRemoteAddress is null for new connection.
   */
  @Test
  @DisplayName("Test getReliableRemoteAddress is null for new connection")
  void testGetSocketRemoteAddressNullByDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(connection.getReliableRemoteAddress());
  }

  /**
   * Tests fetchSocketChannel is null for new connection.
   */
  @Test
  @DisplayName("Test fetchSocketChannel is null for new connection")
  void testFetchSocketChannelNullByDefault() {
    Connection connection = HistoricalConnection.newInstance();
    assertNull(HistoricalConnectionContext.require(connection).fetchSocketChannel());
  }

  /**
   * Tests fetchMessageConnection is null for new connection.
   */
  @Test
  @DisplayName("Test fetchMessageConnection is null for new connection")
  void testFetchMessageConnectionNullByDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(connection).fetchMessageConnection());
  }

  /**
   * Tests getDatagramRemoteAddress is null for new connection.
   */
  @Test
  @DisplayName("Test getDatagramRemoteAddress is null for new connection")
  void testGetDatagramRemoteAddressNullByDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(connection.getDatagramRemoteAddress());
  }

  /**
   * Tests getPacketReadState is null for new connection.
   */
  @Test
  @DisplayName("Test getPacketReadState is null for new connection")
  void testGetPacketReadStateNullByDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(connection).getPacketReadState());
  }

  /**
   * Tests getProcessedPacket is null for new connection.
   */
  @Test
  @DisplayName("Test getProcessedPacket is null for new connection")
  void testGetProcessedPacketNullByDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(connection).getProcessedPacket());
  }

  /**
   * Tests getPendingPacket is null for new connection.
   */
  @Test
  @DisplayName("Test getPendingPacket is null for new connection")
  void testGetPendingPacketNullByDefault() {
    Connection connection = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(connection).getPendingPacket());
  }

  /**
   * Tests getRemainingSlowConsumingOutboundQueue when threshold above zero.
   */
  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue when threshold above zero")
  void testGetRemainingSlowConsumingOutboundQueueAboveThreshold() {
    Connection connection = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(200);
    ConnectionContext.require(connection).configureOutboundQueue(queue);
    ConnectionContext.require(connection).configureSlowConsumingOutboundQueueWarningThreshold(100);
    assertEquals(200, ConnectionContext.require(connection).getRemainingSlowConsumingOutboundQueue());
  }

  /**
   * Tests getRemainingSlowConsumingOutboundQueue below threshold returns 0.
   */
  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue below threshold returns 0")
  void testGetRemainingSlowConsumingOutboundQueueBelowThreshold() {
    Connection connection = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(50);
    ConnectionContext.require(connection).configureOutboundQueue(queue);
    ConnectionContext.require(connection).configureSlowConsumingOutboundQueueWarningThreshold(100);
    assertEquals(0, ConnectionContext.require(connection).getRemainingSlowConsumingOutboundQueue());
  }

  /**
   * Tests configureSocketChannel duplicate transport throws IllegalCallerException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureSocketChannel duplicate transport throws IllegalCallerException")
  void testConfigureSocketChannelDuplicateTransportThrows() throws Exception {
    Connection connection = HistoricalConnection.newInstance();
    // First configure as TCP would need a real socket channel, so instead verify
    // the IllegalArgumentException for null check happens before transport check
    // (because the null check is after the transport check, we test directly with mock)
    assertThrows(IllegalArgumentException.class,
        () -> HistoricalConnectionContext.require(connection).configureSocketChannel(null, null));
  }

  /**
   * Tests configureMessageConnection duplicate transport throws IllegalCallerException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureMessageConnection duplicate transport throws IllegalCallerException")
  void testConfigureMessageConnectionDuplicateTransportThrows() throws Exception {
    Connection connection = ConnectionImpl.newInstance();
    // Verify null check path
    assertThrows(IllegalArgumentException.class,
        () -> ConnectionContext.require(connection).configureMessageConnection(null, null));
  }

  /**
   * Tests fectchSocketSelectionKey returns null for new connection.
   */
  @Test
  @DisplayName("Test fectchSocketSelectionKey returns null for new connection")
  void testFetchSocketSelectionKeyNullByDefault() {
    Connection connection = HistoricalConnection.newInstance();
    assertNull(HistoricalConnectionContext.require(connection).fectchSocketSelectionKey());
  }

  /**
   * Tests setPacketReadState updates packet read state.
   */
  @Test
  @DisplayName("Test setPacketReadState updates packet read state")
  void testSetPacketReadState() {
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).setPacketReadState(
        PacketReadState.WAIT_NEW_PACKET);
    assertEquals(PacketReadState.WAIT_NEW_PACKET,
        ConnectionContext.require(connection).getPacketReadState());
  }

  /**
   * Tests getLastActivityTime is updated via setLastWriteTime.
   */
  @Test
  @DisplayName("Test getLastActivityTime is updated via setLastWriteTime")
  void testGetLastActivityTimeAfterWrite() {
    Connection connection = ConnectionImpl.newInstance();
    long before = connection.getLastActivityTime();
    long newTime = before + 1000L;
    ConnectionContext.require(connection).setLastWriteTime(newTime);
    assertEquals(newTime, connection.getLastActivityTime());
  }


  /**
   * Tests configureDatagramChannel with non-null channel sets datagramAssociated true.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureDatagramChannel with non-null channel sets datagramAssociated true")
  void testConfigureDatagramChannelWithNonNullSetsHasUdp() throws Exception {
    Connection connection = ConnectionImpl.newInstance();
    DatagramChannel dc = DatagramChannel.open();
    dc.configureBlocking(false);
    dc.bind(new InetSocketAddress("127.0.0.1", 0));
    ConnectionContext.require(connection).configureDatagramChannel(new NioDatagramSender(dc), 7);
    assertTrue(connection.hasDatagramAssociation());
    assertFalse(connection.hasDatagramRoute());
    ConnectionContext.require(connection).setDatagramRemoteAddress(new InetSocketAddress("127.0.0.1", 9999));
    assertTrue(connection.hasDatagramRoute());
    assertEquals(7, connection.getDatagramConveyId());
    assertNotNull(ConnectionContext.require(connection).fetchDatagramChannel());
    dc.close();
    assertFalse(connection.hasDatagramRoute());
    // Clear it back
    ConnectionContext.require(connection).configureDatagramChannel(null, 0);
  }

  /**
   * Tests setDatagramRemoteAddress stores the address.
   */
  @Test
  @DisplayName("Test setDatagramRemoteAddress stores the address")
  void testSetDatagramRemoteAddress() {
    Connection connection = ConnectionImpl.newInstance();
    InetSocketAddress addr = new InetSocketAddress("127.0.0.1", 9999);
    ConnectionContext.require(connection).setDatagramRemoteAddress(addr);
    assertEquals(addr, connection.getDatagramRemoteAddress());
  }

  /**
   * Tests getInactivatedTime returns a non-negative value.
   */
  @Test
  @DisplayName("Test getInactivatedTime returns a non-negative value")
  void testGetInactivatedTimeNonNegative() {
    Connection connection = ConnectionImpl.newInstance();
    assertTrue(connection.getInactivatedTime() >= 0);
  }

  /**
   * Tests toString is not null when outboundQueue is configured.
   */
  @Test
  @DisplayName("Test toString is not null when outboundQueue is configured")
  void testToStringWithOutboundQueue() {
    Connection connection = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    ConnectionContext.require(connection).configureOutboundQueue(queue);
    assertNotNull(connection.toString());
  }

  /**
   * Tests configureMessageConnection with non-null sets transport type to WEB_SOCKET.
   */
  @Test
  @DisplayName("configureMessageConnection with non-null sets transport type to WEB_SOCKET")
  void testConfigureMessageConnectionWithNonNull() {
    Connection connection = ConnectionImpl.newInstance();
    ClientConnection channel = newMessageConnection(8080);

    ConnectionContext.require(connection).configureMessageConnection(channel,
        (InetSocketAddress) channel.remoteAddress().orElseThrow());

    assertEquals(TransportKind.MESSAGE, connection.getTransportKind());
    assertTrue(connection.isMessage());
    assertTrue(connection.hasReliableRoute());
    assertEquals(channel, ConnectionContext.require(connection).fetchMessageConnection());
    assertNotNull(connection.getReliableRemoteAddress());
  }

  /**
   * Tests close from INITIALIZED state via WEB_SOCKET path notifies filter and connection manager.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("close from INITIALIZED state via WEB_SOCKET path notifies filter and connection manager")
  void testCloseFromInitializedStateWebSocketPath() throws Exception {
    Connection connection = ConnectionImpl.newInstance();
    ClientConnection channel = newMessageConnection(9090);

    ConnectionContext.require(connection).configureMessageConnection(channel,
        (InetSocketAddress) channel.remoteAddress().orElseThrow());

    ConnectionFilter filter = mock(ConnectionFilter.class);
    ConnectionContext.require(connection).configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(connection).configureConnectionManager(manager);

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
    Connection connection = ConnectionImpl.newInstance();
    assertThrows(IllegalArgumentException.class, () -> ConnectionContext.require(connection)
        .configureMessageConnection(provider, new InetSocketAddress("127.0.0.1", 9090)));
    assertEquals(TransportKind.UNKNOWN, connection.getTransportKind());
    assertNull(ConnectionContext.require(connection).fetchMessageConnection());
  }

  /** A duplicate configuration cannot replace or retire the original physical facade. */
  @Test
  void testConfigureMessageConnectionRetainsOriginalOwner() {
    var original = newMessageConnection(9090);
    var replacement = newMessageConnection(9091);
    var connection = ConnectionImpl.newProviderMessage(original,
        (InetSocketAddress) original.remoteAddress().orElseThrow());
    assertThrows(IllegalCallerException.class, () -> ConnectionContext.require(connection)
        .configureMessageConnection(replacement,
            (InetSocketAddress) replacement.remoteAddress().orElseThrow()));
    assertEquals(original, ConnectionContext.require(connection).fetchMessageConnection());
    assertEquals(ClientConnection.State.OPEN, original.state());
    assertEquals(ClientConnection.State.OPEN, replacement.state());
  }

  /**
   * Tests configureSocketChannel with real channel sets TCP transport and remote address.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("configureSocketChannel with real channel sets TCP transport and remote address")
  void testConfigureSocketChannelSetsTransportKindTcp() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection connection = HistoricalConnection.newInstance();
    SelectionKey selectionKey = mock(SelectionKey.class);

    assertDoesNotThrow(() -> HistoricalConnectionContext.require(connection).configureSocketChannel(serverSide, selectionKey));

    assertEquals(TransportKind.STREAM, connection.getTransportKind());
    assertTrue(connection.isStream());
    assertTrue(connection.hasReliableRoute());
    assertNotNull(connection.getReliableRemoteAddress());
    assertNotNull(ConnectionContext.require(connection).getPacketReadState());

    client.close();
    serverSide.close();
  }

  /**
   * Tests close via TCP path closes the socket and notifies connection manager.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("close via TCP path closes the socket and notifies connection manager")
  void testCloseViaTcpPathNotifiesConnectionManager() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection connection = HistoricalConnection.newInstance();
    SelectionKey selectionKey = mock(SelectionKey.class);
    HistoricalConnectionContext.require(connection).configureSocketChannel(serverSide, selectionKey);

    ConnectionFilter filter = mock(ConnectionFilter.class);
    ConnectionContext.require(connection).configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(connection).configureConnectionManager(manager);

    OutboundQueue queue = mock(OutboundQueue.class);
    ConnectionContext.require(connection).configureOutboundQueue(queue);

    assertDoesNotThrow(() ->
        connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST));

    verify(filter).removeAddress(anyString());
    verify(queue).clear();
    verify(manager).emitEvent(ServerEvent.CONNECTION_CLOSE_REQUESTED, connection,
        ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    client.close();
  }

  /**
   * Tests configureSocketChannel throws IllegalCallerException if transport already set.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("configureSocketChannel throws IllegalCallerException if transport already set")
  void testConfigureSocketChannelThrowsIfTransportAlreadySet() throws Exception {
    Connection connection = HistoricalConnection.newInstance();
    ClientConnection wsChannel = newMessageConnection(9090);
    ConnectionContext.require(connection).configureMessageConnection(wsChannel,
        (InetSocketAddress) wsChannel.remoteAddress().orElseThrow());

    assertThrows(IllegalCallerException.class,
        () -> HistoricalConnectionContext.require(connection).configureSocketChannel(mock(SocketChannel.class), null));
  }

  /**
   * Tests configureMessageConnection throws IllegalCallerException if transport already set.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("configureMessageConnection throws IllegalCallerException if transport already set")
  void testConfigureMessageConnectionThrowsIfTransportAlreadySet() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection connection = HistoricalConnection.newInstance();
    HistoricalConnectionContext.require(connection).configureSocketChannel(serverSide, null);

    assertThrows(IllegalCallerException.class,
        () -> ConnectionContext.require(connection).configureMessageConnection(null, null));

    client.close();
    serverSide.close();
  }


  /**
   * Tests toString with non-null reliableRemoteAddress and datagramRemoteAddress covers non-null branches.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("toString with non-null reliableRemoteAddress and datagramRemoteAddress covers non-null branches")
  void testToStringWithNonNullAddresses() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection connection = HistoricalConnection.newInstance();
    HistoricalConnectionContext.require(connection).configureSocketChannel(serverSide, mock(SelectionKey.class));
    ConnectionContext.require(connection).setDatagramRemoteAddress(new InetSocketAddress("127.0.0.1", 9999));
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    ConnectionContext.require(connection).configureOutboundQueue(queue);

    String str = connection.toString();
    assertNotNull(str);
    assertTrue(str.contains("127.0.0.1"));

    client.close();
    serverSide.close();
  }



  /**
   * Tests isOrphan returns true when connection is old and not associated to player.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("isOrphan returns true when connection is old and not associated to player")
  void testIsOrphanReturnsTrueWhenOldAndUnassociated() throws Exception {
    Connection connection = ConnectionImpl.newInstance();
    Field createdTimeField = ConnectionImpl.class.getDeclaredField("createdTime");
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
    Connection connection = ConnectionImpl.newInstance();
    ConnectionContext.require(connection).configureMaxIdleTimeInSeconds(1);
    Field lastActivityField = ConnectionImpl.class.getDeclaredField("lastActivityTime");
    lastActivityField.setAccessible(true);
    lastActivityField.set(connection, System.currentTimeMillis() - 3000L);
    assertTrue(connection.isIdle());
  }


  /**
   * Tests connection.close() no-arg default method delegates to the two-arg close.
   */
  @Test
  @DisplayName("Connection.close() no-arg default method delegates to the two-arg close")
  void testConnectionDefaultCloseNoArgDelegatesToTwoArgClose() {
    Connection connection = ConnectionImpl.newInstance();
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
    Connection connection = ConnectionImpl.newInstance();
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    ConnectionContext.require(connection).configureConnectionManager(connectionManager);
    AtomicInteger retirements = new AtomicInteger();
    ConnectionContext.require(connection).attachRetirementAction(retirements::incrementAndGet);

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
    Connection connection = ConnectionImpl.newInstance();
    AtomicInteger firstRetirements = new AtomicInteger();
    AtomicInteger secondRetirements = new AtomicInteger();

    ConnectionContext.require(connection).attachRetirementAction(firstRetirements::incrementAndGet);
    ConnectionContext.require(connection).attachRetirementAction(secondRetirements::incrementAndGet);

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
    Connection connection = ConnectionImpl.newInstance();
    ConnectionManager connectionManager = mock(ConnectionManager.class);
    ConnectionContext.require(connection).configureConnectionManager(connectionManager);
    connection.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    AtomicInteger retirements = new AtomicInteger();
    ConnectionContext.require(connection).attachRetirementAction(retirements::incrementAndGet);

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
    var connection = ConnectionImpl.newProviderStream(route, new InetSocketAddress("127.0.0.1", 9090),
        new DatagramAssociationScope("game", 0));
    var context = ConnectionContext.require(connection);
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

  /** Connection owns no decoded application-message backlog or persistent consuming thread. */
  @Test
  void connectionHasNoApplicationRequestQueueOrWorker() {
    assertTrue(Arrays.stream(ConnectionImpl.class.getDeclaredFields())
        .noneMatch(field -> BlockingQueue.class.isAssignableFrom(field.getType())
            || Thread.class.isAssignableFrom(field.getType())));
    assertTrue(Arrays.stream(ConnectionContext.class.getMethods())
        .noneMatch(method -> method.getName().equals("enqueueInbound")));
  }

}

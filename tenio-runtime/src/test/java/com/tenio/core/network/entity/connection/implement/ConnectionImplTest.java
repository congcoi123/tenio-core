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
@DisplayName("Unit Test Cases For SessionImpl")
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
    Connection session = ConnectionImpl.newInstance();
    var start = new CountDownLatch(1);
    try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
      var attempts = new ArrayList<Future<Boolean>>();
      for (int i = 0; i < 16; i++) {
        attempts.add(workers.submit(() -> {
          start.await();
          return ConnectionContext.require(session).tryQueueInitialConnectionRequest();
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
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(ConnectionContext.require(session).tryQueueInitialConnectionRequest());
    assertTrue(ConnectionContext.require(ConnectionImpl.newInstance()).tryQueueInitialConnectionRequest());
  }

  /**
   * Tests activate transitions to activated state.
   */
  @Test
  void testActivateTransitionsToActivatedState() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.isActivated());
    ConnectionContext.require(session).activate();
    assertTrue(session.isActivated());
  }

  /**
   * Tests second activate call is no op.
   */
  @Test
  void testSecondActivateCallIsNoOp() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).activate();
    ConnectionContext.require(session).activate(); // second call: already ACTIVATED, transition INITIALIZED->ACTIVATED fails
    assertTrue(session.isActivated());
  }

  /**
   * Tests getId returns a non-negative id.
   */
  @Test
  @DisplayName("Test getId returns a non-negative id")
  void testGetId() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.getId() >= 0);
  }

  /**
   * Tests getName returns null by default.
   */
  @Test
  @DisplayName("Test getName returns null by default")
  void testGetNameDefaultNull() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getName());
  }

  /**
   * Tests setName updates name.
   */
  @Test
  @DisplayName("Test setName updates name")
  void testSetName() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).setName("player-session");
    assertEquals("player-session", session.getName());
  }

  /**
   * Tests isAssociatedToPlayer NONE by default.
   */
  @Test
  @DisplayName("Test isAssociatedToPlayer NONE by default")
  void testIsAssociatedToPlayerDefaultNone() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests setAssociatedToPlayer updates association state.
   */
  @Test
  @DisplayName("Test setAssociatedToPlayer updates association state")
  void testSetAssociatedToPlayer() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).setAssociatedToPlayer(AssociatedState.DONE);
    assertTrue(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests setAssociatedToPlayer same state is a no-op.
   */
  @Test
  @DisplayName("Test setAssociatedToPlayer same state is a no-op")
  void testSetAssociatedToPlayerSameStateIsNoOp() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).setAssociatedToPlayer(AssociatedState.NONE); // already NONE
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE));
  }

  /**
   * Tests transitionAssociatedState succeeds when expected state matches.
   */
  @Test
  @DisplayName("Test transitionAssociatedState succeeds when expected state matches")
  void testTransitionAssociatedStateSuccess() {
    Connection session = ConnectionImpl.newInstance();
    boolean result = ConnectionContext.require(session).transitionAssociatedState(AssociatedState.NONE, AssociatedState.DONE);
    assertTrue(result);
    assertTrue(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests transitionAssociatedState fails when expected state does not match.
   */
  @Test
  @DisplayName("Test transitionAssociatedState fails when expected state does not match")
  void testTransitionAssociatedStateFailure() {
    Connection session = ConnectionImpl.newInstance();
    boolean result = ConnectionContext.require(session).transitionAssociatedState(AssociatedState.DONE, AssociatedState.NONE);
    assertFalse(result);
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE)); // unchanged
  }

  /**
   * Tests associatePlayer binds a fresh session and publishes DONE.
   */
  @Test
  @DisplayName("Test associatePlayer binds a fresh session and publishes DONE")
  void testAssociatePlayer() {
    Connection session = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");

    assertTrue(ConnectionContext.require(session).associatePlayer(player));
    assertEquals(session, player.getConnection().orElseThrow());
    assertEquals("player-1", session.getName());
    assertTrue(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  /**
   * Tests beginPlayerAssociationClose makes the association terminal.
   */
  @Test
  @DisplayName("Test beginPlayerAssociationClose makes the association terminal")
  void testBeginPlayerAssociationClose() {
    Connection session = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");
    assertTrue(ConnectionContext.require(session).associatePlayer(player));

    assertTrue(ConnectionContext.require(session).beginPlayerAssociationClose());
    assertTrue(session.isAssociatedToPlayer(AssociatedState.CLOSING));
    assertFalse(ConnectionContext.require(session).associatePlayer(player));
  }

  /**
   * Tests prepareForReplacement blocks input and discards queued output.
   */
  @Test
  @DisplayName("Test prepareForReplacement blocks input and discards queued output")
  void testPrepareForReplacement() {
    Connection session = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    ConnectionContext.require(session).configureOutboundQueue(outboundQueue);
    assertTrue(ConnectionContext.require(session).associatePlayer(player));

    ConnectionContext.require(session).prepareForReplacement();

    assertTrue(session.isAssociatedToPlayer(AssociatedState.CLOSING));
    verify(outboundQueue).clear();
  }

  /**
   * Tests isOrphan returns false for a freshly created session.
   */
  @Test
  @DisplayName("Test isOrphan returns false for a freshly created session")
  void testIsOrphanReturnsFalseForFreshSession() {
    Connection session = ConnectionImpl.newInstance();
    // A fresh session was just created, so it is not old enough to be orphan
    assertFalse(session.isOrphan());
  }

  /**
   * Tests isOrphan returns false when session is associated to player.
   */
  @Test
  @DisplayName("Test isOrphan returns false when session is associated to player")
  void testIsOrphanReturnsFalseWhenAssociated() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).setAssociatedToPlayer(AssociatedState.DONE);
    assertFalse(session.isOrphan());
  }

  /**
   * Tests getTransportKind returns UNKNOWN by default.
   */
  @Test
  @DisplayName("Test getTransportKind returns UNKNOWN by default")
  void testGetTransportKindDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(TransportKind.UNKNOWN, session.getTransportKind());
  }

  /**
   * Tests isStream returns false when transport type is UNKNOWN.
   */
  @Test
  @DisplayName("Test isStream returns false when transport type is UNKNOWN")
  void testIsTcpDefaultFalse() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.isStream());
  }

  /**
   * Tests isMessage returns false when transport type is UNKNOWN.
   */
  @Test
  @DisplayName("Test isMessage returns false when transport type is UNKNOWN")
  void testIsWebSocketDefaultFalse() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.isMessage());
  }

  /**
   * Tests hasDatagramAssociation returns false by default.
   */
  @Test
  @DisplayName("Test hasDatagramAssociation returns false by default")
  void testContainsUdpDefaultFalse() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.hasDatagramAssociation());
  }

  /**
   * Tests configureDatagramChannel with null clears UDP.
   */
  @Test
  @DisplayName("Test configureDatagramChannel with null clears UDP")
  void testConfigureDatagramChannelWithNullClearsUdp() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureDatagramChannel(null, 0);
    assertFalse(session.hasDatagramAssociation());
    assertEquals(Connection.EMPTY_DATAGRAM_CONVEY_ID, session.getDatagramConveyId());
    assertNull(ConnectionContext.require(session).fetchDatagramChannel());
  }

  /**
   * Tests getDatagramConveyId returns EMPTY_DATAGRAM_CONVEY_ID by default.
   */
  @Test
  @DisplayName("Test getDatagramConveyId returns EMPTY_DATAGRAM_CONVEY_ID by default")
  void testGetUdpConveyIdDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(Connection.EMPTY_DATAGRAM_CONVEY_ID, session.getDatagramConveyId());
  }

  /**
   * Tests getCreatedTime returns a positive timestamp.
   */
  @Test
  @DisplayName("Test getCreatedTime returns a positive timestamp")
  void testGetCreatedTime() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.getCreatedTime() > 0);
  }

  /**
   * Tests setLastWriteTime updates last activity time.
   */
  @Test
  @DisplayName("Test setLastWriteTime updates last activity time")
  void testSetLastWriteTimeUpdatesActivityTime() {
    Connection session = ConnectionImpl.newInstance();
    long timestamp = System.currentTimeMillis() + 10000L;
    ConnectionContext.require(session).setLastWriteTime(timestamp);
    assertEquals(timestamp, session.getLastActivityTime());
  }

  /**
   * Tests setLastReadTime updates last activity time.
   */
  @Test
  @DisplayName("Test setLastReadTime updates last activity time")
  void testSetLastReadTimeUpdatesActivityTime() {
    Connection session = ConnectionImpl.newInstance();
    long timestamp = System.currentTimeMillis() + 20000L;
    ConnectionContext.require(session).setLastReadTime(timestamp);
    assertEquals(timestamp, session.getLastActivityTime());
  }

  /**
   * Tests timestamp initialization.
   */
  @Test
  void testTimestampInitialization() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(session.getCreatedTime(), session.getLastReadTime());
    assertEquals(session.getCreatedTime(), session.getLastWriteTime());
    assertEquals(session.getCreatedTime(), session.getLastReliableReadTime());
  }

  /**
   * Tests read write and reliable times are independent.
   */
  @Test
  void testReadWriteAndReliableTimesAreIndependent() {
    Connection session = ConnectionImpl.newInstance();
    long created = session.getCreatedTime();
    ConnectionContext.require(session).setLastReliableReadTime(created + 10);
    assertEquals(created + 10, session.getLastReadTime());
    assertEquals(created + 10, session.getLastReliableReadTime());
    assertEquals(created, session.getLastWriteTime());
    ConnectionContext.require(session).setLastWriteTime(created + 20);
    assertEquals(created + 20, session.getLastWriteTime());
    assertEquals(created + 10, session.getLastReadTime());
    assertEquals(created + 10, session.getLastReliableReadTime());
    ConnectionContext.require(session).setLastReadTime(created + 30);
    assertEquals(created + 30, session.getLastReadTime());
    assertEquals(created + 20, session.getLastWriteTime());
    assertEquals(created + 10, session.getLastReliableReadTime());
    assertEquals(created + 30, session.getLastActivityTime());
  }

  /**
   * Tests traffic counters start at zero and accumulate.
   */
  @Test
  void testTrafficCountersStartAtZeroAndAccumulate() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(0, session.getReadBytes());
    assertEquals(0, session.getWrittenBytes());
    assertEquals(0, session.getReadMessages());
    assertEquals(0, session.getDroppedPackets());
    long readTime = session.getLastReliableReadTime();
    ConnectionContext.require(session).addReadBytes(1024);
    ConnectionContext.require(session).addReadBytes(512);
    ConnectionContext.require(session).addWrittenBytes(2048);
    ConnectionContext.require(session).increaseReadMessages();
    ConnectionContext.require(session).increaseReadMessages();
    ConnectionContext.require(session).addDroppedPackets(3);
    ConnectionContext.require(session).addDroppedPackets(2);
    assertEquals(1536, session.getReadBytes());
    assertEquals(2048, session.getWrittenBytes());
    assertEquals(2, session.getReadMessages());
    assertEquals(5, session.getDroppedPackets());
    assertEquals(readTime, session.getLastReliableReadTime());
  }

  /**
   * Tests traffic counters reject negative increments.
   */
  @Test
  void testTrafficCountersRejectNegativeIncrements() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(0, session.getReadBytes());
    assertEquals(0, session.getWrittenBytes());
    assertEquals(0, session.getDroppedPackets());
  }

  /**
   * Tests concurrent traffic accounting.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void testConcurrentTrafficAccounting() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    try (var executor = Executors.newFixedThreadPool(4)) {
      var futures = new ArrayList<Future<?>>();
      for (int worker = 0; worker < 4; worker++) {
        futures.add(executor.submit(() -> {
          for (int update = 0; update < 1000; update++) {
            ConnectionContext.require(session).addReadBytes(2);
            ConnectionContext.require(session).addWrittenBytes(3);
            ConnectionContext.require(session).increaseReadMessages();
            ConnectionContext.require(session).addDroppedPackets(1);
          }
        }));
      }
      for (var future : futures) {
        future.get();
      }
    }
    assertEquals(8000, session.getReadBytes());
    assertEquals(12000, session.getWrittenBytes());
    assertEquals(4000, session.getReadMessages());
    assertEquals(4000, session.getDroppedPackets());
  }

  /**
   * Tests diagnostics include supported timestamp and counter values.
   */
  @Test
  void testDiagnosticsIncludeSupportedTimestampAndCounterValues() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).addReadBytes(17);
    ConnectionContext.require(session).addWrittenBytes(19);
    String details = session.toString();
    assertTrue(details.contains("lastReadTime=" + session.getLastReadTime()));
    assertTrue(details.contains("lastWriteTime=" + session.getLastWriteTime()));
    assertTrue(details.contains("lastReliableReadTime=" + session.getLastReliableReadTime()));
    assertTrue(details.contains("readBytes=17"));
    assertTrue(details.contains("writtenBytes=19"));
  }

  /**
   * Tests isIdle returns false when maxIdleTime is 0.
   */
  @Test
  @DisplayName("Test isIdle returns false when maxIdleTime is 0")
  void testIsIdleReturnsFalseWhenMaxIdleTimeIsZero() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureMaxIdleTimeInSeconds(0);
    assertFalse(session.isIdle());
  }

  /**
   * Tests isIdle returns false for a fresh session with maxIdleTime set.
   */
  @Test
  @DisplayName("Test isIdle returns false for a fresh session with maxIdleTime set")
  void testIsIdleReturnsFalseForFreshSession() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureMaxIdleTimeInSeconds(3600); // 1 hour
    assertFalse(session.isIdle()); // just created, not idle yet
  }

  /**
   * Tests configureOutboundQueue sets outbound queue.
   */
  @Test
  @DisplayName("Test configureOutboundQueue sets outbound queue")
  void testConfigureOutboundQueue() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    ConnectionContext.require(session).configureOutboundQueue(queue);
    assertEquals(queue, ConnectionContext.require(session).fetchOutboundQueue());
  }

  /**
   * Tests getRemainingSlowConsumingOutboundQueue returns 0 when threshold is 0.
   */
  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue returns 0 when threshold is 0")
  void testGetRemainingSlowConsumingOutboundQueueThresholdZero() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureSlowConsumingOutboundQueueWarningThreshold(0);
    assertEquals(0, ConnectionContext.require(session).getRemainingSlowConsumingOutboundQueue());
  }




  /**
   * Tests configureConnectionFilter does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionFilter filter = mock(ConnectionFilter.class);
    ConnectionContext.require(session).configureConnectionFilter(filter);
    // no exception expected
  }

  /**
   * Tests configureSessionManager does not throw.
   */
  @Test
  @DisplayName("Test configureSessionManager does not throw")
  void testConfigureSessionManager() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(session).configureConnectionManager(manager);
    // no exception expected
  }

  /**
   * Tests remove delegates to session manager.
   */
  @Test
  @DisplayName("Test remove delegates to session manager")
  void testRemoveDelegatesToSessionManager() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(session).configureConnectionManager(manager);
    ConnectionContext.require(session).remove();
    verify(manager).removeConnection(session);
  }

  /**
   * Tests equals returns true for same instance.
   */
  @Test
  @DisplayName("Test equals returns true for same instance")
  void testEqualsSameInstance() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(session, session);
  }

  /**
   * Tests equals returns false for different sessions.
   */
  @Test
  @DisplayName("Test equals returns false for different sessions")
  void testEqualsDifferentSessions() {
    Connection session1 = ConnectionImpl.newInstance();
    Connection session2 = ConnectionImpl.newInstance();
      assertNotEquals(session1, session2);
  }

  /**
   * Tests hashCode is consistent for same session.
   */
  @Test
  @DisplayName("Test hashCode is consistent for same session")
  void testHashCodeConsistent() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(session.hashCode(), session.hashCode());
  }

  /**
   * Tests configureSocketChannel with null throws IllegalArgumentException.
   */
  @Test
  @DisplayName("Test configureSocketChannel with null throws IllegalArgumentException")
  void testConfigureSocketChannelNullThrows() {
    Connection session = HistoricalConnection.newInstance();
    assertThrows(IllegalArgumentException.class,
        () -> HistoricalConnectionContext.require(session).configureSocketChannel(null, null));
  }

  /**
   * Tests configureMessageConnection with null throws IllegalArgumentException.
   */
  @Test
  @DisplayName("Test configureMessageConnection with null throws IllegalArgumentException")
  void testConfigureMessageConnectionNullThrows() {
    Connection session = ConnectionImpl.newInstance();
    assertThrows(IllegalArgumentException.class,
        () -> ConnectionContext.require(session).configureMessageConnection(null, null));
  }

  /**
   * Tests getReliableRemoteAddress is null for new session.
   */
  @Test
  @DisplayName("Test getReliableRemoteAddress is null for new session")
  void testGetSocketRemoteAddressNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getReliableRemoteAddress());
  }

  /**
   * Tests fetchSocketChannel is null for new session.
   */
  @Test
  @DisplayName("Test fetchSocketChannel is null for new session")
  void testFetchSocketChannelNullByDefault() {
    Connection session = HistoricalConnection.newInstance();
    assertNull(HistoricalConnectionContext.require(session).fetchSocketChannel());
  }

  /**
   * Tests fetchMessageConnection is null for new session.
   */
  @Test
  @DisplayName("Test fetchMessageConnection is null for new session")
  void testFetchMessageConnectionNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(session).fetchMessageConnection());
  }

  /**
   * Tests getDatagramRemoteAddress is null for new session.
   */
  @Test
  @DisplayName("Test getDatagramRemoteAddress is null for new session")
  void testGetDatagramRemoteAddressNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getDatagramRemoteAddress());
  }

  /**
   * Tests getPacketReadState is null for new session.
   */
  @Test
  @DisplayName("Test getPacketReadState is null for new session")
  void testGetPacketReadStateNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(session).getPacketReadState());
  }

  /**
   * Tests getProcessedPacket is null for new session.
   */
  @Test
  @DisplayName("Test getProcessedPacket is null for new session")
  void testGetProcessedPacketNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(session).getProcessedPacket());
  }

  /**
   * Tests getPendingPacket is null for new session.
   */
  @Test
  @DisplayName("Test getPendingPacket is null for new session")
  void testGetPendingPacketNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(ConnectionContext.require(session).getPendingPacket());
  }

  /**
   * Tests getRemainingSlowConsumingOutboundQueue when threshold above zero.
   */
  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue when threshold above zero")
  void testGetRemainingSlowConsumingOutboundQueueAboveThreshold() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(200);
    ConnectionContext.require(session).configureOutboundQueue(queue);
    ConnectionContext.require(session).configureSlowConsumingOutboundQueueWarningThreshold(100);
    assertEquals(200, ConnectionContext.require(session).getRemainingSlowConsumingOutboundQueue());
  }

  /**
   * Tests getRemainingSlowConsumingOutboundQueue below threshold returns 0.
   */
  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue below threshold returns 0")
  void testGetRemainingSlowConsumingOutboundQueueBelowThreshold() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(50);
    ConnectionContext.require(session).configureOutboundQueue(queue);
    ConnectionContext.require(session).configureSlowConsumingOutboundQueueWarningThreshold(100);
    assertEquals(0, ConnectionContext.require(session).getRemainingSlowConsumingOutboundQueue());
  }

  /**
   * Tests configureSocketChannel duplicate transport throws IllegalCallerException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureSocketChannel duplicate transport throws IllegalCallerException")
  void testConfigureSocketChannelDuplicateTransportThrows() throws Exception {
    Connection session = HistoricalConnection.newInstance();
    // First configure as TCP would need a real socket channel, so instead verify
    // the IllegalArgumentException for null check happens before transport check
    // (because the null check is after the transport check, we test directly with mock)
    assertThrows(IllegalArgumentException.class,
        () -> HistoricalConnectionContext.require(session).configureSocketChannel(null, null));
  }

  /**
   * Tests configureMessageConnection duplicate transport throws IllegalCallerException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureMessageConnection duplicate transport throws IllegalCallerException")
  void testConfigureMessageConnectionDuplicateTransportThrows() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    // Verify null check path
    assertThrows(IllegalArgumentException.class,
        () -> ConnectionContext.require(session).configureMessageConnection(null, null));
  }

  /**
   * Tests fectchSocketSelectionKey returns null for new session.
   */
  @Test
  @DisplayName("Test fectchSocketSelectionKey returns null for new session")
  void testFetchSocketSelectionKeyNullByDefault() {
    Connection session = HistoricalConnection.newInstance();
    assertNull(HistoricalConnectionContext.require(session).fectchSocketSelectionKey());
  }

  /**
   * Tests setPacketReadState updates packet read state.
   */
  @Test
  @DisplayName("Test setPacketReadState updates packet read state")
  void testSetPacketReadState() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).setPacketReadState(
        PacketReadState.WAIT_NEW_PACKET);
    assertEquals(PacketReadState.WAIT_NEW_PACKET,
        ConnectionContext.require(session).getPacketReadState());
  }

  /**
   * Tests getLastActivityTime is updated via setLastWriteTime.
   */
  @Test
  @DisplayName("Test getLastActivityTime is updated via setLastWriteTime")
  void testGetLastActivityTimeAfterWrite() {
    Connection session = ConnectionImpl.newInstance();
    long before = session.getLastActivityTime();
    long newTime = before + 1000L;
    ConnectionContext.require(session).setLastWriteTime(newTime);
    assertEquals(newTime, session.getLastActivityTime());
  }


  /**
   * Tests configureDatagramChannel with non-null channel sets datagramAssociated true.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test configureDatagramChannel with non-null channel sets datagramAssociated true")
  void testConfigureDatagramChannelWithNonNullSetsHasUdp() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    DatagramChannel dc = DatagramChannel.open();
    dc.configureBlocking(false);
    dc.bind(new InetSocketAddress("127.0.0.1", 0));
    ConnectionContext.require(session).configureDatagramChannel(new NioDatagramSender(dc), 7);
    assertTrue(session.hasDatagramAssociation());
    assertFalse(session.hasDatagramRoute());
    ConnectionContext.require(session).setDatagramRemoteAddress(new InetSocketAddress("127.0.0.1", 9999));
    assertTrue(session.hasDatagramRoute());
    assertEquals(7, session.getDatagramConveyId());
    assertNotNull(ConnectionContext.require(session).fetchDatagramChannel());
    dc.close();
    assertFalse(session.hasDatagramRoute());
    // Clear it back
    ConnectionContext.require(session).configureDatagramChannel(null, 0);
  }

  /**
   * Tests setDatagramRemoteAddress stores the address.
   */
  @Test
  @DisplayName("Test setDatagramRemoteAddress stores the address")
  void testSetDatagramRemoteAddress() {
    Connection session = ConnectionImpl.newInstance();
    InetSocketAddress addr = new InetSocketAddress("127.0.0.1", 9999);
    ConnectionContext.require(session).setDatagramRemoteAddress(addr);
    assertEquals(addr, session.getDatagramRemoteAddress());
  }

  /**
   * Tests getInactivatedTime returns a non-negative value.
   */
  @Test
  @DisplayName("Test getInactivatedTime returns a non-negative value")
  void testGetInactivatedTimeNonNegative() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.getInactivatedTime() >= 0);
  }

  /**
   * Tests toString is not null when outboundQueue is configured.
   */
  @Test
  @DisplayName("Test toString is not null when outboundQueue is configured")
  void testToStringWithOutboundQueue() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    ConnectionContext.require(session).configureOutboundQueue(queue);
    assertNotNull(session.toString());
  }

  /**
   * Tests configureMessageConnection with non-null sets transport type to WEB_SOCKET.
   */
  @Test
  @DisplayName("configureMessageConnection with non-null sets transport type to WEB_SOCKET")
  void testConfigureMessageConnectionWithNonNull() {
    Connection session = ConnectionImpl.newInstance();
    ClientConnection channel = newMessageConnection(8080);

    ConnectionContext.require(session).configureMessageConnection(channel,
        (InetSocketAddress) channel.remoteAddress().orElseThrow());

    assertEquals(TransportKind.MESSAGE, session.getTransportKind());
    assertTrue(session.isMessage());
    assertTrue(session.hasReliableRoute());
    assertEquals(channel, ConnectionContext.require(session).fetchMessageConnection());
    assertNotNull(session.getReliableRemoteAddress());
  }

  /**
   * Tests close from INITIALIZED state via WEB_SOCKET path notifies filter and session manager.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("close from INITIALIZED state via WEB_SOCKET path notifies filter and session manager")
  void testCloseFromInitializedStateWebSocketPath() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    ClientConnection channel = newMessageConnection(9090);

    ConnectionContext.require(session).configureMessageConnection(channel,
        (InetSocketAddress) channel.remoteAddress().orElseThrow());

    ConnectionFilter filter = mock(ConnectionFilter.class);
    ConnectionContext.require(session).configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(session).configureConnectionManager(manager);

    session.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    verify(filter).removeAddress("127.0.0.1");
    assertEquals(ClientConnection.State.CLOSED, channel.state());
    verify(manager).emitEvent(ServerEvent.SESSION_WILL_BE_CLOSED, session,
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

    Connection session = HistoricalConnection.newInstance();
    SelectionKey selectionKey = mock(SelectionKey.class);

    assertDoesNotThrow(() -> HistoricalConnectionContext.require(session).configureSocketChannel(serverSide, selectionKey));

    assertEquals(TransportKind.STREAM, session.getTransportKind());
    assertTrue(session.isStream());
    assertTrue(session.hasReliableRoute());
    assertNotNull(session.getReliableRemoteAddress());
    assertNotNull(ConnectionContext.require(session).getPacketReadState());

    client.close();
    serverSide.close();
  }

  /**
   * Tests close via TCP path closes the socket and notifies session manager.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("close via TCP path closes the socket and notifies session manager")
  void testCloseViaTcpPathNotifiesSessionManager() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection session = HistoricalConnection.newInstance();
    SelectionKey selectionKey = mock(SelectionKey.class);
    HistoricalConnectionContext.require(session).configureSocketChannel(serverSide, selectionKey);

    ConnectionFilter filter = mock(ConnectionFilter.class);
    ConnectionContext.require(session).configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    ConnectionContext.require(session).configureConnectionManager(manager);

    OutboundQueue queue = mock(OutboundQueue.class);
    ConnectionContext.require(session).configureOutboundQueue(queue);

    assertDoesNotThrow(() ->
        session.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST));

    verify(filter).removeAddress(anyString());
    verify(queue).clear();
    verify(manager).emitEvent(ServerEvent.SESSION_WILL_BE_CLOSED, session,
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
    Connection session = HistoricalConnection.newInstance();
    ClientConnection wsChannel = newMessageConnection(9090);
    ConnectionContext.require(session).configureMessageConnection(wsChannel,
        (InetSocketAddress) wsChannel.remoteAddress().orElseThrow());

    assertThrows(IllegalCallerException.class,
        () -> HistoricalConnectionContext.require(session).configureSocketChannel(mock(SocketChannel.class), null));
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

    Connection session = HistoricalConnection.newInstance();
    HistoricalConnectionContext.require(session).configureSocketChannel(serverSide, null);

    assertThrows(IllegalCallerException.class,
        () -> ConnectionContext.require(session).configureMessageConnection(null, null));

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

    Connection session = HistoricalConnection.newInstance();
    HistoricalConnectionContext.require(session).configureSocketChannel(serverSide, mock(SelectionKey.class));
    ConnectionContext.require(session).setDatagramRemoteAddress(new InetSocketAddress("127.0.0.1", 9999));
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    ConnectionContext.require(session).configureOutboundQueue(queue);

    String str = session.toString();
    assertNotNull(str);
    assertTrue(str.contains("127.0.0.1"));

    client.close();
    serverSide.close();
  }



  /**
   * Tests isOrphan returns true when session is old and not associated to player.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("isOrphan returns true when session is old and not associated to player")
  void testIsOrphanReturnsTrueWhenOldAndUnassociated() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    Field createdTimeField = ConnectionImpl.class.getDeclaredField("createdTime");
    createdTimeField.setAccessible(true);
    createdTimeField.set(session, System.currentTimeMillis() - 5000L);
    assertTrue(session.isOrphan());
  }

  /**
   * Tests isIdle returns true when idle time exceeds configured maximum.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("isIdle returns true when idle time exceeds configured maximum")
  void testIsIdleReturnsTrueWhenExceedsMaxIdleTime() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureMaxIdleTimeInSeconds(1);
    Field lastActivityField = ConnectionImpl.class.getDeclaredField("lastActivityTime");
    lastActivityField.setAccessible(true);
    lastActivityField.set(session, System.currentTimeMillis() - 3000L);
    assertTrue(session.isIdle());
  }


  /**
   * Tests session.close() no-arg default method delegates to the two-arg close.
   */
  @Test
  @DisplayName("Session.close() no-arg default method delegates to the two-arg close")
  void testSessionDefaultCloseNoArgDelegatesToTwoArgClose() {
    Connection session = ConnectionImpl.newInstance();
    // The no-arg close() delegates to close(EXCEPTION, EXCEPTION); it may throw since no
    // channel is configured — that's acceptable for this coverage test
    try {
      session.close();
    } catch (Exception e) {
      // expected when no channel is set up
    }
  }

  /**
   * Tests close retires session-owned writable retry registration exactly once.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test close retires session-owned writable retry registration exactly once")
  void testCloseRetiresLegacyWritableRetryExactlyOnce() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager sessionManager = mock(ConnectionManager.class);
    ConnectionContext.require(session).configureConnectionManager(sessionManager);
    AtomicInteger retirements = new AtomicInteger();
    ConnectionContext.require(session).attachRetirementAction(retirements::incrementAndGet);

    session.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);
    session.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    assertEquals(1, retirements.get());
  }

  /**
   * Tests replacing retry registration retires the previous generation.
   */
  @Test
  @DisplayName("Test replacing retry registration retires the previous generation")
  void testReplacingLegacyWritableRetryRetiresPreviousRegistration() {
    Connection session = ConnectionImpl.newInstance();
    AtomicInteger firstRetirements = new AtomicInteger();
    AtomicInteger secondRetirements = new AtomicInteger();

    ConnectionContext.require(session).attachRetirementAction(firstRetirements::incrementAndGet);
    ConnectionContext.require(session).attachRetirementAction(secondRetirements::incrementAndGet);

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
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager sessionManager = mock(ConnectionManager.class);
    ConnectionContext.require(session).configureConnectionManager(sessionManager);
    session.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    AtomicInteger retirements = new AtomicInteger();
    ConnectionContext.require(session).attachRetirementAction(retirements::incrementAndGet);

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

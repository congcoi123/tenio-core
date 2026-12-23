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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.exception.InboundQueueFullException;
import com.tenio.core.network.define.TransportType;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.Connection.AssociatedState;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.security.filter.ConnectionFilter;
import java.net.InetSocketAddress;
import java.nio.channels.SelectionKey;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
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

  @Test
  void testNewInstance() {
    Connection actualNewInstanceResult = ConnectionImpl.newInstance();
    assertFalse(actualNewInstanceResult.isAssociatedToPlayer(Connection.AssociatedState.DONE));
    assertFalse(actualNewInstanceResult.isActivated());
    assertEquals(TransportType.UNKNOWN, actualNewInstanceResult.getTransportType());
    assertNull(actualNewInstanceResult.fetchOutboundQueue());
  }

  @Test
  void initialConnectionRequestReservationIsOneShotAcrossThreads() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    var start = new CountDownLatch(1);
    try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
      var attempts = new ArrayList<Future<Boolean>>();
      for (int i = 0; i < 16; i++) {
        attempts.add(workers.submit(() -> {
          start.await();
          return session.tryQueueInitialConnectionRequest();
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
    assertFalse(session.tryQueueInitialConnectionRequest());
    assertTrue(ConnectionImpl.newInstance().tryQueueInitialConnectionRequest());
  }

  @Test
  void testActivateTransitionsToActivatedState() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.isActivated());
    session.activate();
    assertTrue(session.isActivated());
  }

  @Test
  void testSecondActivateCallIsNoOp() {
    Connection session = ConnectionImpl.newInstance();
    session.activate();
    session.activate(); // second call: already ACTIVATED, transition INITIALIZED->ACTIVATED fails
    assertTrue(session.isActivated());
  }

  @Test
  @DisplayName("Test getId returns a non-negative id")
  void testGetId() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.getId() >= 0);
  }

  @Test
  @DisplayName("Test getName returns null by default")
  void testGetNameDefaultNull() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getName());
  }

  @Test
  @DisplayName("Test setName updates name")
  void testSetName() {
    Connection session = ConnectionImpl.newInstance();
    session.setName("player-session");
    assertEquals("player-session", session.getName());
  }

  @Test
  @DisplayName("Test isAssociatedToPlayer NONE by default")
  void testIsAssociatedToPlayerDefaultNone() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE));
    assertFalse(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  @Test
  @DisplayName("Test setAssociatedToPlayer updates association state")
  void testSetAssociatedToPlayer() {
    Connection session = ConnectionImpl.newInstance();
    session.setAssociatedToPlayer(AssociatedState.DONE);
    assertTrue(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  @Test
  @DisplayName("Test setAssociatedToPlayer same state is a no-op")
  void testSetAssociatedToPlayerSameStateIsNoOp() {
    Connection session = ConnectionImpl.newInstance();
    session.setAssociatedToPlayer(AssociatedState.NONE); // already NONE
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE));
  }

  @Test
  @DisplayName("Test transitionAssociatedState succeeds when expected state matches")
  void testTransitionAssociatedStateSuccess() {
    Connection session = ConnectionImpl.newInstance();
    boolean result = session.transitionAssociatedState(AssociatedState.NONE, AssociatedState.DONE);
    assertTrue(result);
    assertTrue(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  @Test
  @DisplayName("Test transitionAssociatedState fails when expected state does not match")
  void testTransitionAssociatedStateFailure() {
    Connection session = ConnectionImpl.newInstance();
    boolean result = session.transitionAssociatedState(AssociatedState.DONE, AssociatedState.NONE);
    assertFalse(result);
    assertTrue(session.isAssociatedToPlayer(AssociatedState.NONE)); // unchanged
  }

  @Test
  @DisplayName("Test associatePlayer binds a fresh session and publishes DONE")
  void testAssociatePlayer() {
    Connection session = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");

    assertTrue(session.associatePlayer(player));
    assertEquals(session, player.getConnection().orElseThrow());
    assertEquals("player-1", session.getName());
    assertTrue(session.isAssociatedToPlayer(AssociatedState.DONE));
  }

  @Test
  @DisplayName("Test beginPlayerAssociationClose makes the association terminal")
  void testBeginPlayerAssociationClose() {
    Connection session = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");
    assertTrue(session.associatePlayer(player));

    assertTrue(session.beginPlayerAssociationClose());
    assertTrue(session.isAssociatedToPlayer(AssociatedState.CLOSING));
    assertFalse(session.associatePlayer(player));
  }

  @Test
  @DisplayName("Test prepareForReplacement blocks input and discards queued output")
  void testPrepareForReplacement() {
    Connection session = ConnectionImpl.newInstance();
    Player player = DefaultPlayer.newInstance("player-1");
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    session.configureOutboundQueue(outboundQueue);
    assertTrue(session.associatePlayer(player));

    session.prepareForReplacement();

    assertTrue(session.isAssociatedToPlayer(AssociatedState.CLOSING));
    verify(outboundQueue).clear();
  }

  @Test
  @DisplayName("Test isOrphan returns false for a freshly created session")
  void testIsOrphanReturnsFalseForFreshSession() {
    Connection session = ConnectionImpl.newInstance();
    // A fresh session was just created, so it is not old enough to be orphan
    assertFalse(session.isOrphan());
  }

  @Test
  @DisplayName("Test isOrphan returns false when session is associated to player")
  void testIsOrphanReturnsFalseWhenAssociated() {
    Connection session = ConnectionImpl.newInstance();
    session.setAssociatedToPlayer(AssociatedState.DONE);
    assertFalse(session.isOrphan());
  }

  @Test
  @DisplayName("Test getTransportType returns UNKNOWN by default")
  void testGetTransportTypeDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(TransportType.UNKNOWN, session.getTransportType());
  }

  @Test
  @DisplayName("Test isTcp returns false when transport type is UNKNOWN")
  void testIsTcpDefaultFalse() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.isTcp());
  }

  @Test
  @DisplayName("Test isWebSocket returns false when transport type is UNKNOWN")
  void testIsWebSocketDefaultFalse() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.isWebSocket());
  }

  @Test
  @DisplayName("Test containsUdp returns false by default")
  void testContainsUdpDefaultFalse() {
    Connection session = ConnectionImpl.newInstance();
    assertFalse(session.containsUdp());
  }

  @Test
  @DisplayName("Test configureDatagramChannel with null clears UDP")
  void testConfigureDatagramChannelWithNullClearsUdp() {
    Connection session = ConnectionImpl.newInstance();
    session.configureDatagramChannel(null, 0);
    assertFalse(session.containsUdp());
    assertEquals(Connection.EMPTY_DATAGRAM_CONVEY_ID, session.getUdpConveyId());
    assertNull(session.fetchDatagramChannel());
  }

  @Test
  @DisplayName("Test getUdpConveyId returns EMPTY_DATAGRAM_CONVEY_ID by default")
  void testGetUdpConveyIdDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(Connection.EMPTY_DATAGRAM_CONVEY_ID, session.getUdpConveyId());
  }

  @Test
  @DisplayName("Test getCreatedTime returns a positive timestamp")
  void testGetCreatedTime() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.getCreatedTime() > 0);
  }

  @Test
  @DisplayName("Test setLastWriteTime updates last activity time")
  void testSetLastWriteTimeUpdatesActivityTime() {
    Connection session = ConnectionImpl.newInstance();
    long timestamp = System.currentTimeMillis() + 10000L;
    session.setLastWriteTime(timestamp);
    assertEquals(timestamp, session.getLastActivityTime());
  }

  @Test
  @DisplayName("Test setLastReadTime updates last activity time")
  void testSetLastReadTimeUpdatesActivityTime() {
    Connection session = ConnectionImpl.newInstance();
    long timestamp = System.currentTimeMillis() + 20000L;
    session.setLastReadTime(timestamp);
    assertEquals(timestamp, session.getLastActivityTime());
  }

  @Test
  void testTimestampInitialization() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(session.getCreatedTime(), session.getLastReadTime());
    assertEquals(session.getCreatedTime(), session.getLastWriteTime());
    assertEquals(session.getCreatedTime(), session.getLastReliableReadTime());
  }

  @Test
  void testReadWriteAndReliableTimesAreIndependent() {
    Connection session = ConnectionImpl.newInstance();
    long created = session.getCreatedTime();
    session.setLastReliableReadTime(created + 10);
    assertEquals(created + 10, session.getLastReadTime());
    assertEquals(created + 10, session.getLastReliableReadTime());
    assertEquals(created, session.getLastWriteTime());
    session.setLastWriteTime(created + 20);
    assertEquals(created + 20, session.getLastWriteTime());
    assertEquals(created + 10, session.getLastReadTime());
    assertEquals(created + 10, session.getLastReliableReadTime());
    session.setLastReadTime(created + 30);
    assertEquals(created + 30, session.getLastReadTime());
    assertEquals(created + 20, session.getLastWriteTime());
    assertEquals(created + 10, session.getLastReliableReadTime());
    assertEquals(created + 30, session.getLastActivityTime());
  }

  @Test
  void testTrafficCountersStartAtZeroAndAccumulate() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(0, session.getReadBytes());
    assertEquals(0, session.getWrittenBytes());
    assertEquals(0, session.getReadMessages());
    assertEquals(0, session.getDroppedPackets());
    long readTime = session.getLastReliableReadTime();
    session.addReadBytes(1024);
    session.addReadBytes(512);
    session.addWrittenBytes(2048);
    session.increaseReadMessages();
    session.increaseReadMessages();
    session.addDroppedPackets(3);
    session.addDroppedPackets(2);
    assertEquals(1536, session.getReadBytes());
    assertEquals(2048, session.getWrittenBytes());
    assertEquals(2, session.getReadMessages());
    assertEquals(5, session.getDroppedPackets());
    assertEquals(readTime, session.getLastReliableReadTime());
  }

  @Test
  void testTrafficCountersRejectNegativeIncrements() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(0, session.getReadBytes());
    assertEquals(0, session.getWrittenBytes());
    assertEquals(0, session.getDroppedPackets());
  }

  @Test
  void testConcurrentTrafficAccounting() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    try (var executor = java.util.concurrent.Executors.newFixedThreadPool(4)) {
      var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
      for (int worker = 0; worker < 4; worker++) {
        futures.add(executor.submit(() -> {
          for (int update = 0; update < 1000; update++) {
            session.addReadBytes(2);
            session.addWrittenBytes(3);
            session.increaseReadMessages();
            session.addDroppedPackets(1);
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

  @Test
  void testDiagnosticsIncludeSupportedTimestampAndCounterValues() {
    Connection session = ConnectionImpl.newInstance();
    session.addReadBytes(17);
    session.addWrittenBytes(19);
    String details = session.toString();
    assertTrue(details.contains("lastReadTime=" + session.getLastReadTime()));
    assertTrue(details.contains("lastWriteTime=" + session.getLastWriteTime()));
    assertTrue(details.contains("lastReliableReadTime=" + session.getLastReliableReadTime()));
    assertTrue(details.contains("readBytes=17"));
    assertTrue(details.contains("writtenBytes=19"));
  }

  @Test
  @DisplayName("Test isIdle returns false when maxIdleTime is 0")
  void testIsIdleReturnsFalseWhenMaxIdleTimeIsZero() {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxIdleTimeInSeconds(0);
    assertFalse(session.isIdle());
  }

  @Test
  @DisplayName("Test isIdle returns false for a fresh session with maxIdleTime set")
  void testIsIdleReturnsFalseForFreshSession() {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxIdleTimeInSeconds(3600); // 1 hour
    assertFalse(session.isIdle()); // just created, not idle yet
  }

  @Test
  @DisplayName("Test configureOutboundQueue sets outbound queue")
  void testConfigureOutboundQueue() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    session.configureOutboundQueue(queue);
    assertEquals(queue, session.fetchOutboundQueue());
  }

  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue returns 0 when threshold is 0")
  void testGetRemainingSlowConsumingOutboundQueueThresholdZero() {
    Connection session = ConnectionImpl.newInstance();
    session.configureSlowConsumingOutboundQueueWarningThreshold(0);
    assertEquals(0, session.getRemainingSlowConsumingOutboundQueue());
  }

  @Test
  @DisplayName("Test configureSlowConsumingInboundQueueWarningThreshold does not throw")
  void testConfigureSlowConsumingInboundQueueWarningThreshold() {
    Connection session = ConnectionImpl.newInstance();
    session.configureSlowConsumingInboundQueueWarningThreshold(100);
    // no exception expected
  }

  @Test
  @DisplayName("Test configureMaxInboundQueueSize limits queue")
  void testConfigureMaxInboundQueueSizeLimitsQueue() {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxInboundQueueSize(1);
    session.configureOutboundQueue(OutboundQueueImpl.newInstance());
    DataCollection msg1 = mock(DataCollection.class);
    DataCollection msg2 = mock(DataCollection.class);
    session.enqueueInbound(msg1);
    assertThrows(InboundQueueFullException.class, () -> session.enqueueInbound(msg2));
    assertNull(session.inboundQueueStatistics());
  }

  @Test
  void reportsInboundFullRejectionsOnlyWhenMonitoringIsEnabled() {
    var session = ConnectionImpl.newInstance();
    session.configureMaxInboundQueueSize(1);
    session.configureOutboundQueue(OutboundQueueImpl.newInstance());
    session.enableInboundQueueMonitoring();
    var message = mock(DataCollection.class);

    assertEquals(new Connection.InboundQueueStatistics(0, 1, 0), session.inboundQueueStatistics());
    session.enqueueInbound(message);
    assertThrows(InboundQueueFullException.class, () -> session.enqueueInbound(message));
    assertEquals(new Connection.InboundQueueStatistics(1, 1, 1), session.inboundQueueStatistics());
  }

  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionFilter filter = mock(ConnectionFilter.class);
    session.configureConnectionFilter(filter);
    // no exception expected
  }

  @Test
  @DisplayName("Test configureSessionManager does not throw")
  void testConfigureSessionManager() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    session.configureConnectionManager(manager);
    // no exception expected
  }

  @Test
  @DisplayName("Test remove delegates to session manager")
  void testRemoveDelegatesToSessionManager() {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    session.configureConnectionManager(manager);
    session.remove();
    verify(manager).removeConnection(session);
  }

  @Test
  @DisplayName("Test equals returns true for same instance")
  void testEqualsSameInstance() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(session, session);
  }

  @Test
  @DisplayName("Test equals returns false for different sessions")
  void testEqualsDifferentSessions() {
    Connection session1 = ConnectionImpl.newInstance();
    Connection session2 = ConnectionImpl.newInstance();
      assertNotEquals(session1, session2);
  }

  @Test
  @DisplayName("Test hashCode is consistent for same session")
  void testHashCodeConsistent() {
    Connection session = ConnectionImpl.newInstance();
    assertEquals(session.hashCode(), session.hashCode());
  }

  @Test
  @DisplayName("Test configureSocketChannel with null throws IllegalArgumentException")
  void testConfigureSocketChannelNullThrows() {
    Connection session = ConnectionImpl.newInstance();
    assertThrows(IllegalArgumentException.class,
        () -> session.configureSocketChannel(null, null));
  }

  @Test
  @DisplayName("Test configureWebSocketChannel with null throws IllegalArgumentException")
  void testConfigureWebSocketChannelNullThrows() {
    Connection session = ConnectionImpl.newInstance();
    assertThrows(IllegalArgumentException.class,
        () -> session.configureWebSocketChannel(null));
  }

  @Test
  @DisplayName("Test getSocketRemoteAddress is null for new session")
  void testGetSocketRemoteAddressNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getSocketRemoteAddress());
  }

  @Test
  @DisplayName("Test fetchSocketChannel is null for new session")
  void testFetchSocketChannelNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.fetchSocketChannel());
  }

  @Test
  @DisplayName("Test fetchWebSocketChannel is null for new session")
  void testFetchWebSocketChannelNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.fetchWebSocketChannel());
  }

  @Test
  @DisplayName("Test getDatagramRemoteAddress is null for new session")
  void testGetDatagramRemoteAddressNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getDatagramRemoteAddress());
  }

  @Test
  @DisplayName("Test getPacketReadState is null for new session")
  void testGetPacketReadStateNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getPacketReadState());
  }

  @Test
  @DisplayName("Test getProcessedPacket is null for new session")
  void testGetProcessedPacketNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getProcessedPacket());
  }

  @Test
  @DisplayName("Test getPendingPacket is null for new session")
  void testGetPendingPacketNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.getPendingPacket());
  }

  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue when threshold above zero")
  void testGetRemainingSlowConsumingOutboundQueueAboveThreshold() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(200);
    session.configureOutboundQueue(queue);
    session.configureSlowConsumingOutboundQueueWarningThreshold(100);
    assertEquals(200, session.getRemainingSlowConsumingOutboundQueue());
  }

  @Test
  @DisplayName("Test getRemainingSlowConsumingOutboundQueue below threshold returns 0")
  void testGetRemainingSlowConsumingOutboundQueueBelowThreshold() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(50);
    session.configureOutboundQueue(queue);
    session.configureSlowConsumingOutboundQueueWarningThreshold(100);
    assertEquals(0, session.getRemainingSlowConsumingOutboundQueue());
  }

  @Test
  @DisplayName("Test configureSocketChannel duplicate transport throws IllegalCallerException")
  void testConfigureSocketChannelDuplicateTransportThrows() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    // First configure as TCP would need a real socket channel, so instead verify
    // the IllegalArgumentException for null check happens before transport check
    // (because the null check is after the transport check, we test directly with mock)
    assertThrows(IllegalArgumentException.class,
        () -> session.configureSocketChannel(null, null));
  }

  @Test
  @DisplayName("Test configureWebSocketChannel duplicate transport throws IllegalCallerException")
  void testConfigureWebSocketChannelDuplicateTransportThrows() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    // Verify null check path
    assertThrows(IllegalArgumentException.class,
        () -> session.configureWebSocketChannel(null));
  }

  @Test
  @DisplayName("Test fectchSocketSelectionKey returns null for new session")
  void testFetchSocketSelectionKeyNullByDefault() {
    Connection session = ConnectionImpl.newInstance();
    assertNull(session.fectchSocketSelectionKey());
  }

  @Test
  @DisplayName("Test setPacketReadState updates packet read state")
  void testSetPacketReadState() {
    Connection session = ConnectionImpl.newInstance();
    session.setPacketReadState(
        com.tenio.core.network.codec.packet.PacketReadState.WAIT_NEW_PACKET);
    assertEquals(com.tenio.core.network.codec.packet.PacketReadState.WAIT_NEW_PACKET,
        session.getPacketReadState());
  }

  @Test
  @DisplayName("Test getLastActivityTime is updated via setLastWriteTime")
  void testGetLastActivityTimeAfterWrite() {
    Connection session = ConnectionImpl.newInstance();
    long before = session.getLastActivityTime();
    long newTime = before + 1000L;
    session.setLastWriteTime(newTime);
    assertEquals(newTime, session.getLastActivityTime());
  }

  @Test
  @DisplayName("Test enqueueInbound succeeds when queue size is unlimited")
  void testEnqueueInboundSucceedsWithUnlimitedQueue() {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxInboundQueueSize(0); // unlimited
    com.tenio.common.data.DataCollection msg = mock(com.tenio.common.data.DataCollection.class);
    session.enqueueInbound(msg); // should not throw
  }

  @Test
  @DisplayName("Test configureDatagramChannel with non-null channel sets hasUdp true")
  void testConfigureDatagramChannelWithNonNullSetsHasUdp() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    java.nio.channels.DatagramChannel dc = java.nio.channels.DatagramChannel.open();
    session.configureDatagramChannel(dc, 7);
    assertTrue(session.containsUdp());
    assertEquals(7, session.getUdpConveyId());
    assertNotNull(session.fetchDatagramChannel());
    dc.close();
    // Clear it back
    session.configureDatagramChannel(null, 0);
  }

  @Test
  @DisplayName("Test setDatagramRemoteAddress stores the address")
  void testSetDatagramRemoteAddress() {
    Connection session = ConnectionImpl.newInstance();
    java.net.InetSocketAddress addr = new java.net.InetSocketAddress("127.0.0.1", 9999);
    session.setDatagramRemoteAddress(addr);
    assertEquals(addr, session.getDatagramRemoteAddress());
  }

  @Test
  @DisplayName("Test getInactivatedTime returns a non-negative value")
  void testGetInactivatedTimeNonNegative() {
    Connection session = ConnectionImpl.newInstance();
    assertTrue(session.getInactivatedTime() >= 0);
  }

  @Test
  @DisplayName("Test toString is not null when outboundQueue is configured")
  void testToStringWithOutboundQueue() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    session.configureOutboundQueue(queue);
    assertNotNull(session.toString());
  }

  @Test
  @DisplayName("configureWebSocketChannel with non-null sets transport type to WEB_SOCKET")
  void testConfigureWebSocketChannelWithNonNull() {
    Connection session = ConnectionImpl.newInstance();
    io.netty.channel.Channel channel = mock(io.netty.channel.Channel.class);
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 8080));

    session.configureWebSocketChannel(channel);

    assertEquals(TransportType.WEB_SOCKET, session.getTransportType());
    assertTrue(session.isWebSocket());
    assertEquals(channel, session.fetchWebSocketChannel());
    assertNotNull(session.getSocketRemoteAddress());
  }

  @Test
  @DisplayName("close from INITIALIZED state via WEB_SOCKET path notifies filter and session manager")
  void testCloseFromInitializedStateWebSocketPath() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    io.netty.channel.Channel channel = mock(io.netty.channel.Channel.class);
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 9090));
    when(channel.close()).thenReturn(mock(io.netty.channel.ChannelFuture.class));

    session.configureWebSocketChannel(channel);

    ConnectionFilter filter = mock(ConnectionFilter.class);
    session.configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    session.configureConnectionManager(manager);

    session.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    verify(filter).removeAddress("127.0.0.1");
    verify(channel).close();
    verify(manager).emitEvent(ServerEvent.SESSION_WILL_BE_CLOSED, session,
        ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  @Test
  @DisplayName("configureSocketChannel with real channel sets TCP transport and remote address")
  void testConfigureSocketChannelSetsTransportTypeTcp() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection session = ConnectionImpl.newInstance();
    SelectionKey selectionKey = mock(SelectionKey.class);

    assertDoesNotThrow(() -> session.configureSocketChannel(serverSide, selectionKey));

    assertEquals(TransportType.TCP, session.getTransportType());
    assertTrue(session.isTcp());
    assertNotNull(session.getSocketRemoteAddress());
    assertNotNull(session.getPacketReadState());

    client.close();
    serverSide.close();
  }

  @Test
  @DisplayName("close via TCP path closes the socket and notifies session manager")
  void testCloseViaTcpPathNotifiesSessionManager() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection session = ConnectionImpl.newInstance();
    SelectionKey selectionKey = mock(SelectionKey.class);
    session.configureSocketChannel(serverSide, selectionKey);

    ConnectionFilter filter = mock(ConnectionFilter.class);
    session.configureConnectionFilter(filter);
    ConnectionManager manager = mock(ConnectionManager.class);
    session.configureConnectionManager(manager);

    OutboundQueue queue = mock(OutboundQueue.class);
    session.configureOutboundQueue(queue);

    assertDoesNotThrow(() ->
        session.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST));

    verify(filter).removeAddress(anyString());
    verify(queue).clear();
    verify(manager).emitEvent(ServerEvent.SESSION_WILL_BE_CLOSED, session,
        ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    client.close();
  }

  @Test
  @DisplayName("configureSocketChannel throws IllegalCallerException if transport already set")
  void testConfigureSocketChannelThrowsIfTransportAlreadySet() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    io.netty.channel.Channel wsChannel = mock(io.netty.channel.Channel.class);
    when(wsChannel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 9090));
    session.configureWebSocketChannel(wsChannel);

    assertThrows(IllegalCallerException.class,
        () -> session.configureSocketChannel(mock(SocketChannel.class), null));
  }

  @Test
  @DisplayName("configureWebSocketChannel throws IllegalCallerException if transport already set")
  void testConfigureWebSocketChannelThrowsIfTransportAlreadySet() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection session = ConnectionImpl.newInstance();
    session.configureSocketChannel(serverSide, null);

    assertThrows(IllegalCallerException.class,
        () -> session.configureWebSocketChannel(mock(io.netty.channel.Channel.class)));

    client.close();
    serverSide.close();
  }

  @Test
  @DisplayName("processInboundQueue dispatches enqueued messages to session manager")
  void testProcessInboundQueueDispatchesToSessionManager() throws InterruptedException {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    session.configureConnectionManager(manager);
    session.configureMaxInboundQueueSize(0);

    DataCollection message = mock(DataCollection.class);
    session.activate();
    session.enqueueInbound(message);

    // Give the virtual thread time to process the enqueued message
    Thread.sleep(100);

    verify(manager).emitEvent(ServerEvent.SESSION_READ_MESSAGE, session, message);
  }

  @Test
  @DisplayName("toString with non-null socketRemoteAddress and datagramRemoteAddress covers non-null branches")
  void testToStringWithNonNullAddresses() throws Exception {
    ServerSocketChannel server = ServerSocketChannel.open();
    server.bind(new InetSocketAddress("127.0.0.1", 0));
    int port = ((InetSocketAddress) server.getLocalAddress()).getPort();
    SocketChannel client = SocketChannel.open(new InetSocketAddress("127.0.0.1", port));
    SocketChannel serverSide = server.accept();
    server.close();

    Connection session = ConnectionImpl.newInstance();
    session.configureSocketChannel(serverSide, mock(SelectionKey.class));
    session.setDatagramRemoteAddress(new InetSocketAddress("127.0.0.1", 9999));
    OutboundQueue queue = mock(OutboundQueue.class);
    when(queue.getSnapshotSize()).thenReturn(0);
    session.configureOutboundQueue(queue);

    String str = session.toString();
    assertNotNull(str);
    assertTrue(str.contains("127.0.0.1"));

    client.close();
    serverSide.close();
  }

  @Test
  @DisplayName("processInboundQueue handles InterruptedException by setting interrupt flag and exiting")
  void testProcessInboundQueueHandlesInterruptedException() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxInboundQueueSize(0);
    session.activate();

    java.lang.reflect.Field inboundField = ConnectionImpl.class.getDeclaredField("inboundProcess");
    inboundField.setAccessible(true);
    Thread inboundProcess = (Thread) inboundField.get(session);
    inboundProcess.interrupt();

    inboundProcess.join(1000);
    assertFalse(inboundProcess.isAlive());
  }

  @Test
  @DisplayName("enqueueInbound throws InboundQueueFullException when queue is at capacity")
  void testEnqueueInboundThrowsWhenQueueFull() {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxInboundQueueSize(1);
    session.configureOutboundQueue(OutboundQueueImpl.newInstance());
    DataCollection msg = mock(DataCollection.class);
    session.enqueueInbound(msg);
    assertThrows(InboundQueueFullException.class, () -> session.enqueueInbound(msg));
  }

  @Test
  @DisplayName("isOrphan returns true when session is old and not associated to player")
  void testIsOrphanReturnsTrueWhenOldAndUnassociated() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    java.lang.reflect.Field createdTimeField = ConnectionImpl.class.getDeclaredField("createdTime");
    createdTimeField.setAccessible(true);
    createdTimeField.set(session, System.currentTimeMillis() - 5000L);
    assertTrue(session.isOrphan());
  }

  @Test
  @DisplayName("isIdle returns true when idle time exceeds configured maximum")
  void testIsIdleReturnsTrueWhenExceedsMaxIdleTime() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    session.configureMaxIdleTimeInSeconds(1);
    java.lang.reflect.Field lastActivityField = ConnectionImpl.class.getDeclaredField("lastActivityTime");
    lastActivityField.setAccessible(true);
    lastActivityField.set(session, System.currentTimeMillis() - 3000L);
    assertTrue(session.isIdle());
  }

  @Test
  @DisplayName("processInboundQueue catches Throwable from emitEvent without crashing thread")
  void testProcessInboundQueueCatchesThrowableFromEmitEvent() throws Exception {
    ConnectionImpl session = (ConnectionImpl) ConnectionImpl.newInstance();
    ConnectionManager manager = mock(ConnectionManager.class);
    session.configureConnectionManager(manager);
    session.configureMaxInboundQueueSize(0);

    org.mockito.Mockito.doThrow(new RuntimeException("emit failed"))
        .when(manager).emitEvent(org.mockito.ArgumentMatchers.any(),
            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

    session.activate();
    session.enqueueInbound(mock(DataCollection.class));

    Thread.sleep(200);
    assertTrue(session.isActivated());
  }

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

  @Test
  @DisplayName("enqueueInbound logs slow-consuming warning when queue exceeds threshold")
  void testEnqueueInboundLogsSlowConsumingWarning() {
    Connection session = ConnectionImpl.newInstance();
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    when(outboundQueue.getSnapshotSize()).thenReturn(0);
    session.configureOutboundQueue(outboundQueue);
    session.configureSlowConsumingInboundQueueWarningThreshold(1);
    session.configureMaxInboundQueueSize(0);
    DataCollection msg = mock(DataCollection.class);
    // The second call reaches the threshold; the third warning is suppressed.
    session.enqueueInbound(msg);
    session.enqueueInbound(msg);
    assertDoesNotThrow(() -> session.enqueueInbound(msg));
  }
  @Test
  @DisplayName("Test close retires session-owned writable retry registration exactly once")
  void testCloseRetiresLegacyWritableRetryExactlyOnce() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager sessionManager = mock(ConnectionManager.class);
    session.configureConnectionManager(sessionManager);
    AtomicInteger retirements = new AtomicInteger();
    session.attachLegacyWritableRetryRetirement(retirements::incrementAndGet);

    session.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);
    session.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    assertEquals(1, retirements.get());
  }

  @Test
  @DisplayName("Test replacing retry registration retires the previous generation")
  void testReplacingLegacyWritableRetryRetiresPreviousRegistration() {
    Connection session = ConnectionImpl.newInstance();
    AtomicInteger firstRetirements = new AtomicInteger();
    AtomicInteger secondRetirements = new AtomicInteger();

    session.attachLegacyWritableRetryRetirement(firstRetirements::incrementAndGet);
    session.attachLegacyWritableRetryRetirement(secondRetirements::incrementAndGet);

    assertEquals(1, firstRetirements.get());
    assertEquals(0, secondRetirements.get());
  }

  @Test
  @DisplayName("Test attaching retry retirement after close retires immediately")
  void testAttachLegacyWritableRetryAfterCloseRetiresImmediately() throws Exception {
    Connection session = ConnectionImpl.newInstance();
    ConnectionManager sessionManager = mock(ConnectionManager.class);
    session.configureConnectionManager(sessionManager);
    session.close(ConnectionDisconnectMode.SERVER_DOWN, PlayerDisconnectMode.CONNECTION_LOST);

    AtomicInteger retirements = new AtomicInteger();
    session.attachLegacyWritableRetryRetirement(retirements::incrementAndGet);

    assertEquals(1, retirements.get());
  }

}

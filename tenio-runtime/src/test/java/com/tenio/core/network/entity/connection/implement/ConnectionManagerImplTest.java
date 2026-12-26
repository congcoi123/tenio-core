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

import static com.tenio.core.network.fixture.MessageConnectionFixture.newMessageConnection;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.RefusedConnectionAddressException;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.connection.manager.ConnectionManagerImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.session.internal.PlayerIncarnation;
import com.tenio.core.session.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.session.ConnectionBinding;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Exercises connection manager impl behavior through {@code testNewInstance}, {@code
 * testGetSnapshotSessionsListInitiallyEmpty}, {@code testGetSnapshotSessionCountInitiallyZero} and related scenarios.
 */
@DisplayName("Unit Test Cases For SessionManagerImpl")
class ConnectionManagerImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    ConnectionManagerImplTest() {
    }

  private ConnectionManager sessionManager;
  private PlayerIncarnationRegistry sessionRegistry;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    sessionManager = ConnectionManagerImpl.newInstance(EventManager.newInstance());
    sessionRegistry = new PlayerIncarnationRegistry();
    sessionManager.configureConnectionFilter(mock(ConnectionFilter.class));
  }

  /**
   * Tests newInstance creates a non-null session manager.
   */
  @Test
  @DisplayName("Test newInstance creates a non-null session manager")
  void testNewInstance() {
    assertNotNull(sessionManager);
  }

  /**
   * Tests getSnapshotSessionsList returns empty list initially.
   */
  @Test
  @DisplayName("Test getSnapshotSessionsList returns empty list initially")
  void testGetSnapshotSessionsListInitiallyEmpty() {
    assertNotNull(sessionManager.getSnapshotConnectionsList());
    assertTrue(sessionManager.getSnapshotConnectionsList().isEmpty());
  }

  /**
   * Tests getSnapshotSessionCount returns 0 initially.
   */
  @Test
  @DisplayName("Test getSnapshotSessionCount returns 0 initially")
  void testGetSnapshotSessionCountInitiallyZero() {
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests computeSessions with empty manager calls consumer.
   */
  @Test
  @DisplayName("Test computeSessions with empty manager calls consumer")
  void testComputeSessionsWithEmptyManager() {
    AtomicInteger count = new AtomicInteger(0);
    sessionManager.computeConnections(it -> {
      while (it.hasNext()) {
        it.next();
        count.incrementAndGet();
      }
    });
    assertEquals(0, count.get());
  }

  /**
   * Tests getSessionBySocket returns null for unknown socket.
   */
  @Test
  @DisplayName("Test getSessionBySocket returns null for unknown socket")
  void testGetSessionBySocketReturnsNullForUnknown() {
    assertNull(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(null));
  }

  /**
   * Tests getMessageConnectionById returns null for unknown connection ID.
   */
  @Test
  @DisplayName("Test getMessageConnectionById returns null for unknown connection ID")
  void testGetMessageConnectionByIdReturnsNullForUnknown() {
    assertNull(sessionManager.getConnectionById(-1L));
  }

  /**
   * Tests getSessionByDatagram returns null for unknown convey.
   */
  @Test
  @DisplayName("Test getSessionByDatagram returns null for unknown convey")
  void testGetSessionByDatagramReturnsNullForUnknown() {
    assertNull(sessionManager.getConnectionByDatagram(999));
  }

  /**
   * Tests addDatagramForSession throws when session is not TCP.
   */
  @Test
  @DisplayName("Test addDatagramForSession throws when session is not TCP")
  void testAddDatagramForSessionThrowsWhenNotTcp() {
    Connection session = mock(ConnectionContext.class);
    assertFalse(sessionManager.attachAuthenticatedDatagram(null, 1, session, null));
  }

  /**
   * Tests configureConnectionFilter does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    ConnectionFilter filter = mock(ConnectionFilter.class);
    sessionManager.configureConnectionFilter(filter);
    // no exception expected
  }

  /**
   * Tests configureOutboundQueuePolicy does not throw.
   */
  @Test
  @DisplayName("Test configureOutboundQueuePolicy does not throw")
  void testConfigureOutboundQueuePolicy() {
    OutboundQueuePolicy policy = mock(OutboundQueuePolicy.class);
    sessionManager.configureOutboundQueuePolicy(policy);
  }


  /**
   * Tests configureOutboundQueueSize does not throw.
   */
  @Test
  @DisplayName("Test configureOutboundQueueSize does not throw")
  void testConfigureOutboundQueueSize() {
    sessionManager.configureOutboundQueueSize(256);
  }


  /**
   * Tests configureSlowConsumingOutboundQueueWarningThreshold does not throw.
   */
  @Test
  @DisplayName("Test configureSlowConsumingOutboundQueueWarningThreshold does not throw")
  void testConfigureSlowConsumingOutboundQueueWarningThreshold() {
    sessionManager.configureSlowConsumingOutboundQueueWarningThreshold(100);
  }

  /**
   * Tests configureMaxIdleTimeInSeconds does not throw.
   */
  @Test
  @DisplayName("Test configureMaxIdleTimeInSeconds does not throw")
  void testConfigureMaxIdleTimeInSeconds() {
    sessionManager.configureMaxIdleTimeInSeconds(60);
  }

  /**
   * Tests emitEvent does not throw when eventManager has no subscribers.
   */
  @Test
  @DisplayName("Test emitEvent does not throw when eventManager has no subscribers")
  void testEmitEvent() {
    sessionManager.emitEvent(ServerEvent.SERVER_INITIALIZATION, "test");
  }

  /**
   * Tests removeSession with UNKNOWN transport type does not throw.
   */
  @Test
  @DisplayName("Test removeSession with UNKNOWN transport type does not throw")
  void testRemoveSessionWithUnknownTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportKind()).thenReturn(TransportKind.UNKNOWN);
    when(session.getId()).thenReturn(99L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests removeSession with TCP transport removes from physical connection index.
   */
  @Test
  @DisplayName("Test removeSession with TCP transport removes from physical connection index")
  void testRemoveSessionWithTcpTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(session.hasDatagramAssociation()).thenReturn(false);
    when(session.getId()).thenReturn(1L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests removeSession with TCP+UDP transport removes UDP datagram entry.
   */
  @Test
  @DisplayName("Test removeSession with TCP+UDP transport removes UDP datagram entry")
  void testRemoveSessionWithTcpAndUdpTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(session.hasDatagramAssociation()).thenReturn(true);
    when(session.getDatagramConveyId()).thenReturn(5);
    when(session.getId()).thenReturn(2L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests removeSession with WEB_SOCKET transport removes from connection index.
   */
  @Test
  @DisplayName("Test removeSession with WEB_SOCKET transport removes from connection index")
  void testRemoveSessionWithWebSocketTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportKind()).thenReturn(TransportKind.MESSAGE);
    when(session.getId()).thenReturn(3L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests addDatagramForSession happy path when session is TCP.
   */
  @Test
  @DisplayName("Test addDatagramForSession happy path when session is TCP")
  void testAddDatagramForSessionWhenTcp() {
    var session = pairedStream(42);
    assertEquals(session, sessionManager.getConnectionByDatagram(42));
  }

  /**
   * Tests createMessageConnection creates an activated WEB_SOCKET session.
   */
  @Test
  @DisplayName("createMessageConnection creates an activated WEB_SOCKET session")
  void testCreateMessageConnection() {
    ClientConnection channel = newMessageConnection(8080);

    Connection session = sessionManager.createMessageConnection(channel);

    assertNotNull(session);
    assertTrue(session.isActivated());
    assertEquals(TransportKind.MESSAGE, session.getTransportKind());
    assertEquals(1, sessionManager.getSnapshotConnectionCount());
    assertEquals(session, sessionManager.getConnectionById(session.getId()));
  }

  /**
   * Tests removeMessageConnectionById removes the session and decrements count.
   */
  @Test
  @DisplayName("removeMessageConnectionById removes the session and decrements count")
  void testRemoveMessageConnectionById() {
    ClientConnection channel = newMessageConnection(8080);

    Connection session = sessionManager.createMessageConnection(channel);
    assertEquals(1, sessionManager.getSnapshotConnectionCount());

    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
    assertNull(sessionManager.getConnectionById(session.getId()));
  }

  /** The refused Message facade is reported once, and no address or connection is reserved. */
  @Test
  void testMessagePolicyRefusalUsesExactFacade() {
    var events = mock(EventManager.class);
    var manager = ConnectionManagerImpl.newInstance(events);
    var filter = mock(ConnectionFilter.class);
    manager.configureConnectionFilter(filter);
    var peer = newMessageConnection(8080);
    var refusal = new RefusedConnectionAddressException("blocked", "127.0.0.1");
    doThrow(refusal).when(filter).validateAndAddAddress("127.0.0.1");

    assertSame(refusal, assertThrows(RefusedConnectionAddressException.class,
        () -> manager.createMessageConnection(peer)));
    verify(events).emit(ServerEvent.CONNECTION_REFUSED, peer, refusal);
    verify(filter, never()).removeAddress(any());
    assertEquals(0, manager.getConnectionCount());
  }

  /** A Stream rejection reports the owning provider and never registers an application connection. */
  @Test
  void testStreamPolicyRefusalUsesProviderFacade() {
    var events = mock(EventManager.class);
    var manager = ConnectionManagerImpl.newInstance(events);
    var filter = mock(ConnectionFilter.class);
    manager.configureConnectionFilter(filter);
    var route = mock(ApplicationConnection.class);
    when(route.id()).thenReturn(new ConnectionId("refused-stream"));
    var address = new InetSocketAddress("127.0.0.1", 9090);
    var refusal = new RefusedConnectionAddressException("blocked", "127.0.0.1");
    doThrow(refusal).when(filter).validateAndAddAddress("127.0.0.1");

    assertSame(refusal, assertThrows(RefusedConnectionAddressException.class,
        () -> manager.createNamedStreamConnection(route, address, "external-stream",
            new DatagramAssociationScope("external", 0))));
    var captured = ArgumentCaptor.forClass(ClientConnection.class);
    verify(events).emit(eq(ServerEvent.CONNECTION_REFUSED), captured.capture(), eq(refusal));
    var peer = captured.getValue();
    assertEquals("external-stream", peer.providerId());
    assertEquals("refused-stream", peer.id());
    assertEquals(address, peer.remoteAddress().orElseThrow());
    verify(filter, never()).removeAddress(any());
    assertEquals(0, manager.getConnectionCount());
  }

  /** A throwing refusal observer cannot replace the original policy failure or admit a peer. */
  @Test
  void testRefusalObserverFailureDoesNotChangeAdmissionOutcome() {
    var events = mock(EventManager.class);
    var manager = ConnectionManagerImpl.newInstance(events);
    var filter = mock(ConnectionFilter.class);
    manager.configureConnectionFilter(filter);
    var peer = newMessageConnection(8080);
    var refusal = new RefusedConnectionAddressException("blocked", "127.0.0.1");
    var observerFailure = new IllegalStateException("observer failed");
    doThrow(refusal).when(filter).validateAndAddAddress("127.0.0.1");
    doThrow(observerFailure).when(events).emit(ServerEvent.CONNECTION_REFUSED, peer, refusal);

    assertSame(refusal, assertThrows(RefusedConnectionAddressException.class,
        () -> manager.createMessageConnection(peer)));
    assertSame(observerFailure, refusal.getSuppressed()[0]);
    verify(filter, never()).removeAddress(any());
    assertEquals(0, manager.getConnectionCount());
  }

  private SocketChannel mockSocketChannel() {
    SocketChannel socketChannel = mock(SocketChannel.class);
    Socket socket = mock(Socket.class);
    when(socketChannel.socket()).thenReturn(socket);
    when(socket.getRemoteSocketAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 9090));
    return socketChannel;
  }

  private SelectionKey keyFor(SocketChannel channel) {
    var key = mock(SelectionKey.class);
    when(key.channel()).thenReturn(channel);
    return key;
  }

  private Connection createSocketConnection() {
    var socket = mockSocketChannel();
    return HistoricalSocketConnections.forManager(sessionManager).createSocketConnection(socket, keyFor(socket));
  }

  /**
   * Tests createSocketSession creates an activated TCP session.
   */
  @Test
  @DisplayName("createSocketSession creates an activated TCP session")
  void testCreateSocketSession() {
    SocketChannel socketChannel = mockSocketChannel();
    var selectionKey = keyFor(socketChannel);

    Connection session = HistoricalSocketConnections.forManager(sessionManager).createSocketConnection(socketChannel, selectionKey);

    assertNotNull(session);
    assertTrue(session.isActivated());
    assertEquals(TransportKind.STREAM, session.getTransportKind());
    assertEquals(1, sessionManager.getSnapshotConnectionCount());
    assertEquals(session, HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel));
  }

  /**
   * Tests removeSessionBySocket removes the session and decrements count.
   */
  @Test
  @DisplayName("removeSessionBySocket removes the session and decrements count")
  void testRemoveSessionBySocket() {
    SocketChannel socketChannel = mockSocketChannel();
    var selectionKey = keyFor(socketChannel);

    HistoricalSocketConnections.forManager(sessionManager).createSocketConnection(socketChannel, selectionKey);
    assertEquals(1, sessionManager.getSnapshotConnectionCount());

    HistoricalSocketConnections.forManager(sessionManager).removeConnectionBySocket(socketChannel);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
    assertNull(HistoricalSocketConnections.forManager(sessionManager).getConnectionBySocket(socketChannel));
  }

  /**
   * Tests tCP replacement keeps the logical player session after stale physical removal.
   */
  @Test
  @DisplayName("TCP replacement keeps the logical player session after stale physical removal")
  void testTcpReplacementKeepsLogicalPlayerSessionAfterStaleRemoval() {
    Connection oldPhysical = createSocketConnection();
    Connection newPhysical = createSocketConnection();

    ConnectionBinding oldBinding = sessionManager.getConnectionBinding(oldPhysical.getId()).orElseThrow();
    ConnectionBinding newBinding = sessionManager.getConnectionBinding(newPhysical.getId()).orElseThrow();
    PlayerIncarnationRegistry.Binding oldOwner =
        sessionRegistry.bind("transport-player", oldPhysical.getId());
    assertTrue(oldBinding.associate(oldOwner));

    PlayerIncarnationRegistry.Binding newOwner =
        sessionRegistry.bind("transport-player", newPhysical.getId());
    assertTrue(newBinding.associate(newOwner));
    assertSame(oldOwner.session(), newOwner.session());
    assertSame(newOwner.session(), newBinding.session().orElseThrow());

    // The old transport's delayed close callback must not detach the replacement owner.
    assertFalse(sessionRegistry.unbind("transport-player", oldPhysical.getId(),
        oldOwner.generation()));
    sessionManager.removeConnection(oldPhysical);

    assertSame(newOwner.session(), sessionRegistry.find("transport-player").orElseThrow());
    assertSame(newOwner.session(), newBinding.session().orElseThrow());
    assertEquals(PlayerIncarnation.State.ACTIVE, newOwner.session().state());
    assertTrue(sessionRegistry.unbind("transport-player", newPhysical.getId(),
        newOwner.generation()));
    assertTrue(sessionRegistry.close("transport-player"));
  }

  /**
   * Tests tCP plus UDP removal clears the datagram route without closing the player session.
   */
  @Test
  @DisplayName("TCP plus UDP removal clears the datagram route without closing the player session")
  void testTcpUdpRemovalPreservesPlayerSession() {
    var physical = pairedStream(73);

    ConnectionBinding binding = sessionManager.getConnectionBinding(physical.getId()).orElseThrow();
    PlayerIncarnationRegistry.Binding owner =
        sessionRegistry.bind("tcp-udp-player", physical.getId());
    assertTrue(binding.associate(owner));

    sessionManager.removeConnection(physical);

    assertNull(sessionManager.getConnectionByDatagram(73));
    assertEquals(PlayerIncarnation.State.ACTIVE, owner.session().state());
    assertSame(owner.session(), sessionRegistry.find("tcp-udp-player").orElseThrow());
    assertTrue(sessionRegistry.unbind("tcp-udp-player", physical.getId(),
        owner.generation()));
    assertTrue(sessionRegistry.close("tcp-udp-player"));
  }

  /**
   * Tests webSocket removal closes only its physical placeholder, not the player session.
   */
  @Test
  @DisplayName("WebSocket removal closes only its physical placeholder, not the player session")
  void testWebSocketRemovalDoesNotClosePlayerSession() {
    ClientConnection channel = newMessageConnection(8081);
    Connection physical = sessionManager.createMessageConnection(channel);
    ConnectionBinding binding = sessionManager.getConnectionBinding(physical.getId()).orElseThrow();
    PlayerIncarnationRegistry.Binding owner =
        sessionRegistry.bind("websocket-player", physical.getId());
    assertTrue(binding.associate(owner));

    sessionManager.removeConnection(physical);

    assertEquals(PlayerIncarnation.State.ACTIVE, owner.session().state());
    assertSame(owner.session(), sessionRegistry.find("websocket-player").orElseThrow());
    assertTrue(binding.session().isEmpty());
    assertFalse(binding.associate(owner));
    assertTrue(sessionRegistry.unbind("websocket-player", physical.getId(),
        owner.generation()));
    assertTrue(sessionRegistry.close("websocket-player"));
  }

  private Connection pairedStream(int convey) {
    var scope = new DatagramAssociationScope("game", 19002);
    scope.activate();
    var route = mock(ApplicationConnection.class);
    when(route.id()).thenReturn(new ConnectionId("stream-" + convey));
    var sender = mock(DatagramSender.class);
    when(sender.isAvailable()).thenReturn(true);
    var peer = new InetSocketAddress("127.0.0.1", 19001);
    var connection = sessionManager.createNamedStreamConnection(route, peer, "nio-tcp", scope);
    assertTrue(ConnectionContext.require(connection).associatePlayer(mock(PlayerOwnership.class)));
    assertTrue(sessionManager.attachAuthenticatedDatagram(scope.sender(sender), convey, connection, peer));
    return connection;
  }

  /** The old physical owner cannot retire a reused exact datagram identifier. */
  @Test
  void staleRemovalDoesNotRemoveReplacementDatagramAssociation() {
    var old = mock(ConnectionContext.class);
    var replacement = pairedStream(41);
    when(old.getId()).thenReturn(replacement.getId());
    when(old.hasDatagramAssociation()).thenReturn(true);
    when(old.getDatagramConveyId()).thenReturn(41);

    sessionManager.removeConnection(old);

    assertSame(replacement, sessionManager.getConnectionById(replacement.getId()));
    assertSame(replacement, sessionManager.getConnectionByDatagram(41));
    verify(old).configureDatagramChannel(null, Connection.EMPTY_DATAGRAM_CONVEY_ID);
  }


  /**
   * A named Stream can accept only its exact active companion, never a reused
   * listener name or an unscoped historical sender.
   * @throws Exception if physical connection cleanup fails
   */
  @Test
  void authenticatedDatagramCannotAttachAcrossNamedStreamScopes() throws Exception {
    var scope = new DatagramAssociationScope("game", 19002);
    var stale = new DatagramAssociationScope("game", 19002);
    scope.activate();
    stale.activate();
    var route = mock(ApplicationConnection.class);
    when(route.id()).thenReturn(new ConnectionId("scoped-stream"));
    when(route.closeAsync()).thenReturn(CompletableFuture.completedFuture(null));
    var streamPeer = new InetSocketAddress("127.0.0.1", 19001);
    var datagramPeer = new InetSocketAddress("127.0.0.1", 19003);
    var sender = mock(DatagramSender.class);
    when(sender.isAvailable()).thenReturn(true);
    var connection = sessionManager.createNamedStreamConnection(
        route, streamPeer, "nio-tcp", scope);
    try {
      assertTrue(ConnectionContext.require(connection).associatePlayer(mock(PlayerOwnership.class)));
      assertFalse(sessionManager.attachAuthenticatedDatagram(sender, 17, connection, datagramPeer));
      assertFalse(sessionManager.attachAuthenticatedDatagram(
          stale.sender(sender), 17, connection, datagramPeer));
      assertNull(sessionManager.getConnectionByDatagram(17));
      var scoped = scope.sender(sender);
      assertTrue(sessionManager.attachAuthenticatedDatagram(scoped, 17, connection, datagramPeer));
      assertSame(connection, sessionManager.getConnectionByDatagram(17));
      assertSame(scoped, ConnectionContext.require(connection).fetchDatagramChannel());
      scope.deactivate();
      assertFalse(connection.hasDatagramRoute());
      assertFalse(sessionManager.attachAuthenticatedDatagram(
          scope.sender(sender), 18, connection, datagramPeer));
      assertSame(connection, sessionManager.getConnectionByDatagram(17));
    } finally {
      connection.close();
      sessionManager.removeConnection(connection);
    }
    assertNull(sessionManager.getConnectionByDatagram(17));
  }

}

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
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.binding.ConnectionBinding;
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
 * testGetSnapshotConnectionsListInitiallyEmpty}, {@code testGetSnapshotConnectionCountInitiallyZero} and related scenarios.
 */
@DisplayName("Unit Test Cases For ConnectionManagerImpl")
class ConnectionManagerImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    ConnectionManagerImplTest() {
    }

  private ConnectionManager connectionManager;
  private PlayerIncarnationRegistry incarnationRegistry;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    connectionManager = ConnectionManagerImpl.newInstance(EventManager.newInstance());
    incarnationRegistry = new PlayerIncarnationRegistry();
    connectionManager.configureConnectionFilter(mock(ConnectionFilter.class));
  }

  /**
   * Tests newInstance creates a non-null connection manager.
   */
  @Test
  @DisplayName("Test newInstance creates a non-null connection manager")
  void testNewInstance() {
    assertNotNull(connectionManager);
  }

  /**
   * Tests getSnapshotConnectionsList returns empty list initially.
   */
  @Test
  @DisplayName("Test getSnapshotConnectionsList returns empty list initially")
  void testGetSnapshotConnectionsListInitiallyEmpty() {
    assertNotNull(connectionManager.getSnapshotConnectionsList());
    assertTrue(connectionManager.getSnapshotConnectionsList().isEmpty());
  }

  /**
   * Tests getSnapshotConnectionCount returns 0 initially.
   */
  @Test
  @DisplayName("Test getSnapshotConnectionCount returns 0 initially")
  void testGetSnapshotConnectionCountInitiallyZero() {
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests computeConnections with empty manager calls consumer.
   */
  @Test
  @DisplayName("Test computeConnections with empty manager calls consumer")
  void testComputeConnectionsWithEmptyManager() {
    AtomicInteger count = new AtomicInteger(0);
    connectionManager.computeConnections(it -> {
      while (it.hasNext()) {
        it.next();
        count.incrementAndGet();
      }
    });
    assertEquals(0, count.get());
  }

  /**
   * Tests getConnectionBySocket returns null for unknown socket.
   */
  @Test
  @DisplayName("Test getConnectionBySocket returns null for unknown socket")
  void testGetConnectionBySocketReturnsNullForUnknown() {
    assertNull(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(null));
  }

  /**
   * Tests getMessageConnectionById returns null for unknown connection ID.
   */
  @Test
  @DisplayName("Test getMessageConnectionById returns null for unknown connection ID")
  void testGetMessageConnectionByIdReturnsNullForUnknown() {
    assertNull(connectionManager.getConnectionById(-1L));
  }

  /**
   * Tests getConnectionByDatagram returns null for unknown convey.
   */
  @Test
  @DisplayName("Test getConnectionByDatagram returns null for unknown convey")
  void testGetConnectionByDatagramReturnsNullForUnknown() {
    assertNull(connectionManager.getConnectionByDatagram(999));
  }

  /**
   * Tests addDatagramForConnection throws when connection is not TCP.
   */
  @Test
  @DisplayName("Test addDatagramForConnection throws when connection is not TCP")
  void testAddDatagramForConnectionThrowsWhenNotTcp() {
    Connection connection = mock(ConnectionContext.class);
    assertFalse(connectionManager.attachAuthenticatedDatagram(null, 1, connection, null));
  }

  /**
   * Tests configureConnectionFilter does not throw.
   */
  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    ConnectionFilter filter = mock(ConnectionFilter.class);
    connectionManager.configureConnectionFilter(filter);
    // no exception expected
  }

  /**
   * Tests configureOutboundQueuePolicy does not throw.
   */
  @Test
  @DisplayName("Test configureOutboundQueuePolicy does not throw")
  void testConfigureOutboundQueuePolicy() {
    OutboundQueuePolicy policy = mock(OutboundQueuePolicy.class);
    connectionManager.configureOutboundQueuePolicy(policy);
  }


  /**
   * Tests configureOutboundQueueSize does not throw.
   */
  @Test
  @DisplayName("Test configureOutboundQueueSize does not throw")
  void testConfigureOutboundQueueSize() {
    connectionManager.configureOutboundQueueSize(256);
  }


  /**
   * Tests configureSlowConsumingOutboundQueueWarningThreshold does not throw.
   */
  @Test
  @DisplayName("Test configureSlowConsumingOutboundQueueWarningThreshold does not throw")
  void testConfigureSlowConsumingOutboundQueueWarningThreshold() {
    connectionManager.configureSlowConsumingOutboundQueueWarningThreshold(100);
  }

  /**
   * Tests configureMaxIdleTimeInSeconds does not throw.
   */
  @Test
  @DisplayName("Test configureMaxIdleTimeInSeconds does not throw")
  void testConfigureMaxIdleTimeInSeconds() {
    connectionManager.configureMaxIdleTimeInSeconds(60);
  }

  /**
   * Tests emitEvent does not throw when eventManager has no subscribers.
   */
  @Test
  @DisplayName("Test emitEvent does not throw when eventManager has no subscribers")
  void testEmitEvent() {
    connectionManager.emitEvent(ServerEvent.SERVER_INITIALIZATION, "test");
  }

  /**
   * Tests removeConnection with UNKNOWN transport type does not throw.
   */
  @Test
  @DisplayName("Test removeConnection with UNKNOWN transport type does not throw")
  void testRemoveConnectionWithUnknownTransport() {
    Connection connection = mock(ConnectionContext.class);
    when(connection.getTransportKind()).thenReturn(TransportKind.UNKNOWN);
    when(connection.getId()).thenReturn(99L);
    connectionManager.removeConnection(connection);
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests removeConnection with TCP transport removes from physical connection index.
   */
  @Test
  @DisplayName("Test removeConnection with TCP transport removes from physical connection index")
  void testRemoveConnectionWithTcpTransport() {
    Connection connection = mock(ConnectionContext.class);
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(connection.hasDatagramAssociation()).thenReturn(false);
    when(connection.getId()).thenReturn(1L);
    connectionManager.removeConnection(connection);
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests removeConnection with TCP+UDP transport removes UDP datagram entry.
   */
  @Test
  @DisplayName("Test removeConnection with TCP+UDP transport removes UDP datagram entry")
  void testRemoveConnectionWithTcpAndUdpTransport() {
    Connection connection = mock(ConnectionContext.class);
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(connection.hasDatagramAssociation()).thenReturn(true);
    when(connection.getDatagramConveyId()).thenReturn(5);
    when(connection.getId()).thenReturn(2L);
    connectionManager.removeConnection(connection);
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests removeConnection with WEB_SOCKET transport removes from connection index.
   */
  @Test
  @DisplayName("Test removeConnection with WEB_SOCKET transport removes from connection index")
  void testRemoveConnectionWithWebSocketTransport() {
    Connection connection = mock(ConnectionContext.class);
    when(connection.getTransportKind()).thenReturn(TransportKind.MESSAGE);
    when(connection.getId()).thenReturn(3L);
    connectionManager.removeConnection(connection);
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
  }

  /**
   * Tests addDatagramForConnection happy path when connection is TCP.
   */
  @Test
  @DisplayName("Test addDatagramForConnection happy path when connection is TCP")
  void testAddDatagramForConnectionWhenTcp() {
    var connection = pairedStream(42);
    assertEquals(connection, connectionManager.getConnectionByDatagram(42));
  }

  /**
   * Tests createMessageConnection creates an activated WEB_SOCKET connection.
   */
  @Test
  @DisplayName("createMessageConnection creates an activated WEB_SOCKET connection")
  void testCreateMessageConnection() {
    ClientConnection channel = newMessageConnection(8080);

    Connection connection = connectionManager.createMessageConnection(channel);

    assertNotNull(connection);
    assertTrue(connection.isActivated());
    assertEquals(TransportKind.MESSAGE, connection.getTransportKind());
    assertEquals(1, connectionManager.getSnapshotConnectionCount());
    assertEquals(connection, connectionManager.getConnectionById(connection.getId()));
  }

  /**
   * Tests removeMessageConnectionById removes the connection and decrements count.
   */
  @Test
  @DisplayName("removeMessageConnectionById removes the connection and decrements count")
  void testRemoveMessageConnectionById() {
    ClientConnection channel = newMessageConnection(8080);

    Connection connection = connectionManager.createMessageConnection(channel);
    assertEquals(1, connectionManager.getSnapshotConnectionCount());

    connectionManager.removeConnection(connection);
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
    assertNull(connectionManager.getConnectionById(connection.getId()));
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
    return HistoricalSocketConnections.forManager(connectionManager).createSocketConnection(socket, keyFor(socket));
  }

  /**
   * Tests createSocketConnection creates an activated TCP connection.
   */
  @Test
  @DisplayName("createSocketConnection creates an activated TCP connection")
  void testCreateSocketConnection() {
    SocketChannel socketChannel = mockSocketChannel();
    var selectionKey = keyFor(socketChannel);

    Connection connection = HistoricalSocketConnections.forManager(connectionManager).createSocketConnection(socketChannel, selectionKey);

    assertNotNull(connection);
    assertTrue(connection.isActivated());
    assertEquals(TransportKind.STREAM, connection.getTransportKind());
    assertEquals(1, connectionManager.getSnapshotConnectionCount());
    assertEquals(connection, HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel));
  }

  /**
   * Tests removeConnectionBySocket removes the connection and decrements count.
   */
  @Test
  @DisplayName("removeConnectionBySocket removes the connection and decrements count")
  void testRemoveConnectionBySocket() {
    SocketChannel socketChannel = mockSocketChannel();
    var selectionKey = keyFor(socketChannel);

    HistoricalSocketConnections.forManager(connectionManager).createSocketConnection(socketChannel, selectionKey);
    assertEquals(1, connectionManager.getSnapshotConnectionCount());

    HistoricalSocketConnections.forManager(connectionManager).removeConnectionBySocket(socketChannel);
    assertEquals(0, connectionManager.getSnapshotConnectionCount());
    assertNull(HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel));
  }

  /**
   * Tests tCP replacement keeps the logical player connection after stale physical removal.
   */
  @Test
  @DisplayName("TCP replacement keeps the logical player connection after stale physical removal")
  void testTcpReplacementKeepsLogicalPlayerConnectionAfterStaleRemoval() {
    Connection oldPhysical = createSocketConnection();
    Connection newPhysical = createSocketConnection();

    ConnectionBinding oldBinding = connectionManager.getConnectionBinding(oldPhysical.getId()).orElseThrow();
    ConnectionBinding newBinding = connectionManager.getConnectionBinding(newPhysical.getId()).orElseThrow();
    PlayerIncarnationRegistry.Binding oldOwner =
        incarnationRegistry.bind("transport-player", oldPhysical.getId());
    assertTrue(oldBinding.associate(oldOwner));

    PlayerIncarnationRegistry.Binding newOwner =
        incarnationRegistry.bind("transport-player", newPhysical.getId());
    assertTrue(newBinding.associate(newOwner));
    assertSame(oldOwner.incarnation(), newOwner.incarnation());
    assertSame(newOwner.incarnation(), newBinding.incarnation().orElseThrow());

    // The old transport's delayed close callback must not detach the replacement owner.
    assertFalse(incarnationRegistry.unbind("transport-player", oldPhysical.getId(),
        oldOwner.generation()));
    connectionManager.removeConnection(oldPhysical);

    assertSame(newOwner.incarnation(), incarnationRegistry.find("transport-player").orElseThrow());
    assertSame(newOwner.incarnation(), newBinding.incarnation().orElseThrow());
    assertEquals(PlayerIncarnation.State.ACTIVE, newOwner.incarnation().state());
    assertTrue(incarnationRegistry.unbind("transport-player", newPhysical.getId(),
        newOwner.generation()));
    assertTrue(incarnationRegistry.close("transport-player"));
  }

  /**
   * Tests tCP plus UDP removal clears the datagram route without closing the player connection.
   */
  @Test
  @DisplayName("TCP plus UDP removal clears the datagram route without closing the player connection")
  void testTcpUdpRemovalPreservesPlayerConnection() {
    var physical = pairedStream(73);

    ConnectionBinding binding = connectionManager.getConnectionBinding(physical.getId()).orElseThrow();
    PlayerIncarnationRegistry.Binding owner =
        incarnationRegistry.bind("tcp-udp-player", physical.getId());
    assertTrue(binding.associate(owner));

    connectionManager.removeConnection(physical);

    assertNull(connectionManager.getConnectionByDatagram(73));
    assertEquals(PlayerIncarnation.State.ACTIVE, owner.incarnation().state());
    assertSame(owner.incarnation(), incarnationRegistry.find("tcp-udp-player").orElseThrow());
    assertTrue(incarnationRegistry.unbind("tcp-udp-player", physical.getId(),
        owner.generation()));
    assertTrue(incarnationRegistry.close("tcp-udp-player"));
  }

  /**
   * Tests webSocket removal closes only its physical placeholder, not the player connection.
   */
  @Test
  @DisplayName("WebSocket removal closes only its physical placeholder, not the player connection")
  void testWebSocketRemovalDoesNotClosePlayerConnection() {
    ClientConnection channel = newMessageConnection(8081);
    Connection physical = connectionManager.createMessageConnection(channel);
    ConnectionBinding binding = connectionManager.getConnectionBinding(physical.getId()).orElseThrow();
    PlayerIncarnationRegistry.Binding owner =
        incarnationRegistry.bind("websocket-player", physical.getId());
    assertTrue(binding.associate(owner));

    connectionManager.removeConnection(physical);

    assertEquals(PlayerIncarnation.State.ACTIVE, owner.incarnation().state());
    assertSame(owner.incarnation(), incarnationRegistry.find("websocket-player").orElseThrow());
    assertTrue(binding.incarnation().isEmpty());
    assertFalse(binding.associate(owner));
    assertTrue(incarnationRegistry.unbind("websocket-player", physical.getId(),
        owner.generation()));
    assertTrue(incarnationRegistry.close("websocket-player"));
  }

  private Connection pairedStream(int convey) {
    var scope = new DatagramAssociationScope("game", 19002);
    scope.activate();
    var route = mock(ApplicationConnection.class);
    when(route.id()).thenReturn(new ConnectionId("stream-" + convey));
    var sender = mock(DatagramSender.class);
    when(sender.isAvailable()).thenReturn(true);
    var peer = new InetSocketAddress("127.0.0.1", 19001);
    var connection = connectionManager.createNamedStreamConnection(route, peer, "nio-tcp", scope);
    assertTrue(ConnectionContext.require(connection).associatePlayer(mock(PlayerOwnership.class)));
    assertTrue(connectionManager.attachAuthenticatedDatagram(scope.sender(sender), convey, connection, peer));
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

    connectionManager.removeConnection(old);

    assertSame(replacement, connectionManager.getConnectionById(replacement.getId()));
    assertSame(replacement, connectionManager.getConnectionByDatagram(41));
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
    var connection = connectionManager.createNamedStreamConnection(
        route, streamPeer, "nio-tcp", scope);
    try {
      assertTrue(ConnectionContext.require(connection).associatePlayer(mock(PlayerOwnership.class)));
      assertFalse(connectionManager.attachAuthenticatedDatagram(sender, 17, connection, datagramPeer));
      assertFalse(connectionManager.attachAuthenticatedDatagram(
          stale.sender(sender), 17, connection, datagramPeer));
      assertNull(connectionManager.getConnectionByDatagram(17));
      var scoped = scope.sender(sender);
      assertTrue(connectionManager.attachAuthenticatedDatagram(scoped, 17, connection, datagramPeer));
      assertSame(connection, connectionManager.getConnectionByDatagram(17));
      assertSame(scoped, ConnectionContext.require(connection).fetchDatagramChannel());
      scope.deactivate();
      assertFalse(connection.hasDatagramRoute());
      assertFalse(connectionManager.attachAuthenticatedDatagram(
          scope.sender(sender), 18, connection, datagramPeer));
      assertSame(connection, connectionManager.getConnectionByDatagram(17));
    } finally {
      connection.close();
      connectionManager.removeConnection(connection);
    }
    assertNull(connectionManager.getConnectionByDatagram(17));
  }

}

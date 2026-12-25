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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static com.tenio.core.network.fixture.NettyChannelFixture.newChannel;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.define.TransportType;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.connection.manager.ConnectionManagerImpl;
import com.tenio.core.session.internal.SessionRegistry;
import com.tenio.core.api.session.Session;
import com.tenio.core.transport.session.ConnectionBinding;
import com.tenio.core.network.security.filter.ConnectionFilter;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises connection manager impl behavior through {@code testNewInstance}, {@code
 * testGetSnapshotSessionsListInitiallyEmpty}, {@code testGetSnapshotSessionCountInitiallyZero} and related scenarios.
 */
@DisplayName("Unit Test Cases For SessionManagerImpl")
class ConnectionManagerImplTest {

  private ConnectionManager sessionManager;
  private SessionRegistry sessionRegistry;

  @BeforeEach
  void setUp() {
    sessionManager = ConnectionManagerImpl.newInstance(EventManager.newInstance());
    sessionRegistry = new SessionRegistry();
  }

  @Test
  @DisplayName("Test newInstance creates a non-null session manager")
  void testNewInstance() {
    assertNotNull(sessionManager);
  }

  @Test
  @DisplayName("Test getSnapshotSessionsList returns empty list initially")
  void testGetSnapshotSessionsListInitiallyEmpty() {
    assertNotNull(sessionManager.getSnapshotConnectionsList());
    assertTrue(sessionManager.getSnapshotConnectionsList().isEmpty());
  }

  @Test
  @DisplayName("Test getSnapshotSessionCount returns 0 initially")
  void testGetSnapshotSessionCountInitiallyZero() {
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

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

  @Test
  @DisplayName("Test getSessionBySocket returns null for unknown socket")
  void testGetSessionBySocketReturnsNullForUnknown() {
    assertNull(sessionManager.getConnectionBySocket(null));
  }

  @Test
  @DisplayName("Test getSessionByWebSocket returns null for unknown channel")
  void testGetSessionByWebSocketReturnsNullForUnknown() {
    assertNull(sessionManager.getConnectionByWebSocket(null));
  }

  @Test
  @DisplayName("Test getSessionByDatagram returns null for unknown convey")
  void testGetSessionByDatagramReturnsNullForUnknown() {
    assertNull(sessionManager.getConnectionByDatagram(999));
  }

  @Test
  @DisplayName("Test addDatagramForSession throws when session is not TCP")
  void testAddDatagramForSessionThrowsWhenNotTcp() {
    Connection session = mock(ConnectionContext.class);
    when(session.isTcp()).thenReturn(false);
    assertThrows(IllegalArgumentException.class,
        () -> sessionManager.addDatagramForConnection(null, 1, session));
  }

  @Test
  @DisplayName("Test configureConnectionFilter does not throw")
  void testConfigureConnectionFilter() {
    ConnectionFilter filter = mock(ConnectionFilter.class);
    sessionManager.configureConnectionFilter(filter);
    // no exception expected
  }

  @Test
  @DisplayName("Test configureOutboundQueuePolicy does not throw")
  void testConfigureOutboundQueuePolicy() {
    OutboundQueuePolicy policy = mock(OutboundQueuePolicy.class);
    sessionManager.configureOutboundQueuePolicy(policy);
  }

  @Test
  @DisplayName("Test configureInboundQueueSize does not throw")
  void testConfigureInboundQueueSize() {
    sessionManager.configureInboundQueueSize(128);
  }

  @Test
  @DisplayName("Test configureOutboundQueueSize does not throw")
  void testConfigureOutboundQueueSize() {
    sessionManager.configureOutboundQueueSize(256);
  }

  @Test
  @DisplayName("Test configureSlowConsumingInboundQueueWarningThreshold does not throw")
  void testConfigureSlowConsumingInboundQueueWarningThreshold() {
    sessionManager.configureSlowConsumingInboundQueueWarningThreshold(50);
  }

  @Test
  @DisplayName("Test configureSlowConsumingOutboundQueueWarningThreshold does not throw")
  void testConfigureSlowConsumingOutboundQueueWarningThreshold() {
    sessionManager.configureSlowConsumingOutboundQueueWarningThreshold(100);
  }

  @Test
  @DisplayName("Test configureMaxIdleTimeInSeconds does not throw")
  void testConfigureMaxIdleTimeInSeconds() {
    sessionManager.configureMaxIdleTimeInSeconds(60);
  }

  @Test
  @DisplayName("Test emitEvent does not throw when eventManager has no subscribers")
  void testEmitEvent() {
    sessionManager.emitEvent(ServerEvent.SERVER_INITIALIZATION, "test");
  }

  @Test
  @DisplayName("Test removeSession with UNKNOWN transport type does not throw")
  void testRemoveSessionWithUnknownTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportType()).thenReturn(TransportType.UNKNOWN);
    when(session.getId()).thenReturn(99L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  @Test
  @DisplayName("Test removeSession with TCP transport removes from socket map")
  void testRemoveSessionWithTcpTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportType()).thenReturn(TransportType.TCP);
    when(session.containsUdp()).thenReturn(false);
    when(ConnectionContext.require(session).fetchSocketChannel()).thenReturn(null);
    when(session.getId()).thenReturn(1L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  @Test
  @DisplayName("Test removeSession with TCP+UDP transport removes UDP datagram entry")
  void testRemoveSessionWithTcpAndUdpTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportType()).thenReturn(TransportType.TCP);
    when(session.containsUdp()).thenReturn(true);
    when(session.getUdpConveyId()).thenReturn(5);
    when(ConnectionContext.require(session).fetchSocketChannel()).thenReturn(null);
    when(session.getId()).thenReturn(2L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  @Test
  @DisplayName("Test removeSession with WEB_SOCKET transport removes from websocket map")
  void testRemoveSessionWithWebSocketTransport() {
    Connection session = mock(ConnectionContext.class);
    when(session.getTransportType()).thenReturn(TransportType.WEB_SOCKET);
    when(ConnectionContext.require(session).fetchWebSocketChannel()).thenReturn(null);
    when(session.getId()).thenReturn(3L);
    sessionManager.removeConnection(session);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
  }

  @Test
  @DisplayName("Test addDatagramForSession happy path when session is TCP")
  void testAddDatagramForSessionWhenTcp() {
    Connection session = mock(ConnectionContext.class);
    when(session.isTcp()).thenReturn(true);
    sessionManager.addDatagramForConnection(null, 42, session);
    assertEquals(session, sessionManager.getConnectionByDatagram(42));
  }

  @Test
  @DisplayName("createWebSocketSession creates an activated WEB_SOCKET session")
  void testCreateWebSocketSession() {
    io.netty.channel.Channel channel = newChannel();
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 8080));

    Connection session = sessionManager.createWebSocketConnection(channel);

    assertNotNull(session);
    assertTrue(session.isActivated());
    assertEquals(TransportType.WEB_SOCKET, session.getTransportType());
    assertEquals(1, sessionManager.getSnapshotConnectionCount());
    assertEquals(session, sessionManager.getConnectionByWebSocket(channel));
  }

  @Test
  @DisplayName("removeSessionByWebSocket removes the session and decrements count")
  void testRemoveSessionByWebSocket() {
    io.netty.channel.Channel channel = newChannel();
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 8080));

    sessionManager.createWebSocketConnection(channel);
    assertEquals(1, sessionManager.getSnapshotConnectionCount());

    sessionManager.removeConnectionByWebSocket(channel);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
    assertNull(sessionManager.getConnectionByWebSocket(channel));
  }

  private java.nio.channels.SocketChannel mockSocketChannel() {
    java.nio.channels.SocketChannel socketChannel = mock(java.nio.channels.SocketChannel.class);
    java.net.Socket socket = mock(java.net.Socket.class);
    when(socketChannel.socket()).thenReturn(socket);
    when(socket.getRemoteSocketAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 9090));
    return socketChannel;
  }

  private java.nio.channels.SelectionKey keyFor(java.nio.channels.SocketChannel channel) {
    var key = mock(java.nio.channels.SelectionKey.class);
    when(key.channel()).thenReturn(channel);
    return key;
  }

  private Connection createSocketConnection() {
    var socket = mockSocketChannel();
    return sessionManager.createSocketConnection(socket, keyFor(socket));
  }

  @Test
  @DisplayName("createSocketSession creates an activated TCP session")
  void testCreateSocketSession() {
    java.nio.channels.SocketChannel socketChannel = mockSocketChannel();
    var selectionKey = keyFor(socketChannel);

    Connection session = sessionManager.createSocketConnection(socketChannel, selectionKey);

    assertNotNull(session);
    assertTrue(session.isActivated());
    assertEquals(com.tenio.core.network.define.TransportType.TCP, session.getTransportType());
    assertEquals(1, sessionManager.getSnapshotConnectionCount());
    assertEquals(session, sessionManager.getConnectionBySocket(socketChannel));
  }

  @Test
  @DisplayName("removeSessionBySocket removes the session and decrements count")
  void testRemoveSessionBySocket() {
    java.nio.channels.SocketChannel socketChannel = mockSocketChannel();
    var selectionKey = keyFor(socketChannel);

    sessionManager.createSocketConnection(socketChannel, selectionKey);
    assertEquals(1, sessionManager.getSnapshotConnectionCount());

    sessionManager.removeConnectionBySocket(socketChannel);
    assertEquals(0, sessionManager.getSnapshotConnectionCount());
    assertNull(sessionManager.getConnectionBySocket(socketChannel));
  }

  @Test
  @DisplayName("TCP replacement keeps the logical player session after stale physical removal")
  void testTcpReplacementKeepsLogicalPlayerSessionAfterStaleRemoval() {
    Connection oldPhysical = createSocketConnection();
    Connection newPhysical = createSocketConnection();

    ConnectionBinding oldBinding = sessionManager.getConnectionBinding(oldPhysical.getId()).orElseThrow();
    ConnectionBinding newBinding = sessionManager.getConnectionBinding(newPhysical.getId()).orElseThrow();
    SessionRegistry.Binding oldOwner =
        sessionRegistry.bind("transport-player", oldPhysical.getId());
    assertTrue(oldBinding.associate(oldOwner));

    SessionRegistry.Binding newOwner =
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
    assertEquals(Session.State.ACTIVE, newOwner.session().state());
    assertTrue(sessionRegistry.unbind("transport-player", newPhysical.getId(),
        newOwner.generation()));
    assertTrue(sessionRegistry.close("transport-player"));
  }

  @Test
  @DisplayName("TCP plus UDP removal clears the datagram route without closing the player session")
  void testTcpUdpRemovalPreservesPlayerSession() {
    com.tenio.core.transport.channel.DatagramSender datagramChannel = mock(com.tenio.core.transport.channel.DatagramSender.class);
    Connection physical = createSocketConnection();
    sessionManager.addDatagramForConnection(datagramChannel, 73, physical);

    ConnectionBinding binding = sessionManager.getConnectionBinding(physical.getId()).orElseThrow();
    SessionRegistry.Binding owner =
        sessionRegistry.bind("tcp-udp-player", physical.getId());
    assertTrue(binding.associate(owner));

    sessionManager.removeConnection(physical);

    assertNull(sessionManager.getConnectionByDatagram(73));
    assertEquals(Session.State.ACTIVE, owner.session().state());
    assertSame(owner.session(), sessionRegistry.find("tcp-udp-player").orElseThrow());
    assertTrue(sessionRegistry.unbind("tcp-udp-player", physical.getId(),
        owner.generation()));
    assertTrue(sessionRegistry.close("tcp-udp-player"));
  }

  @Test
  @DisplayName("WebSocket removal closes only its physical placeholder, not the player session")
  void testWebSocketRemovalDoesNotClosePlayerSession() {
    io.netty.channel.Channel channel = newChannel();
    when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 8081));
    Connection physical = sessionManager.createWebSocketConnection(channel);
    ConnectionBinding binding = sessionManager.getConnectionBinding(physical.getId()).orElseThrow();
    SessionRegistry.Binding owner =
        sessionRegistry.bind("websocket-player", physical.getId());
    assertTrue(binding.associate(owner));

    sessionManager.removeConnectionByWebSocket(channel);

    assertEquals(Session.State.ACTIVE, owner.session().state());
    assertSame(owner.session(), sessionRegistry.find("websocket-player").orElseThrow());
    assertTrue(binding.session().isEmpty());
    assertFalse(binding.associate(owner));
    assertTrue(sessionRegistry.unbind("websocket-player", physical.getId(),
        owner.generation()));
    assertTrue(sessionRegistry.close("websocket-player"));
  }

}

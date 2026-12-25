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

package com.tenio.core.network.entity.connection.manager;

import com.tenio.core.transport.channel.ReliableStreamRegistration;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.implement.ConnectionImpl;
import com.tenio.core.network.security.filter.ConnectionFilter;
import io.netty.channel.Channel;
import com.tenio.core.transport.netty.NettyClientConnectionBridge;
import com.tenio.core.transport.nio.NioTcpTransportConnection;
import com.tenio.core.transport.api.DefaultClientConnection;
import com.tenio.core.transport.session.ConnectionBinding;
import com.tenio.core.transport.staging.StagedTcpPacketEndpoint.ApplicationConnection;
import com.tenio.core.transport.api.ClientConnection;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.net.SocketAddress;
import com.tenio.core.transport.channel.DatagramSender;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.LongConsumer;

/**
 * Maintains the physical connection indexes and retires provider bindings.
 *
 * @see ConnectionManager
 *
 * @since 2.0.0
 */
public final class ConnectionManagerImpl extends AbstractManager implements ConnectionManager {

  private final Map<Long, Connection> sessionByIds;
  private final Map<SocketChannel, Connection> sessionBySockets;
  private final Map<Channel, Connection> sessionByWebSockets;
  private final Map<Integer, Connection> sessionByDatagrams;
  private final ReentrantReadWriteLock lock;
  private final Map<Long, ConnectionBinding> bindingsByConnectionId;
  private final NettyClientConnectionBridge nettyConnectionBridge;
  private volatile List<Connection> snapshotSessionsList;
  private volatile int snapshotSessionCount;
  private OutboundQueuePolicy outboundQueuePolicy;
  private ConnectionFilter connectionFilter;
  private int inboundQueueSize;
  private int outboundQueueSize;
  private int slowConsumingInboundQueueWarningThreshold;
  private int slowConsumingOutboundQueueWarningThreshold;
  private int maxIdleTimeInSeconds;
  private volatile boolean monitoring;
  private volatile OperationalHistory history;
  private LongConsumer onConnectionRemoved;

  private ConnectionManagerImpl(EventManager eventManager) {
    super(eventManager);
    sessionByIds = new HashMap<>();
    sessionBySockets = new HashMap<>();
    sessionByWebSockets = new HashMap<>();
    sessionByDatagrams = new HashMap<>();
    lock = new ReentrantReadWriteLock();
    bindingsByConnectionId = new HashMap<>();
    nettyConnectionBridge = new NettyClientConnectionBridge();
    snapshotSessionsList = new ArrayList<>();
    inboundQueueSize = DEFAULT_MAX_INBOUND_QUEUE_SIZE;
    outboundQueueSize = DEFAULT_MAX_OUTBOUND_QUEUE_SIZE;
    slowConsumingInboundQueueWarningThreshold = DEFAULT_SLOW_CONSUMING_INBOUND_QUEUE_WARNING_THRESHOLD;
    slowConsumingOutboundQueueWarningThreshold = DEFAULT_SLOW_CONSUMING_OUTBOUND_QUEUE_WARNING_THRESHOLD;
  }

  /**
   * Creates a new instance of the session manager.
   *
   * @param eventManager the instance of {@link EventManager}
   * @return a new instance of {@link ConnectionManager}
   */
  public static ConnectionManager newInstance(EventManager eventManager) {
    return new ConnectionManagerImpl(eventManager);
  }

  @Override
  public void computeConnections(Consumer<Iterator<Connection>> onComputed) {
    List<Connection> sessions;
    lock.readLock().lock();
    try {
      sessions = new ArrayList<>(sessionByIds.values());
    } finally {
      lock.readLock().unlock();
    }
    onComputed.accept(sessions.iterator());
  }

  @Override
  public Connection createSocketConnection(SocketChannel socketChannel, SelectionKey selectionKey) {
    return createSocketConnection(socketChannel, selectionKey, null);
  }

  @Override
  public Connection createSocketConnection(SocketChannel socketChannel, SelectionKey selectionKey,
                                     ReliableStreamRegistration registration) {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureSocketChannel(socketChannel, selectionKey);
    if (registration != null) {
      ConnectionContext.require(session).attachReliableStreamRegistration(registration);
    }
    configureSession(session);
    registerConnectionBinding(session, new DefaultClientConnection(
        "nio-tcp", new NioTcpTransportConnection(socketChannel, selectionKey)));
    lock.writeLock().lock();
    try {
      sessionByIds.put(session.getId(), session);
      sessionBySockets.put(ConnectionContext.require(session).fetchSocketChannel(), session);
      updateSnapshot();
      ConnectionContext.require(session).activate();
    } finally {
      lock.writeLock().unlock();
    }
    return session;
  }

  @Override
  public Connection createStagedTcpConnection(ApplicationConnection route, InetSocketAddress remote) {
    return createProviderTcp(route, remote, true, "staged-tcp");
  }

  @Override
  public Connection createConfiguredTcpConnection(ApplicationConnection route, InetSocketAddress remote,
      String providerId) {
    return createProviderTcp(route, remote, false, providerId);
  }

  private Connection createProviderTcp(ApplicationConnection route, InetSocketAddress remote, boolean localOnly,
      String providerId) {
    if (connectionFilter == null || remote == null || remote.getAddress() == null
        || (localOnly && !remote.getAddress().isLoopbackAddress())) {
      throw new IllegalArgumentException("Provider TCP requires an active filter and permitted peer");
    }
    String address = remote.getAddress().getHostAddress();
    var session = ConnectionImpl.newProviderTcp(route, remote, localOnly);
    connectionFilter.validateAndAddAddress(address);
    boolean registered = false;
    try {
      configureSession(session);
      registerConnectionBinding(session, new DefaultClientConnection(
          providerId, new StagedConnectionAdapter(route, remote)));
      lock.writeLock().lock();
      try {
        sessionByIds.put(session.getId(), session);
        registered = true;
        updateSnapshot();
        ConnectionContext.require(session).activate();
      } finally {
        lock.writeLock().unlock();
      }
      return session;
    } catch (RuntimeException | Error failure) {
      if (registered) {
        try {
          session.close();
        } catch (IOException | RuntimeException cleanup) {
          failure.addSuppressed(cleanup);
        }
      } else {
        retireConnectionBinding(session);
        connectionFilter.removeAddress(address);
      }
      throw failure;
    }
  }

  @Override
  public void removeConnectionBySocket(SocketChannel socketChannel) {
    Connection session = getConnectionBySocket(socketChannel);
    removeConnection(session);
  }

  @Override
  public Connection getConnectionBySocket(SocketChannel socketChannel) {
    lock.readLock().lock();
    try {
      return sessionBySockets.get(socketChannel);
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public void addDatagramForConnection(DatagramSender datagramChannel, int udpConvey, Connection session) {
    if (session.isStagedTcp()) {
      throw new IllegalArgumentException("Use authenticated staged UDP association");
    }
    if (!session.isTcp()) {
      throw new IllegalArgumentException(
          String.format("Unable to add UDP channel into a non-TCP session: %s", session));
    }
    lock.writeLock().lock();
    try {
      ConnectionContext.require(session).configureDatagramChannel(datagramChannel, udpConvey);
      sessionByDatagrams.put(udpConvey, session);
    } finally {
      lock.writeLock().unlock();
    }
  }

  @Override
  public boolean addStagedDatagramForConnection(DatagramSender datagramChannel, int udpConvey,
      Connection session, SocketAddress remote) {
    if (session == null || !session.isStagedTcp() || datagramChannel == null
        || !datagramChannel.isAvailable()
        || udpConvey < 0 || !DatagramAssociationPolicy.matchesPeer(session.getSocketRemoteAddress(), remote)
        || (ConnectionContext.require(session).isLocalStagingTcp()
            && !DatagramAssociationPolicy.matchesLoopbackPeer(session.getSocketRemoteAddress(), remote))) {
      return false;
    }
    lock.writeLock().lock();
    try {
      // Serialize attachment with removal, and reject reattachment and convey collisions.
      if (sessionByIds.get(session.getId()) != session || !session.isActivated()
          || !session.isAssociatedToPlayer(Connection.AssociatedState.DONE)
          || sessionByDatagrams.containsKey(udpConvey)
          || (session.containsUdp() && ConnectionContext.require(session).isLocalStagingTcp())) {
        return false;
      }
      if (session.containsUdp()) {
        // A primary NIO peer may authenticate a new UDP port. The old convey is retired.
        sessionByDatagrams.remove(session.getUdpConveyId(), session);
      }
      ConnectionContext.require(session).setDatagramRemoteAddress(remote);
      ConnectionContext.require(session).configureDatagramChannel(datagramChannel, udpConvey);
      sessionByDatagrams.put(udpConvey, session);
      return true;
    } finally {
      lock.writeLock().unlock();
    }
  }

  @Override
  public Connection getConnectionByDatagram(int udpConvey) {
    lock.readLock().lock();
    try {
      return sessionByDatagrams.get(udpConvey);
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public Connection getConnectionById(long id) {
    lock.readLock().lock();
    try {
      return sessionByIds.get(id);
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public void configureConnectionFilter(ConnectionFilter connectionFilter) {
    this.connectionFilter = connectionFilter;
  }

  @Override
  public Connection createMessageConnection(ClientConnection provider) {
    if (connectionFilter == null || provider == null
        || !(provider.remoteAddress().orElse(null) instanceof InetSocketAddress remote)
        || remote.getAddress() == null || provider.state() != ClientConnection.State.OPEN) {
      throw new IllegalArgumentException("Message provider requires an active filter and resolved peer");
    }
    String address = remote.getAddress().getHostAddress();
    var connection = ConnectionImpl.newProviderMessage(provider, remote);
    connectionFilter.validateAndAddAddress(address);
    boolean registered = false;
    try {
      configureSession(connection);
      registerConnectionBinding(connection, provider);
      lock.writeLock().lock();
      try {
        sessionByIds.put(connection.getId(), connection);
        registered = true;
        updateSnapshot();
        ConnectionContext.require(connection).activate();
      } finally {
        lock.writeLock().unlock();
      }
      return connection;
    } catch (RuntimeException | Error failure) {
      if (registered) {
        try {
          connection.close();
        } catch (IOException | RuntimeException cleanup) {
          failure.addSuppressed(cleanup);
        }
      } else {
        retireConnectionBinding(connection);
        connectionFilter.removeAddress(address);
      }
      throw failure;
    }
  }

  @Override
  public Connection createWebSocketConnection(Channel webSocketChannel) {
    Connection session = ConnectionImpl.newInstance();
    ConnectionContext.require(session).configureWebSocketChannel(webSocketChannel);
    configureSession(session);
    registerConnectionBinding(session, nettyConnectionBridge.attach(webSocketChannel));
    lock.writeLock().lock();
    try {
      sessionByIds.put(session.getId(), session);
      sessionByWebSockets.put(webSocketChannel, session);
      updateSnapshot();
      ConnectionContext.require(session).activate();
    } finally {
      lock.writeLock().unlock();
    }
    return session;
  }

  @Override
  public void removeConnectionByWebSocket(Channel webSocketChannel) {
    Connection session = getConnectionByWebSocket(webSocketChannel);
    removeConnection(session);
  }

  @Override
  public Connection getConnectionByWebSocket(Channel webSocketChannel) {
    lock.readLock().lock();
    try {
      return sessionByWebSockets.get(webSocketChannel);
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public void configureOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
    this.outboundQueuePolicy = outboundQueuePolicy;
  }

  @Override
  public void configureInboundQueueSize(int queueSize) {
    inboundQueueSize = queueSize;
  }

  @Override
  public void configureOutboundQueueSize(int queueSize) {
    outboundQueueSize = queueSize;
  }

  @Override
  public void configureSlowConsumingInboundQueueWarningThreshold(int threshold) {
    slowConsumingInboundQueueWarningThreshold = threshold;
  }

  @Override
  public void configureSlowConsumingOutboundQueueWarningThreshold(int threshold) {
    slowConsumingOutboundQueueWarningThreshold = threshold;
  }

  @Override
  public void removeConnection(Connection session) {
    if (session == null) {
      return;
    }
    lock.writeLock().lock();
    try {
      switch (session.getTransportType()) {
        case TCP -> {
          if (session.containsUdp()) {
            sessionByDatagrams.remove(session.getUdpConveyId());
            ConnectionContext.require(session).configureDatagramChannel(null, Connection.EMPTY_DATAGRAM_CONVEY_ID);
          }
          if (!session.isStagedTcp()) {
            sessionBySockets.remove(ConnectionContext.require(session).fetchSocketChannel());
          }
        }
        case WEB_SOCKET -> sessionByWebSockets.remove(ConnectionContext.require(session).fetchWebSocketChannel());
        default -> {
        }
      }
      sessionByIds.remove(session.getId());
      updateSnapshot();
    } finally {
      lock.writeLock().unlock();
    }
    retireConnectionBinding(session);
    if (onConnectionRemoved != null) {
      onConnectionRemoved.accept(session.getId());
    }
  }

  @Override
  public List<Connection> getSnapshotConnectionsList() {
    return snapshotSessionsList;
  }

  @Override
  public List<Connection> getConnectionsList() {
    lock.readLock().lock();
    try {
      return new ArrayList<>(sessionByIds.values());
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public int getSnapshotConnectionCount() {
    return snapshotSessionCount;
  }

  @Override
  public int getConnectionCount() {
    lock.readLock().lock();
    try {
      return sessionByIds.size();
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public void configureMaxIdleTimeInSeconds(int seconds) {
    maxIdleTimeInSeconds = seconds;
  }

  @Override
  public void onConnectionRemoved(LongConsumer listener) {
    onConnectionRemoved = listener;
  }

  @Override
  public void enableQueueMonitoring() {
    monitoring = true;
  }

  @Override
  public void setOperationalHistory(OperationalHistory history) {
    this.history = history;
  }

  @Override
  public OperationalHistory getOperationalHistory() {
    return history;
  }

  @Override
  public void emitEvent(ServerEvent event, Object... params) {
    eventManager.emit(event, params);
  }

  /** Returns the binding for a registered physical connection. */
  @Override
  public Optional<ConnectionBinding> getConnectionBinding(long connectionId) {
    lock.readLock().lock();
    try {
      return Optional.ofNullable(bindingsByConnectionId.get(connectionId));
    } finally {
      lock.readLock().unlock();
    }
  }

  private void registerConnectionBinding(Connection physicalConnection,
      ClientConnection providerConnection) {
    ConnectionBinding binding = new ConnectionBinding();
    if (providerConnection != null) {
      binding.bind(providerConnection);
    }
    lock.writeLock().lock();
    try {
      bindingsByConnectionId.put(physicalConnection.getId(), binding);
    } finally {
      lock.writeLock().unlock();
    }
  }

  private void retireConnectionBinding(Connection physicalConnection) {
    ConnectionBinding binding;
    lock.writeLock().lock();
    try {
      binding = bindingsByConnectionId.remove(physicalConnection.getId());
      if (binding == null) {
        return;
      }
      binding.retire();
    } finally {
      lock.writeLock().unlock();
    }
    if (physicalConnection.isStagedTcp()) {
      // The public facade observes the exact same physical retirement stage.
      binding.clientConnection().ifPresent(ClientConnection::closeAsync);
    }
  }

  private void updateSnapshot() {
    snapshotSessionsList = List.copyOf(sessionByIds.values());
    snapshotSessionCount = snapshotSessionsList.size();
  }

  private OutboundQueue configureNewOutboundQueue(Connection session) {
    var outboundQueue = OutboundQueueImpl.newInstance();
    var operationalHistory = history;
    boolean diagnostics = monitoring;
    if (diagnostics || operationalHistory != null) {
      outboundQueue.enableMonitoring(diagnostics, operationalHistory, session.getId(), String.valueOf(session.getTransportType()));
    }
    outboundQueue.configureMaxSize(outboundQueueSize);
    outboundQueue.configureOutboundQueuePolicy(outboundQueuePolicy);
    return outboundQueue;
  }

  private void configureSession(Connection session) {
    var context = ConnectionContext.require(session);
    context.configureConnectionManager(this);
    context.configureMaxInboundQueueSize(inboundQueueSize);
    if (monitoring) {
      context.enableInboundQueueMonitoring();
    }
    context.configureOutboundQueue(configureNewOutboundQueue(session));
    context.configureSlowConsumingInboundQueueWarningThreshold(slowConsumingInboundQueueWarningThreshold);
    context.configureSlowConsumingOutboundQueueWarningThreshold(slowConsumingOutboundQueueWarningThreshold);
    context.configureConnectionFilter(connectionFilter);
    ConnectionContext.require(session).configureMaxIdleTimeInSeconds(maxIdleTimeInSeconds);
  }
}

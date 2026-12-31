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

import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ConnectionImpl;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.DefaultClientConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.binding.ConnectionBinding;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Maintains the physical connection indexes and retires provider bindings.
 *
 * @see ConnectionManager
 *
 * @since 2.0.0
 */
public final class ConnectionManagerImpl extends AbstractManager implements ConnectionManager {

  private final Map<Long, ReliableConnection> connectionByIds;
  private final Map<Integer, ReliableConnection> connectionByDatagrams;
  private final ReentrantReadWriteLock lock;
  private final Map<Long, ConnectionBinding> bindingsByConnectionId;
  private volatile List<ReliableConnection> snapshotConnectionsList;
  private volatile int snapshotConnectionCount;
  private OutboundQueuePolicy outboundQueuePolicy;
  private ConnectionFilter connectionFilter;
  private int outboundQueueSize;
  private int maxIdleTimeInSeconds;
  private volatile boolean monitoring;
  private volatile OperationalHistory history;
  private LongConsumer onConnectionRemoved;

  private ConnectionManagerImpl(EventManager eventManager) {
    super(eventManager);
    connectionByIds = new HashMap<>();
    connectionByDatagrams = new HashMap<>();
    lock = new ReentrantReadWriteLock();
    bindingsByConnectionId = new HashMap<>();
    snapshotConnectionsList = new ArrayList<>();
    outboundQueueSize = DEFAULT_MAX_OUTBOUND_QUEUE_SIZE;
  }

  /**
   * Creates a new instance of the connection manager.
   *
   * @param eventManager the instance of {@link EventManager}
   * @return a new instance of {@link ConnectionManager}
   */
  public static ConnectionManager newInstance(EventManager eventManager) {
    return new ConnectionManagerImpl(eventManager);
  }

  @Override
  public void computeConnections(Consumer<Iterator<ReliableConnection>> onComputed) {
    List<ReliableConnection> connections;
    lock.readLock().lock();
    try {
      connections = new ArrayList<>(connectionByIds.values());
    } finally {
      lock.readLock().unlock();
    }
    onComputed.accept(connections.iterator());
  }

  @Override
  public ReliableConnection createNamedStreamConnection(ApplicationConnection route,
      InetSocketAddress remote, String providerId, DatagramAssociationScope scope) {
    return createProviderStream(route, remote, providerId,
        Objects.requireNonNull(scope, "scope"));
  }

  private ReliableConnection createProviderStream(ApplicationConnection route, InetSocketAddress remote,
      String providerId, DatagramAssociationScope scope) {
    if (connectionFilter == null || remote == null || remote.getAddress() == null) {
      throw new IllegalArgumentException("Provider stream requires an active filter and permitted peer");
    }
    String address = remote.getAddress().getHostAddress();
    var connection = ConnectionImpl.newProviderStream(route, remote, scope);
    var provider = new DefaultClientConnection(providerId, new StreamConnectionAdapter(route, remote));
    if (!validateAddress(provider, address)) {
      return null;
    }
    return registerAdmittedConnection(connection, provider);
  }

  @Override
  public Optional<DatagramConnection> attachAuthenticatedDatagram(DatagramSender datagramChannel, int datagramRoutingId,
      ReliableConnection connection, SocketAddress remote) {
    if (connection == null || !ConnectionContext.hasManagedReliable(connection) || datagramChannel == null
        || !datagramChannel.isAvailable()
        || !DatagramAssociationScope.matches(ConnectionContext.require(connection).namedReliableScope(),
            datagramChannel)
        || datagramRoutingId < 0 || !DatagramAssociationPolicy.matchesPeer(connection.getRemoteAddress(), remote)) {
      return Optional.empty();
    }
    lock.writeLock().lock();
    try {
      // Serialize attachment with removal, and reject reattachment and routing ID collisions.
      if (connectionByIds.get(connection.getId()) != connection || !connection.isActivated()
          || !connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)
          || connectionByDatagrams.containsKey(datagramRoutingId)
          || !DatagramAssociationScope.matches(ConnectionContext.require(connection).namedReliableScope(),
              datagramChannel)
          || connection.getDatagramConnection().isPresent()) {
        return Optional.empty();
      }

      var datagram = ConnectionContext.require(connection).attachDatagram(datagramChannel, datagramRoutingId, remote);
      connectionByDatagrams.put(datagramRoutingId, connection);
      return Optional.of(datagram);
    } finally {
      lock.writeLock().unlock();
    }
  }

  @Override
  public ReliableConnection getConnectionByDatagram(int datagramRoutingId) {
    lock.readLock().lock();
    try {
      return connectionByDatagrams.get(datagramRoutingId);
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public ReliableConnection getConnectionById(long id) {
    lock.readLock().lock();
    try {
      return connectionByIds.get(id);
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public void configureConnectionFilter(ConnectionFilter connectionFilter) {
    this.connectionFilter = connectionFilter;
  }

  @Override
  public ReliableConnection createMessageConnection(ClientConnection provider, DatagramAssociationScope scope) {
    if (connectionFilter == null || provider == null
        || !(provider.remoteAddress().orElse(null) instanceof InetSocketAddress remote)
        || remote.getAddress() == null || provider.state() != ClientConnection.State.OPEN) {
      throw new IllegalArgumentException("Message provider requires an active filter and resolved peer");
    }
    String address = remote.getAddress().getHostAddress();
    var connection = ConnectionImpl.newProviderMessage(provider, remote, scope);
    if (!validateAddress(provider, address)) {
      return null;
    }
    return registerAdmittedConnection(connection, provider);
  }

  /**
   * Publishes an already admitted physical connection with its exact provider facade.
   * The endpoint must reserve address-policy capacity before calling this method.
   * On failure registration and its address reservation are rolled back.
   *
   * @param connection configured, inactive physical connection
   * @param provider its exact physical provider facade
   * @return the activated runtime connection
   * @since 2.0.0
   */
  ReliableConnection registerAdmittedConnection(ReliableConnection connection, ClientConnection provider) {
    if (connection == null || provider == null || connection.isActivated()
        || !(connection.getRemoteAddress() instanceof InetSocketAddress remote)
        || remote.getAddress() == null) {
      throw new IllegalArgumentException("Fresh admitted connection and resolved peer required");
    }
    String address = remote.getAddress().getHostAddress();
    boolean registered = false;
    try {
      configureConnection(connection);
      registerConnectionBinding(connection, provider);
      lock.writeLock().lock();
      try {
        connectionByIds.put(connection.getId(), connection);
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
        if (connectionFilter != null) {
          connectionFilter.removeAddress(address);
        }
      }
      throw failure;
    }
  }

  /**
   * Validates and reserves an address, reporting policy refusal before registration.
   * Endpoints retire a rejected peer without publishing an application connection.
   */
  private boolean validateAddress(ClientConnection provider, String address) {
    var result = Objects.requireNonNull(connectionFilter.validateAndAddAddress(address));
    if (result == ConnectionEstablishedResult.SUCCESS) {
      return true;
    }
    var admission = ConnectionAdmission.refused(
        new ConnectionRefusal(provider.id(), provider.providerId(), provider.remoteAddress()), result);
    try {
      emitEvent(ServerEvent.CONNECTION_ESTABLISHED_RESULT, admission);
    } catch (RuntimeException | Error callbackFailure) {
      if (isErrorEnabled()) {
        error(callbackFailure, "ReliableConnection refusal observer failed");
      }
    }
    return false;
  }

  @Override
  public void configureOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
    this.outboundQueuePolicy = outboundQueuePolicy;
  }

  @Override
  public void configureOutboundQueueSize(int queueSize) {
    outboundQueueSize = queueSize;
  }

  @Override
  public void removeConnection(ReliableConnection connection) {
    if (connection == null) {
      return;
    }
    lock.writeLock().lock();
    try {
      connection.getDatagramConnection().ifPresent(datagram -> {
        connectionByDatagrams.remove(datagram.getRoutingId(), connection);
        ConnectionContext.require(connection).detachDatagram(datagram);
      });
      if (connectionByIds.get(connection.getId()) != connection) {
        return;
      }
      connectionByIds.remove(connection.getId());
      updateSnapshot();
    } finally {
      lock.writeLock().unlock();
    }
    retireConnectionBinding(connection);
    if (onConnectionRemoved != null) {
      onConnectionRemoved.accept(connection.getId());
    }
  }

  @Override
  public List<ReliableConnection> getSnapshotConnectionsList() {
    return snapshotConnectionsList;
  }

  @Override
  public List<ReliableConnection> getConnectionsList() {
    lock.readLock().lock();
    try {
      return new ArrayList<>(connectionByIds.values());
    } finally {
      lock.readLock().unlock();
    }
  }

  @Override
  public int getSnapshotConnectionCount() {
    return snapshotConnectionCount;
  }

  @Override
  public int getConnectionCount() {
    lock.readLock().lock();
    try {
      return connectionByIds.size();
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

  private void registerConnectionBinding(ReliableConnection physicalConnection,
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

  private void retireConnectionBinding(ReliableConnection physicalConnection) {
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
    if (ConnectionContext.hasManagedStream(physicalConnection)) {
      // The public facade observes the exact same physical retirement stage.
      binding.clientConnection().ifPresent(ClientConnection::closeAsync);
    }
  }

  private void updateSnapshot() {
    snapshotConnectionsList = List.copyOf(connectionByIds.values());
    snapshotConnectionCount = snapshotConnectionsList.size();
  }

  private OutboundQueue configureNewOutboundQueue(ReliableConnection connection) {
    var outboundQueue = OutboundQueueImpl.newInstance();
    var operationalHistory = history;
    boolean diagnostics = monitoring;
    if (diagnostics || operationalHistory != null) {
      outboundQueue.enableMonitoring(diagnostics, operationalHistory, connection.getId(), String.valueOf(connection.getTransportKind()));
    }
    outboundQueue.configureMaxSize(outboundQueueSize);
    outboundQueue.configureOutboundQueuePolicy(outboundQueuePolicy);
    return outboundQueue;
  }

  private void configureConnection(ReliableConnection connection) {
    var context = ConnectionContext.require(connection);
    context.configureConnectionManager(this);
    context.configureOutboundQueue(configureNewOutboundQueue(connection));
    context.configureConnectionFilter(connectionFilter);
    ConnectionContext.require(connection).configureMaxIdleTimeInSeconds(maxIdleTimeInSeconds);
  }
}

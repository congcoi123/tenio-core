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

import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.network.entity.connection.DatagramConnection;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.OutboundQueueBudget;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.binding.ConnectionBinding;
import com.tenio.core.transport.channel.DatagramSender;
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

/**
 * Manages physical connections and their transport-specific indexes. Connections are
 * owned by the runtime PlayerLifecycleManager independently of this manager.
 *
 * @since 2.0.0
 */
public final class ConnectionManager extends AbstractManager {

  /**
   * Default the maximum size value of an outbound queue.
   */
  public static final int DEFAULT_MAX_OUTBOUND_QUEUE_SIZE = 100;

  private final Map<Long, ReliableConnection> connectionByIds;
  private final Map<Integer, ReliableConnection> connectionByDatagrams;
  private final ReentrantReadWriteLock lock;
  private final Map<Long, ConnectionBinding> bindingsByConnectionId;
  private volatile List<ReliableConnection> snapshotConnectionsList;
  private volatile int snapshotConnectionCount;
  private OutboundQueuePolicy outboundQueuePolicy;
  private ConnectionFilter connectionFilter;
  private int outboundQueueSize;
  private final OutboundQueueBudget outboundBudget;
  private int outboundQueueBytes;
  private int maxIdleTimeInSeconds;
  private volatile boolean monitoring;
  private volatile OperationalHistory history;
  private LongConsumer onConnectionRemoved;

  /**
   * Creates the connection manager.
   *
   * @param eventManager the instance of {@link EventManager}
   */
  public ConnectionManager(EventManager eventManager) {
    super(eventManager);
    connectionByIds = new HashMap<>();
    connectionByDatagrams = new HashMap<>();
    lock = new ReentrantReadWriteLock();
    bindingsByConnectionId = new HashMap<>();
    snapshotConnectionsList = new ArrayList<>();
    outboundQueueSize = DEFAULT_MAX_OUTBOUND_QUEUE_SIZE;
    outboundBudget = new OutboundQueueBudget(
        OutboundQueueBudget.capacityForHeap(Runtime.getRuntime().maxMemory()));
    outboundQueueBytes = OutboundQueue.DEFAULT_QUEUE_BYTES;
  }


  /**
   * Ensures the calculation on the connection list is thread-safe.
   *
   * @param onComputed a {@link Consumer} to handle the logic
   * @since 0.6.6
   */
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

  /**
   * Registers a named reliable Stream connection with its exact listener scope.
   * @param route accepted provider connection
   * @param remote transport-observed peer address
   * @param providerId actual transport provider identifier
   * @param scope exact named listener identity, including unpaired listeners
   * @return activated physical connection, or null when the address is refused
   * @since 2.0.0
   */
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
    var connection = ManagedConnection.newProviderStream(route, remote, scope);
    var provider = new ClientConnection(providerId, new StreamConnectionAdapter(route, remote));
    if (!validateAddress(provider, address)) {
      return null;
    }
    return registerAdmittedConnection(connection, provider);
  }

  /**
   * Associates a datagram return path with the current authenticated managed reliable connection.
   * The default is disabled for connection managers without this capability.
   *
   * @param datagramChannel existing shared datagram sender
   * @param datagramRoutingId freshly issued routing identifier
   * @param connection current managed physical connection
   * @param remote proposed datagram peer
   * @return the exact committed companion, or empty when refused
   */
  public Optional<DatagramConnection> attachAuthenticatedDatagram(DatagramSender datagramChannel, int datagramRoutingId,
      ReliableConnection connection, SocketAddress remote) {
    if (connection == null || !ManagedConnection.hasManagedReliable(connection) || datagramChannel == null
        || !datagramChannel.isAvailable()
        || !DatagramAssociationScope.matches(ManagedConnection.require(connection).namedReliableScope(),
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
          || !DatagramAssociationScope.matches(ManagedConnection.require(connection).namedReliableScope(),
              datagramChannel)
          || connection.getDatagramConnection().isPresent()) {
        return Optional.empty();
      }

      var datagram = ManagedConnection.require(connection).attachDatagram(datagramChannel, datagramRoutingId, remote);
      connectionByDatagrams.put(datagramRoutingId, connection);
      return Optional.of(datagram);
    } finally {
      lock.writeLock().unlock();
    }
  }

  /**
   * Retrieves a connection by its authenticated datagram identifier.
   *
   * @param datagramRoutingId the Datagram channel routing ID, which is unique value generated by the server
   * @return a corresponding {@link ReliableConnection} instance if the connection is allowed to use the
   * datagram channel and the remote address is present, otherwise {@code null}
   */
  public ReliableConnection getConnectionByDatagram(int datagramRoutingId) {
    lock.readLock().lock();
    try {
      return connectionByDatagrams.get(datagramRoutingId);
    } finally {
      lock.readLock().unlock();
    }
  }

  /**
   * Looks up a connection by its ID.
   *
   * @param id the ID of the connection to find
   * @return the connection with the given ID, or {@code null} if no such connection is registered
   */
  public ReliableConnection getConnectionById(long id) {
    lock.readLock().lock();
    try {
      return connectionByIds.get(id);
    } finally {
      lock.readLock().unlock();
    }
  }

  /**
   * Sets an instance for the connection filter.
   *
   * @param connectionFilter an instance of {@link ConnectionFilter}
   */
  public void configureConnectionFilter(ConnectionFilter connectionFilter) {
    this.connectionFilter = connectionFilter;
  }

  /**
   * Admits a fresh physical reliable message connection through the address filter.
   * @param provider current provider facade
   * @param scope exact named reliable listener ownership
   * @return registered runtime connection, or null when the address is refused
   * @since 2.0.0
   */
  public ReliableConnection createMessageConnection(ClientConnection provider, DatagramAssociationScope scope) {
    if (connectionFilter == null || provider == null
        || !(provider.remoteAddress().orElse(null) instanceof InetSocketAddress remote)
        || remote.getAddress() == null || provider.state() != ClientConnection.State.OPEN) {
      throw new IllegalArgumentException("Message provider requires an active filter and resolved peer");
    }
    String address = remote.getAddress().getHostAddress();
    var connection = ManagedConnection.newProviderMessage(provider, remote, scope);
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
        ManagedConnection.require(connection).activate();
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

  /**
   * Sets an instance of outbound queue policy for the connection manager.
   *
   * @param outboundQueuePolicy instance of {@link OutboundQueuePolicy}
   * @see OutboundQueue
   * @see DefaultOutboundQueuePolicy
   */
  public void configureOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
    this.outboundQueuePolicy = outboundQueuePolicy;
  }

  /**
   * Sets the outbound queue size.
   *
   * @param queueSize the {@code integer} value of new size for the outbound queue
   * @see OutboundQueue
   * @see OutboundQueuePolicy
   */
  public void configureOutboundQueueSize(int queueSize) {
    outboundQueueSize = queueSize;
  }

  /**
   * Removes a connection from its manager, this method should not be invoked directly. Calls
   * instead the method {@link ReliableConnection#close(ConnectionDisconnectMode, PlayerDisconnectMode)}
   * to completely eliminate the connection.
   *
   * @param connection the removing {@link ReliableConnection}
   */
  public void removeConnection(ReliableConnection connection) {
    if (connection == null) {
      return;
    }
    lock.writeLock().lock();
    try {
      connection.getDatagramConnection().ifPresent(datagram -> {
        connectionByDatagrams.remove(datagram.getRoutingId(), connection);
        ManagedConnection.require(connection).detachDatagram(datagram);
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

  /**
   * Retrieves a most recent copy of current connections' list.
   *
   * @return a most recent copy of list of connections
   * @see List
   * @since 0.7.3
   */
  public List<ReliableConnection> getSnapshotConnectionsList() {
    return snapshotConnectionsList;
  }

  /**
   * Retrieves a copy of current connections' list.
   * This method is costly, use with caution.
   *
   * @return a copy of list of connections
   * @see List
   * @since 0.7.3
   */
  public List<ReliableConnection> getConnectionsList() {
    lock.readLock().lock();
    try {
      return new ArrayList<>(connectionByIds.values());
    } finally {
      lock.readLock().unlock();
    }
  }

  /**
   * Retrieves the most recent number of connections in the management list.
   *
   * @return the most recent number of connections in the management list
   * @since 0.7.3
   */
  public int getSnapshotConnectionCount() {
    return snapshotConnectionCount;
  }

  /**
   * Retrieves current number of connections in the management list.
   * This method is costly, use with caution.
   *
   * @return the current number of connections in the management list
   * @since 0.7.3
   */
  public int getConnectionCount() {
    lock.readLock().lock();
    try {
      return connectionByIds.size();
    } finally {
      lock.readLock().unlock();
    }
  }

  /**
   * Sets the maximum time in seconds which allows the connection to get in IDLE state (Do not
   * perform any action, such as reading or writing data).
   *
   * @param seconds the maximum time in seconds ({@code integer} value) which allows the
   *                connection to get in IDLE state
   */
  public void configureMaxIdleTimeInSeconds(int seconds) {
    maxIdleTimeInSeconds = seconds;
  }

  /**
   * Registers a listener that receives the connection ID after a connection is removed from the manager.
   * Configure the listener before the manager starts handling connections.
   *
   * @param listener the listener to register, or {@code null} to clear the current listener.
   *                 Registering a listener replaces the previous one.
   */
  public void onConnectionRemoved(LongConsumer listener) {
    onConnectionRemoved = listener;
  }

  /**
   * Enables inbound and outbound queue diagnostics for connections configured after this call.
   * Call this method during startup to collect diagnostics from the first connection.
   */
  public void enableQueueMonitoring() {
    monitoring = true;
  }

  /**
   * Sets the recorder used for connection events and outbound queue pressure events. Configure it
   * during startup so newly created outbound queues use the recorder.
   *
   * @param history the recorder to use, or {@code null} to disable history for future queues
   * @see #getOperationalHistory()
   */
  public void setOperationalHistory(OperationalHistory history) {
    this.history = history;
  }

  /**
   * Returns the operational history recorder associated with this connection manager.
   * The default implementation returns {@code null}.
   *
   * @return the history recorder, or {@code null} if history recording is unavailable
   */
  public OperationalHistory getOperationalHistory() {
    return history;
  }

  /**
   * Emits an event on the server.
   *
   * @param event  the valid {@link ServerEvent} is using on the server
   * @param params a list of {@link Object} parameters
   * @see EventManager
   */
  public void emitEvent(ServerEvent event, Object... params) {
    eventManager.emit(event, params);
  }

  /**
   * Returns the binding for a registered physical connection.
   *
   * @param connectionId local connection identity
   * @return the exact registered binding, or empty when no longer registered
   */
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
    if (ManagedConnection.hasManagedStream(physicalConnection)) {
      // The public facade observes the exact same physical retirement stage.
      binding.clientConnection().ifPresent(ClientConnection::closeAsync);
    }
  }

  private void updateSnapshot() {
    snapshotConnectionsList = List.copyOf(connectionByIds.values());
    snapshotConnectionCount = snapshotConnectionsList.size();
  }

  /**
   * Sets the mandatory payload budget for newly registered physical connections.
   *
   * @param maximumBytes positive serialized payload capacity
   */
  public void configureOutboundQueueBytes(int maximumBytes) {
    if (maximumBytes < 1) {
      throw new IllegalArgumentException("Connection response queue byte capacity must be positive");
    }
    outboundQueueBytes = maximumBytes;
  }

  /**
   * Returns logical serialized payload and entry overhead currently reserved across all queues.
   *
   * @return aggregate workload bytes; not an actual JVM heap measurement
   */
  public long outboundBudgetUsedBytes() {
    return outboundBudget.usedBytes();
  }

  /**
   * Returns the runtime's immutable shared outbound workload ceiling.
   *
   * @return configured machine-derived budget
   */
  public long outboundBudgetCapacityBytes() {
    return outboundBudget.capacityBytes();
  }

  private OutboundQueue configureNewOutboundQueue(ReliableConnection connection) {
    var outboundQueue = new OutboundQueue(outboundBudget);
    var operationalHistory = history;
    boolean diagnostics = monitoring;
    if (diagnostics || operationalHistory != null) {
      outboundQueue.enableMonitoring(diagnostics, operationalHistory, connection.getId(), String.valueOf(connection.getTransportKind()));
    }
    outboundQueue.configureMaxSize(outboundQueueSize);
    outboundQueue.configureByteLimit(outboundQueueBytes);
    outboundQueue.configureOutboundQueuePolicy(outboundQueuePolicy);
    return outboundQueue;
  }

  private void configureConnection(ReliableConnection connection) {
    var context = ManagedConnection.require(connection);
    context.configureConnectionManager(this);
    context.configureOutboundQueue(configureNewOutboundQueue(connection));
    context.configureConnectionFilter(connectionFilter);
    ManagedConnection.require(connection).configureMaxIdleTimeInSeconds(maxIdleTimeInSeconds);
  }


}

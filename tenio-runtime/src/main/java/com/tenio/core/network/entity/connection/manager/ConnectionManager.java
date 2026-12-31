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
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.binding.ConnectionBinding;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Manages physical connections and their transport-specific indexes. Connections are
 * owned by the runtime PlayerLifecycleManager independently of this manager.
 *
 * @since 2.0.0
 */
public interface ConnectionManager {

  /**
   * Default the maximum size value of an outbound queue.
   */
  int DEFAULT_MAX_OUTBOUND_QUEUE_SIZE = 100;

  /**
   * Ensures the calculation on the connection list is thread-safe.
   *
   * @param onComputed a {@link Consumer} to handle the logic
   * @since 0.6.6
   */
  void computeConnections(Consumer<Iterator<ReliableConnection>> onComputed);


  /**
   * Registers a named reliable Stream connection with its exact listener scope.
   * @param route accepted provider connection
   * @param remote transport-observed peer address
   * @param providerId actual transport provider identifier
   * @param scope exact named listener identity, including unpaired listeners
   * @return activated physical connection, or null when the address is refused
   * @since 2.0.0
   */
  default ReliableConnection createNamedStreamConnection(ApplicationConnection route,
      InetSocketAddress remote, String providerId, DatagramAssociationScope scope) {
    throw new UnsupportedOperationException("Named Stream connections are not available");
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
  default Optional<DatagramConnection> attachAuthenticatedDatagram(DatagramSender datagramChannel, int datagramRoutingId,
      ReliableConnection connection, SocketAddress remote) {
    return Optional.empty();
  }

  /**
   * Admits a fresh physical reliable message connection through the address filter.
   * @param provider current provider facade
   * @param scope exact named reliable listener ownership
   * @return registered runtime connection, or null when the address is refused
   * @since 2.0.0
   */
  ReliableConnection createMessageConnection(ClientConnection provider, DatagramAssociationScope scope);

  /**
   * Retrieves a connection by its authenticated datagram identifier.
   *
   * @param datagramRoutingId the Datagram channel routing ID, which is unique value generated by the server
   * @return a corresponding {@link ReliableConnection} instance if the connection is allowed to use the
   * datagram channel and the remote address is present, otherwise {@code null}
   */
  ReliableConnection getConnectionByDatagram(int datagramRoutingId);

  /**
   * Looks up a connection by its ID.
   *
   * @param connectionId the ID of the connection to find
   * @return the connection with the given ID, or {@code null} if no such connection is registered
   */
  ReliableConnection getConnectionById(long connectionId);

  /**
   * Finds the transport binding for a registered physical connection.
   *
   * @param connectionId the physical connection identifier
   * @return the binding when registered
   * @since 2.0.0
   */
  Optional<ConnectionBinding> getConnectionBinding(long connectionId);

  /**
   * Sets an instance for the connection filter.
   *
   * @param connectionFilter an instance of {@link ConnectionFilter}
   */
  void configureConnectionFilter(ConnectionFilter connectionFilter);


  /**
   * Sets an instance of outbound queue policy for the connection manager.
   *
   * @param outboundQueuePolicy instance of {@link OutboundQueuePolicy}
   * @see OutboundQueue
   * @see DefaultOutboundQueuePolicy
   */
  void configureOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy);

  /**
   * Sets the outbound queue size.
   *
   * @param queueSize the {@code integer} value of new size for the outbound queue
   * @see OutboundQueue
   * @see OutboundQueuePolicy
   */
  void configureOutboundQueueSize(int queueSize);



  /**
   * Removes a connection from its manager, this method should not be invoked directly. Calls
   * instead the method {@link ReliableConnection#close(ConnectionDisconnectMode, PlayerDisconnectMode)}
   * to completely eliminate the connection.
   *
   * @param connection the removing {@link ReliableConnection}
   */
  void removeConnection(ReliableConnection connection);

  /**
   * Retrieves a most recent copy of current connections' list.
   *
   * @return a most recent copy of list of connections
   * @see List
   * @since 0.7.3
   */
  List<ReliableConnection> getSnapshotConnectionsList();

  /**
   * Retrieves a copy of current connections' list.
   * This method is costly, use with caution.
   *
   * @return a copy of list of connections
   * @see List
   * @since 0.7.3
   */
  List<ReliableConnection> getConnectionsList();

  /**
   * Retrieves the most recent number of connections in the management list.
   *
   * @return the most recent number of connections in the management list
   * @since 0.7.3
   */
  int getSnapshotConnectionCount();

  /**
   * Retrieves current number of connections in the management list.
   * This method is costly, use with caution.
   *
   * @return the current number of connections in the management list
   * @since 0.7.3
   */
  int getConnectionCount();

  /**
   * Sets the maximum time in seconds which allows the connection to get in IDLE state (Do not
   * perform any action, such as reading or writing data).
   *
   * @param seconds the maximum time in seconds ({@code integer} value) which allows the
   *                connection to get in IDLE state
   */
  void configureMaxIdleTimeInSeconds(int seconds);

  /**
   * Registers a listener that receives the connection ID after a connection is removed from the manager.
   * Configure the listener before the manager starts handling connections.
   *
   * @param listener the listener to register, or {@code null} to clear the current listener.
   *                 Registering a listener replaces the previous one.
   */
  void onConnectionRemoved(LongConsumer listener);

  /**
   * Enables inbound and outbound queue diagnostics for connections configured after this call.
   * Call this method during startup to collect diagnostics from the first connection.
   */
  void enableQueueMonitoring();

  /**
   * Sets the recorder used for connection events and outbound queue pressure events. Configure it
   * during startup so newly created outbound queues use the recorder.
   *
   * @param history the recorder to use, or {@code null} to disable history for future queues
   * @see #getOperationalHistory()
   */
  void setOperationalHistory(OperationalHistory history);

  /**
   * Returns the operational history recorder associated with this connection manager.
   * The default implementation returns {@code null}.
   *
   * @return the history recorder, or {@code null} if history recording is unavailable
   */
  default OperationalHistory getOperationalHistory() {
    return null;
  }

  /**
   * Emits an event on the server.
   *
   * @param event  the valid {@link ServerEvent} is using on the server
   * @param params a list of {@link Object} parameters
   * @see EventManager
   */
  void emitEvent(ServerEvent event, Object... params);
}

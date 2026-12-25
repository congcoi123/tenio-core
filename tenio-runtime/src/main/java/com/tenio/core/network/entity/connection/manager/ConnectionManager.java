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
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.manager.Manager;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.session.ConnectionBinding;
import com.tenio.core.transport.staging.StagedTcpPacketEndpoint.ApplicationConnection;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Optional;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.security.filter.ConnectionFilter;
import io.netty.channel.Channel;
import com.tenio.core.transport.channel.DatagramSender;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Manages physical connections and their transport-specific indexes. Sessions are
 * owned by the runtime SessionManager independently of this manager.
 *
 * @since 2.0.0
 */
public interface ConnectionManager extends Manager {

  /**
   * Default the maximum size value of an inbound queue.
   */
  int DEFAULT_MAX_INBOUND_QUEUE_SIZE = 100;
  /**
   * Default the maximum size value of an outbound queue.
   */
  int DEFAULT_MAX_OUTBOUND_QUEUE_SIZE = 100;
  /**
   * Default the threshold for warning of slow consuming inbound queue.
   */
  int DEFAULT_SLOW_CONSUMING_INBOUND_QUEUE_WARNING_THRESHOLD = 10;
  /**
   * Default the threshold for warning of slow consuming outbound queue.
   */
  int DEFAULT_SLOW_CONSUMING_OUTBOUND_QUEUE_WARNING_THRESHOLD = 10;

  /**
   * Ensures the calculation on the session list is thread-safe.
   *
   * @param onComputed a {@link Consumer} to handle the logic
   * @since 0.6.6
   */
  void computeConnections(Consumer<Iterator<Connection>> onComputed);

  /**
   * Creates a new socket (TCP) session and adds it to the management list.
   *
   * @param socketChannel the {@link SocketChannel}
   * @param selectionKey  the {@link SelectionKey}, selected for the socket channel by a selector
   * @return a new instance of {@link Connection}
   */
  Connection createSocketConnection(SocketChannel socketChannel, SelectionKey selectionKey);

  /**
   * Registers a loopback route as a normal Core session, with the staged transport as its owner.
   *
   * @param route physical connection accepted by the staging endpoint
   * @param remote address obtained from the transport, not from application input
   * @return the activated session
   */
  default Connection createStagedTcpConnection(ApplicationConnection route, InetSocketAddress remote) {
    throw new UnsupportedOperationException("Staged TCP sessions are not configured");
  }

  /**
   * Registers the ordinary configured reliable stream connection through the active admission filter.
   * @param route accepted provider connection
   * @param remote transport-observed peer address
   * @param providerId actual transport provider identifier
   * @return activated physical connection
   */
  default Connection createConfiguredTcpConnection(ApplicationConnection route, InetSocketAddress remote,
      String providerId) {
    throw new UnsupportedOperationException("Configured stream sessions are not available");
  }

  /** Creates a TCP session and transfers ownership of its selector registration token. */
  default Connection createSocketConnection(SocketChannel socketChannel, SelectionKey selectionKey,
                                      ReliableStreamRegistration registration) {
    Connection session = createSocketConnection(socketChannel, selectionKey);
    ConnectionContext.require(session).attachReliableStreamRegistration(registration);
    return session;
  }

  /**
   * Removes a socket (TCP) session from the management list.
   *
   * @param socketChannel the {@link SocketChannel}
   * @throws NullPointerException if the removing session could not be found
   */
  void removeConnectionBySocket(SocketChannel socketChannel) throws NullPointerException;

  /**
   * Associates one local UDP endpoint with the current authenticated staged TCP session.
   * The default is disabled for session managers without this capability.
   *
   * @param datagramChannel existing shared UDP channel
   * @param udpConvey freshly issued convey identifier
   * @param session current staged physical session
   * @param remote proposed local UDP peer
   * @return true when the association was committed
   */
  default boolean addStagedDatagramForConnection(DatagramSender datagramChannel, int udpConvey,
      Connection session, SocketAddress remote) {
    return false;
  }

  /**
   * Retrieves a socket (TCP) session from the management list.
   *
   * @param socketChannel the {@link SocketChannel} associating to the session
   * @return a corresponding {@link Connection} instance, otherwise {@code null}
   */
  Connection getConnectionBySocket(SocketChannel socketChannel);

  /**
   * Creates a new WebSocket session and adds it to the management list.
   *
   * @param webSocketChannel the WebSocket {@link Channel}
   * @return a new instance of {@link Connection}
   */
  Connection createWebSocketConnection(Channel webSocketChannel);

  /**
   * Admits a fresh physical reliable message connection through the address filter.
   * @param provider current provider facade
   * @return registered runtime connection
   * @since 2.0.0
   */
  Connection createMessageConnection(ClientConnection provider);

  /**
   * Removes a WebSocket session from the management list.
   *
   * @param webSocketChannel the WebSocket {@link Channel}
   * @throws NullPointerException if the removing session could not be found
   */
  void removeConnectionByWebSocket(Channel webSocketChannel) throws NullPointerException;

  /**
   * Retrieves a WebSocket session from the management list.
   *
   * @param webSocketChannel the WebSocket {@link Channel} associating to the session
   * @return a corresponding {@link Connection} instance, otherwise {@code null}
   */
  Connection getConnectionByWebSocket(Channel webSocketChannel);

  /**
   * Allows a session to use datagram (UDP) channel for communication. This should be applied for
   * socket (TCP) sessions only.
   *
   * @param datagramChannel the {@link DatagramSender} available on the server
   * @param udpConvey       the Udp channel convey ID, which is unique value generated by the server
   * @param session         a {@link Connection} is in use
   * @throws IllegalArgumentException whenever an invalid value is used
   */
  void addDatagramForConnection(DatagramSender datagramChannel, int udpConvey, Connection session)
      throws IllegalArgumentException;

  /**
   * Retrieves a socket (TCP) session from the management list.
   *
   * @param udpConvey the Udp channel convey ID, which is unique value generated by the server
   * @return a corresponding {@link Connection} instance if the session is allowed to use the
   * datagram channel and the remote address is present, otherwise {@code null}
   */
  Connection getConnectionByDatagram(int udpConvey);

  /**
   * Looks up a session by its ID.
   *
   * @param sessionId the ID of the session to find
   * @return the session with the given ID, or {@code null} if no such session is registered
   */
  Connection getConnectionById(long sessionId);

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
   * Sets the inbound queue size.
   *
   * @param queueSize the {@code integer} value of new size for the inbound queue
   * @since 0.7.0
   */
  void configureInboundQueueSize(int queueSize);

  /**
   * Sets an instance of outbound queue policy for the session manager.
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
   * Sets the threshold for warning of slow consuming inbound queue.
   *
   * @param threshold the {@code integer} value of threshold
   * @since 0.7.0
   */
  void configureSlowConsumingInboundQueueWarningThreshold(int threshold);

  /**
   * Sets the threshold for warning of slow consuming outbound queue.
   *
   * @param threshold the {@code integer} value of threshold
   * @since 0.7.0
   */
  void configureSlowConsumingOutboundQueueWarningThreshold(int threshold);

  /**
   * Removes a session from its manager, this method should not be invoked directly. Calls
   * instead the method {@link Connection#close(ConnectionDisconnectMode, PlayerDisconnectMode)}
   * to completely eliminate the session.
   *
   * @param session the removing {@link Connection}
   */
  void removeConnection(Connection session);

  /**
   * Retrieves a most recent copy of current sessions' list.
   *
   * @return a most recent copy of list of sessions
   * @see List
   * @since 0.7.3
   */
  List<Connection> getSnapshotConnectionsList();

  /**
   * Retrieves a copy of current sessions' list.
   * This method is costly, use with caution.
   *
   * @return a copy of list of sessions
   * @see List
   * @since 0.7.3
   */
  List<Connection> getConnectionsList();

  /**
   * Retrieves the most recent number of sessions in the management list.
   *
   * @return the most recent number of sessions in the management list
   * @since 0.7.3
   */
  int getSnapshotConnectionCount();

  /**
   * Retrieves current number of sessions in the management list.
   * This method is costly, use with caution.
   *
   * @return the current number of sessions in the management list
   * @since 0.7.3
   */
  int getConnectionCount();

  /**
   * Sets the maximum time in seconds which allows the session to get in IDLE state (Do not
   * perform any action, such as reading or writing data).
   *
   * @param seconds the maximum time in seconds ({@code integer} value) which allows the
   *                session to get in IDLE state
   */
  void configureMaxIdleTimeInSeconds(int seconds);

  /**
   * Registers a listener that receives the session ID after a session is removed from the manager.
   * Configure the listener before the manager starts handling sessions.
   *
   * @param listener the listener to register, or {@code null} to clear the current listener.
   *                 Registering a listener replaces the previous one.
   */
  void onConnectionRemoved(LongConsumer listener);

  /**
   * Enables inbound and outbound queue diagnostics for sessions configured after this call.
   * Call this method during startup to collect diagnostics from the first connection.
   */
  void enableQueueMonitoring();

  /**
   * Sets the recorder used for session events and outbound queue pressure events. Configure it
   * during startup so newly created outbound queues use the recorder.
   *
   * @param history the recorder to use, or {@code null} to disable history for future queues
   * @see #getOperationalHistory()
   */
  void setOperationalHistory(OperationalHistory history);

  /**
   * Returns the operational history recorder associated with this session manager.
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

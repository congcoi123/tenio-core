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

package com.tenio.core.network.entity.connection;

import com.tenio.core.transport.channel.ReliableStreamRegistration;
import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.exception.InboundQueueFullException;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.define.TransportType;
import com.tenio.core.network.entity.outbound.ConnectionResponse;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.scheduler.task.AutoCleanOrphanConnectionTask;
import io.netty.channel.Channel;

import java.io.IOException;
import java.net.SocketAddress;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Represents a network connection that manages communication between the server and clients.
 * This interface defines the core functionality for handling network connections,
 * data transfer, and connection lifecycle management.
 *
 * <p>Key features:
 * <ul>
 *   <li>Network connection management</li>
 *   <li>Data transfer tracking (bytes read/written)</li>
 *   <li>Connection state and lifecycle control</li>
 *   <li>Player association management</li>
 *   <li>Idle state monitoring</li>
 * </ul>
 *
 * <p>Thread safety: Implementations of this interface should be thread-safe
 * as they may be accessed from multiple threads concurrently. The interface
 * provides atomic operations for state transitions and data transfer tracking.
 *
 * @see ConnectionManager
 * @see AssociatedState
 * @see ConnectionDisconnectMode
 * @see PlayerDisconnectMode
 * @since 2.0.0
 */
public interface Connection {

    /**
     * IDs generator.
     */
    AtomicLong ID_COUNTER = new AtomicLong(1L);
    /**
     * The maximum time that this connection is allowed to be orphan.
     */
    long ORPHAN_ALLOWANCE_TIME_IN_MILLISECONDS = 3000L;
    /**
     * The default UDP convey ID.
     */
    int EMPTY_DATAGRAM_CONVEY_ID = -1;

    /**
     * Retrieves the unique ID of connection.
     *
     * @return the unique {@code long} Id of connection
     */
    long getId();

    /**
     * Retrieves the connection's name. It is usually assigned by the player's name if applicable.
     *
     * @return the {@link String} name of connection
     */
    String getName();

    /**
     * Sets value for the connection's name. It is usually assigned by the player's name if applicable.
     *
     * @param name the {@link String} name of connection
     */
    void setName(String name);

    /**
     * Determines whether the connection connected to the server (It is ready to associate to a player).
     *
     * @param associatedState the {@link AssociatedState} instance
     * @return {@code true} if the player associated state matches with the parameter, otherwise
     * returns {@code false}
     * @since 0.5.0
     */
    boolean isAssociatedToPlayer(AssociatedState associatedState);

    /**
     * Sets connected state to the connection on the server (whether it is ready to associate to a
     * player).
     *
     * @param associatedState the {@link AssociatedState} instance
     * @since 0.5.0
     */
    void setAssociatedToPlayer(AssociatedState associatedState);

    /**
     * Updates associated state in thread-safe.
     *
     * @param expectedState the current expected state
     * @param newState      new state
     * @return {@code true} if the update is successful, otherwise returns {@code false}
     * @since 0.6.1
     */
    boolean transitionAssociatedState(AssociatedState expectedState, AssociatedState newState);

    /**
     * Reserves the first decoded connection message before asynchronous admission dispatch.
     * Implementations with reusable/custom connection state should supply a physical-connection
     * scoped one-shot reservation; the default preserves the legacy extension contract.
     *
     * @return whether this initial request may be dispatched
     */
    default boolean tryQueueInitialConnectionRequest() {
        return isAssociatedToPlayer(AssociatedState.NONE);
    }

    /**
     * Atomically binds this connection to a player. The connection implementation owns the lock that
     * protects the association state and the player-side connection reference.
     *
     * @param player the player to associate with this connection
     * @return {@code true} when the association was completed, otherwise {@code false}
     */
    boolean associatePlayer(Player player);

    /**
     * Starts closing this connection's player association. A connection that starts closing cannot be
     * associated with a player again.
     *
     * @return {@code true} when the connection had a completed association that requires player
     * cleanup, otherwise {@code false}
     */
    boolean beginPlayerAssociationClose();

    /**
     * Prepares this connection to be replaced by another connection for the same player.
     *
     * <p>The old connection can no longer submit player messages and any queued outbound messages are
     * discarded. The transport remains active so a final response can be sent with
     * {@link ConnectionResponse#writeThenClose()}.</p>
     */
    void prepareForReplacement();

    /**
     * Marks this connection to be closed by the network writer after its queued final response has
     * been delivered.
     *
     * <p>This prevents another server flow from closing the socket between queuing a final response
     * and the writer sending it.</p>
     */
    void markCloseAfterPendingWrite();

    /**
     * Determines whether the network writer owns this connection's pending close.
     *
     * @return {@code true} when a final response must be delivered before closing the connection
     */
    boolean isCloseAfterPendingWriteMarked();

    /**
     * In allowance period of time, if the connection can not be associated to any player, it is
     * considered as an orphan connection and will be removed.
     *
     * @return {@code true} if the connection is orphan, otherwise returns {@code false}
     * @see Player
     * @see AutoCleanOrphanConnectionTask
     * @since 0.5.0
     */
    boolean isOrphan();

    /**
     * Enqueue a new message into the internal inbound queue.
     *
     * @param message an instance of {@link DataCollection}
     * @throws InboundQueueFullException when the inbound queue is full
     * @since 0.7.0
     */
    void enqueueInbound(DataCollection message) throws InboundQueueFullException;

    /**
     * Sets the inbound queue size.
     *
     * @param queueSize the {@code integer} value of new size for the inbound queue
     * @since 0.7.0
     */
    void configureMaxInboundQueueSize(int queueSize);

    /**
     * Enables inbound queue diagnostics for this connection. Call this method before making the
     * connection available to other threads.
     *
     * <p>Implementations that support diagnostics override this method. The default implementation
     * leaves diagnostics disabled.
     *
     * @see #inboundQueueStatistics()
     */
    default void enableInboundQueueMonitoring() {
    }

    /**
     * Sets the threshold for warning of slow consuming inbound queue.
     *
     * @param threshold queued message count that triggers a warning; non-positive disables warnings
     * @since 0.7.0
     */
    void configureSlowConsumingInboundQueueWarningThreshold(int threshold);

    /**
     * Sets the threshold for warning of slow consuming outbound queue.
     *
     * @param threshold queued message count that triggers a warning; non-positive disables warnings
     * @since 0.7.0
     */
    void configureSlowConsumingOutboundQueueWarningThreshold(int threshold);

    /**
     * Retrieves an outbound queue of connection which is using to send messages to clients side.
     *
     * @return an instance of {@link OutboundQueue}
     */
    OutboundQueue fetchOutboundQueue();

    /**
     * Sets an outbound queue to connection which is using to send messages to clients side.
     *
     * @param outboundQueue an instance of {@link OutboundQueue}
     * @throws IllegalStateException when an illegal queue is in use
     */
    void configureOutboundQueue(OutboundQueue outboundQueue) throws IllegalStateException;

    /**
     * Determines whether the outbound queue is being slowly consumed by the configurations.
     *
     * @return an {@code integer} greater than {@code 0} if it's being slowly consumed - the remaining elements,
     * otherwise returns {@code 0}
     * @see CoreConfigurationType#PROP_SLOW_CONSUMING_WARNING_SESSION_RESPONSE_THRESHOLD
     * @since 0.7.0
     */
    int getRemainingSlowConsumingOutboundQueue();

    /**
     * Returns the outbound backlog when a slow-queue warning is due, consuming that warning slot.
     * Call only when the writer's WARN logging is enabled. The standard connection warns on the first
     * observed backlog at or above its threshold, then at most once every 30 seconds while it stays
     * congested. An observation below the threshold rearms the next warning immediately.
     *
     * @return the queued message count when a warning is due, otherwise {@code 0}
     */
    int pollSlowConsumingOutboundQueueWarning();

    /**
     * Reserves an outbound rejection warning slot shared by capacity and policy warnings.
     * Call only after a rejection whose policy permits logging and when
     * WARN logging is enabled. The standard connection permits the first warning immediately, then at
     * most one per 30 seconds, independently of inbound capacity and slow-queue warnings.
     *
     * @return {@code true} when the writer should log this outbound rejection warning
     */
    boolean pollOutboundQueueFullWarning();

    /**
     * Retrieves the transportation type of connection.
     *
     * @return the {@link TransportType} of connection
     */
    TransportType getTransportType();

    /**
     * Determines whether the connection is using the TCP transportation type.
     *
     * @return {@code true} if the connection is using the TCP transportation type, otherwise {@code
     * false}
     */
    boolean isTcp();

    /**
     * Determines whether the connection is using the WebSocket transportation type.
     *
     * @return {@code true} if the connection is using the WebSocket transportation type, otherwise
     * returns {@code false}
     */
    boolean isWebSocket();

    /**
     * Determines whether the connection is able to use the server UDP channel for communication. This
     * only applies for the TCP connection.
     *
     * @return {@code true} if the TCP connection is able to use the server UDP channel for
     * communication, otherwise returns {@code false}. In case of WebSocket connection, always returns
     * {@code false}
     */
    boolean containsUdp();

    /** Attaches the exact selector registration token for idempotent local retirement. */
    default void attachReliableStreamRegistration(ReliableStreamRegistration registration) {
        // Compatibility default for third-party Connection implementations.
    }

    /** Attaches an idempotent cleanup action for connection-owned legacy writable retry state.
     * Implementations should run the previous action when replacing a registration.
     * @param retirement exact-generation retry retirement action
     */
    default void attachLegacyWritableRetryRetirement(Runnable retirement) {
        // Compatibility default for third-party Connection implementations.
    }

    /**
     * Sets a socket (TCP) channel, which is using to communicate via TCP protocol.
     *
     * @param socketChannel an instance of {@link SocketChannel}
     * @param selectionKey  an instance of {@link SelectionKey}, selected for a socket channel by a selector
     * @throws IllegalArgumentException when an invalid value is used
     * @throws IllegalCallerException   when an invalid transportation type is declared
     */
    void configureSocketChannel(SocketChannel socketChannel, SelectionKey selectionKey)
            throws IllegalArgumentException, IllegalCallerException;

    /**
     * Retrieves a socket (TCP) channel, which is using to communicate via TCP protocol.
     *
     * @return an instance of {@link SocketChannel}
     */
    SocketChannel fetchSocketChannel();

    /**
     * Retrieves a selection key which is associating to its socket channel.
     *
     * @return an instance of {@link SelectionKey}
     * @see #fetchSocketChannel()
     * @since 0.6.7
     */
    SelectionKey fectchSocketSelectionKey();

    /**
     * Retrieves the remote address associating to the client side whenever the server receives
     * message from him.
     *
     * @return the {@link SocketAddress} remote address associating to the client side
     * @since 0.6.6
     */
    SocketAddress getSocketRemoteAddress();

    /** @return whether this connection owns an opt-in staging TCP route */
    default boolean isStagedTcp() {
        return false;
    }

    /** @return an observation of staged connection cleanup; ordinary connections need no barrier */
    default CompletionStage<Void> stagedTcpCleanup() {
        return CompletableFuture.completedStage(null);
    }

    /**
     * Retrieves the current processing state on a packet.
     *
     * @return the {@link PacketReadState} current processing state
     */
    PacketReadState getPacketReadState();

    /**
     * Updates the current processing state on a packet.
     *
     * @param packetReadState the {@link PacketReadState} current processing state
     */
    void setPacketReadState(PacketReadState packetReadState);

    /**
     * Retrieves the current processing packet.
     *
     * @return the {@link ProcessedPacket} current processing packet
     */
    ProcessedPacket getProcessedPacket();

    /**
     * Retrieves the pending process packet.
     *
     * @return the {@link PendingPacket} pending process packet
     */
    PendingPacket getPendingPacket();

    /**
     * Declares a UDP channel that the connection is able to use.
     *
     * @param datagramChannel a {@link DatagramChannel} which is using for communication via UDP
     *                        channel (there will be some channels opened on the server side)
     * @param udpConvey       the Udp channel convey ID, which is unique value generated by the server
     */
    void configureDatagramChannel(DatagramChannel datagramChannel, int udpConvey);

    /**
     * Retrieves a UDP channel that the connection is able to use.
     *
     * @return a {@link DatagramChannel} which is using for communication via UDP channel
     */
    DatagramChannel fetchDatagramChannel();

    /**
     * Retrieves the Udp channel convey ID, which is unique value generated by the server.
     *
     * @return the Udp channel convey ID, which is unique value generated by the server
     */
    int getUdpConveyId();

    /**
     * Retrieves the remote address associating to the client side whenever the server receives
     * message from him.
     *
     * @return the {@link SocketAddress} remote address associating to the client side
     */
    SocketAddress getDatagramRemoteAddress();

    /**
     * Updates the remote address associating to the client side whenever the server receives
     * message from him.
     *
     * @param datagramRemoteAddress remote address associating to the client side
     */
    void setDatagramRemoteAddress(SocketAddress datagramRemoteAddress);

    /**
     * Retrieves a WebSocket channel which is using for communication between the server and
     * client sides via WebSocket.
     *
     * @return the {@link Channel} WebSocket channel instance
     */
    Channel fetchWebSocketChannel();

    /**
     * Sets a WebSocket channel which is using for communication between the server and client
     * sides via WebSocket.
     *
     * @param webSocketChannel the {@link Channel} WebSocket channel instance
     * @throws IllegalArgumentException when an invalid value is in use
     * @throws IllegalCallerException   when an invalid transportation type is declared
     */
    void configureWebSocketChannel(Channel webSocketChannel)
            throws IllegalArgumentException, IllegalCallerException;

    /**
     * Sets an instance for the connection filter.
     *
     * @param connectionFilter an instance of {@link ConnectionFilter}
     */
    void configureConnectionFilter(ConnectionFilter connectionFilter);

    /**
     * Retrieves the creation time of connection.
     *
     * @return the creation time of connection in milliseconds ({@code long} value)
     */
    long getCreatedTime();

    /**
     * Retrieves the last activity timestamp supplied by a read or write update.
     *
     * @return the last activity time in milliseconds ({@code long} value)
     */
    long getLastActivityTime();

    /**
     * Retrieves the last receive timestamp.
     *
     * @return the last reading new data time in milliseconds ({@code long} value)
     */
    long getLastReadTime();

    /**
     * Sets the last time when the connection receives the last byte of data from client side.
     *
     * @param timestamp the last reading new data time in milliseconds ({@code long} value)
     */
    void setLastReadTime(long timestamp);

    /**
     * Retrieves the last reliable transport byte-receipt time.
     *
     * @return last TCP/WebSocket receipt timestamp, or creation time before the first receipt
     */
    long getLastReliableReadTime();

    /**
     * Records reliable transport byte receipt and updates general read/activity timestamps.
     *
     * @param timestamp reliable transport receipt time in epoch milliseconds
     */
    void setLastReliableReadTime(long timestamp);

    /**
     * Retrieves the last outbound activity timestamp.
     *
     * @return the last writing data time in milliseconds ({@code long} value)
     */
    long getLastWriteTime();

    /**
     * Sets the last time when the connection sends the last byte of data to client side.
     *
     * @param timestamp the last writing data time in milliseconds ({@code long} value)
     */
    void setLastWriteTime(long timestamp);

    /**
     * Retrieves the thread-safe total of bytes reported by this connection's transport readers.
     *
     * @return the total number of binaries ({@code long} value) which the connection receives from
     * client side
     */
    long getReadBytes();

    /**
     * Adds transport-received bytes atomically.
     *
     * @param numberBytes the additional number of binaries ({@code long} value) which the
     *                    connection receives from client side
     * @throws IllegalArgumentException if numberBytes is negative
     */
    void addReadBytes(long numberBytes);

    /**
     * Retrieves the thread-safe total of bytes reported by this connection's transport writers.
     *
     * @return the total number of binaries ({@code long} value) which the connection sends to
     * client side
     */
    long getWrittenBytes();

    /**
     * Adds transport-written bytes atomically.
     *
     * @param numberBytes the additional number of binaries ({@code long} value) which the
     *                    connection sends to client side
     * @throws IllegalArgumentException if numberBytes is negative
     */
    void addWrittenBytes(long numberBytes);

    /**
     * Retrieves the thread-safe total of decoded messages processed for this connection.
     *
     * @return the total number of messages ({@code long} value) which the connection receives from
     * client side
     * @since 0.5.0
     */
    long getReadMessages();

    /**
     * Increases the total number of read messages which the connection receives from client side.
     *
     * @since 0.5.0
     */
    void increaseReadMessages();

    /**
     * Retrieves the thread-safe total of outbound packet drops reported for this connection.
     *
     * @return the total number of dropped packets ({@code long} value) which violated the
     * connection's policies and is not able to send to client side
     */
    long getDroppedPackets();

    /**
     * Increases the total number of dropped packets which violated the connection's policies and is
     * not able to send to client side.
     *
     * @param numberPackets the additional number of dropped packets ({@code integer} value)
     *                      which violated the connection's policies and is not able to send to client
     *                      side
     * @throws IllegalArgumentException if numberPackets is negative
     */
    void addDroppedPackets(int numberPackets);

    /**
     * Sets the maximum time in seconds which allows the connection to get in IDLE state (Do not
     * perform any action, such as reading or writing data).
     *
     * @param seconds the maximum time in seconds ({@code integer} value) which allows the
     *                connection to get in IDLE state
     */
    void configureMaxIdleTimeInSeconds(int seconds);

    /**
     * Determines whether the connection got in IDLE state (Do not perform any action, such as reading
     * or writing data).
     *
     * @return {@code true} if the connection got in IDLE state, otherwise returns {@code false}
     */
    boolean isIdle();

    /**
     * Determines whether the connection is activated (To be able to perform actions, such as reading
     * or writing data).
     *
     * @return {@code true} if the connection is activated, otherwise returns {@code false}
     */
    boolean isActivated();

    /**
     * Activates the connection (To be able to perform actions, such as reading or writing data). This
     * method should be invoked when the first time connection created, because even if that connection
     * is orphan (without associated player), it should still be able to transfer data.
     */
    void activate();

    /**
     * Retrieves how long since the connection is inactivated.
     *
     * @return how long since the connection is inactivated in milliseconds ({@code long} value)
     */
    long getInactivatedTime();

    /**
     * Sets a connection manager instance.
     *
     * @param sessionManager a {@link ConnectionManager} instance
     */
    void configureConnectionManager(ConnectionManager sessionManager);

    /**
     * Removes itself from management process.
     */
    void remove();

    /**
     * Closes the connection, disconnects the connection between client side and the server.
     *
     * @param connectionDisconnectMode a {@link ConnectionDisconnectMode} regarding rules are
     *                                 applied when the connection is closed, and the connection is
     *                                 disconnected
     * @param playerDisconnectMode     a {@link PlayerDisconnectMode} regarding rules are applied
     *                                 when a player associating to the connection is disconnected to
     *                                 the server
     * @throws IOException when the closing process went through any issue
     */
    void close(ConnectionDisconnectMode connectionDisconnectMode,
               PlayerDisconnectMode playerDisconnectMode)
            throws IOException;

    /**
     * Closes the connection, disconnects the connection between client side and the server in all
     * default modes.
     *
     * @throws IOException when the closing process went through any issue
     * @see ConnectionDisconnectMode#EXCEPTION
     * @see PlayerDisconnectMode#EXCEPTION
     */
    default void close() throws IOException {
        close(ConnectionDisconnectMode.EXCEPTION, PlayerDisconnectMode.EXCEPTION);
    }

    /**
     * Returns a snapshot of the connection's inbound queue diagnostics, when available.
     * The default implementation returns {@code null}.
     *
     * @return the current snapshot, or {@code null} if diagnostics are disabled or unsupported
     */
    default InboundQueueStatistics inboundQueueStatistics() {
        return null;
    }

    /**
     * The main state of connection.
     *
     * @since 0.7.1
     */
    enum State {
        /**
         * The connection is created.
         */
        INITIALIZED,
        /**
         * The connection is activated.
         */
        ACTIVATED,
        /**
         * The connection is terminated.
         */
        TERMINATED
    }

    /**
     * The state values present the phase of associating between a connection and a player.
     */
    enum AssociatedState {
        /**
         * The connection is not associated with any {@link Player}.
         */
        NONE,
        /**
         * The connection is trying to associate with a {@link Player}.
         */
        DOING,
        /**
         * The connection is associated with a {@link Player}.
         */
        DONE,
        /**
         * The connection is closing and must not be associated with a player again.
         */
        CLOSING,
    }

    /**
     * A snapshot of inbound message queue occupancy and rejections.
     *
     * @param depth          the number of messages waiting in the queue
     * @param capacity       the maximum number of messages the queue can hold, or a non-positive value
     *                       if the queue is unbounded
     * @param fullRejections the number of inbound messages rejected because the queue was full
     */
    record InboundQueueStatistics(int depth, int capacity, long fullRejections) {
    }
}

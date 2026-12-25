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

package com.tenio.core.network.entity.connection.internal;

import com.tenio.core.entity.Player;
import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.entity.internal.ConnectionOwnership;
import com.tenio.core.exception.InboundQueueFullException;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import com.tenio.core.transport.api.ClientConnection;

import java.net.SocketAddress;
import java.net.InetSocketAddress;
import com.tenio.core.transport.channel.DatagramSender;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Runtime-only extension for physical connection lifecycle, accounting and mutable I/O state.
 * This boundary is not part of the application API and must never be exposed
 * as a public handler parameter. Runtime adapters use the existing connection
 * object, not a second connection identity or a wrapper that can become stale.
 *
 * @since 2.0.0
 */
public interface ConnectionContext extends ConnectionOwnership {

    /**
     * Requires the runtime-owned I/O capability before accessing native transport state.
     *
     * @param connection the physical connection
     * @return the same runtime connection
     * @throws IllegalArgumentException if the connection has no runtime I/O capability
     */
    static ConnectionContext require(Connection connection) {
        if (connection instanceof ConnectionContext context) {
            return context;
        }
        throw new IllegalArgumentException("Connection has no runtime I/O context");
    }

    /**
     * Identifies a provider-managed TCP connection belonging to the local pilot.
     *
     * @return true if this connection belongs to the local pilot
     */
    default boolean isLocalStagingTcp() {
        return isStagedTcp();
    }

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
     * a connection-scoped final response.</p>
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
     * Updates the remote address associating to the client side whenever the server receives
     * message from him.
     *
     * @param datagramRemoteAddress remote address associating to the client side
     */
    void setDatagramRemoteAddress(SocketAddress datagramRemoteAddress);

    /**
     * Sets the last time when the connection receives the last byte of data from client side.
     *
     * @param timestamp the last reading new data time in milliseconds ({@code long} value)
     */
    void setLastReadTime(long timestamp);

    /**
     * Records reliable transport byte receipt and updates general read/activity timestamps.
     *
     * @param timestamp reliable transport receipt time in epoch milliseconds
     */
    void setLastReliableReadTime(long timestamp);

    /**
     * Sets the last time when the connection sends the last byte of data to client side.
     *
     * @param timestamp the last writing data time in milliseconds ({@code long} value)
     */
    void setLastWriteTime(long timestamp);

    /**
     * Adds transport-received bytes atomically.
     *
     * @param numberBytes the additional number of binaries ({@code long} value) which the
     *                    connection receives from client side
     * @throws IllegalArgumentException if numberBytes is negative
     */
    void addReadBytes(long numberBytes);

    /**
     * Adds transport-written bytes atomically.
     *
     * @param numberBytes the additional number of binaries ({@code long} value) which the
     *                    connection sends to client side
     * @throws IllegalArgumentException if numberBytes is negative
     */
    void addWrittenBytes(long numberBytes);

    /**
     * Increases the total number of read messages which the connection receives from client side.
     *
     * @since 0.5.0
     */
    void increaseReadMessages();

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
     * Activates the connection (To be able to perform actions, such as reading or writing data). This
     * method should be invoked when the first time connection created, because even if that connection
     * is orphan (without associated player), it should still be able to transfer data.
     */
    void activate();

    /**
     * Removes itself from management process.
     */
    void remove();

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
     * Attaches the exact selector registration token for idempotent local retirement.
     *
     * @param registration the selector registration to retire
     */
    default void attachReliableStreamRegistration(ReliableStreamRegistration registration) {
        // Optional registration for providers without this capability.
    }

    /** Attaches an idempotent cleanup action for connection-owned legacy writable retry state.
     * Implementations should run the previous action when replacing a registration.
     * @param retirement exact-generation retry retirement action
     */
    default void attachLegacyWritableRetryRetirement(Runnable retirement) {
        // Optional registration for providers without this capability.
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
     * Observes cleanup of staged transport state after the physical connection closes.
     *
     * @return the cleanup completion; ordinary connections need no barrier
     */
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
     * @param datagramChannel a {@link DatagramSender} which is using for communication via UDP
     *                        channel (there will be some channels opened on the server side)
     * @param udpConvey       the Udp channel convey ID, which is unique value generated by the server
     */
    void configureDatagramChannel(DatagramSender datagramChannel, int udpConvey);

    /**
     * Retrieves a UDP channel that the connection is able to use.
     *
     * @return a {@link DatagramSender} which is using for communication via UDP channel
     */
    DatagramSender fetchDatagramChannel();

    /**
     * Retrieves the exact provider facade for a reliable message connection.
     * @return the physical provider facade, or {@code null} before configuration
     * @since 2.0.0
     */
    ClientConnection fetchMessageConnection();

    /**
     * Configures a fresh physical reliable message connection once.
     * @param provider the owning provider facade
     * @param remote the resolved address observed by the provider
     * @throws IllegalArgumentException if the facade or address is invalid
     * @throws IllegalCallerException if the connection already has a transport
     * @since 2.0.0
     */
    void configureMessageConnection(ClientConnection provider, InetSocketAddress remote);

    /**
     * Sets an instance for the connection filter.
     *
     * @param connectionFilter an instance of {@link ConnectionFilter}
     */
    void configureConnectionFilter(ConnectionFilter connectionFilter);

    /**
     * Sets a connection manager instance.
     *
     * @param sessionManager a {@link ConnectionManager} instance
     */
    void configureConnectionManager(ConnectionManager sessionManager);
}

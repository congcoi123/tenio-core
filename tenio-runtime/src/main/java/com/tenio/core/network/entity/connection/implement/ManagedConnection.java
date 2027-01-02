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

import java.util.Objects;
import com.tenio.common.logger.AbstractLogger;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.internal.PlayerLifecycleGuard;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.entity.internal.ConnectionOwnership;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import com.tenio.core.utility.Cleanup;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import com.tenio.core.network.entity.connection.DatagramConnection;
import com.tenio.core.network.entity.connection.StreamConnection;
import com.tenio.core.network.entity.connection.MessageConnection;
import java.util.Optional;

/**
 * The implementation for connection.
 * <p>Directional timestamps are visible across network/watchdog threads, and traffic
 * totals use atomic counters. Attached datagrams contribute to general receive statistics;
 * the reliable receive timestamp is reserved for primary reliable receipt.
 * Creation initializes all timestamps, allowing a new connection a full receive window.
 *
 * @see ReliableConnection
 *
 * @since 2.0.0
 */
public class ManagedConnection extends AbstractLogger implements ConnectionOwnership {

    /**
     * Milliseconds per second for receive inactivity calculations.
     */
    private static final long MILLIS_PER_SECOND = 1000L;

    /** Shared identity sequence for reliable and Datagram routes. */
    private static final AtomicLong ID_COUNTER = new AtomicLong(1L);
    /**
     * Grace interval before an unowned connection can be removed.
     */
    private static final long ORPHAN_ALLOWANCE_TIME_IN_MILLISECONDS = 3000L;

    private final long id;
    private final long createdTime;
    private final Object playerAssociationLock;
    private final AtomicReference<AssociatedState> atomicAssociatedState;
    private final AtomicBoolean initialConnectionRequestQueued;
    private final AtomicReference<State> atomicState;
    private final AtomicLong readBytes;
    private final AtomicLong writtenBytes;
    private final AtomicLong readMessages;
    private final AtomicLong droppedPackets;
    private volatile String name;
    private ConnectionManager connectionManager;
    private ApplicationConnection streamConnection;
    private DatagramAssociationScope namedReliableScope;
    private CompletableFuture<Void> streamCleanup;
    private final AtomicReference<Runnable> retirementAction;
    private final AtomicReference<DatagramRoute> datagramConnection;
    private ClientConnection messageConnection;
    private ConnectionFilter connectionFilter;
    private volatile FullQueueWarnings fullQueueWarnings;
    private final Object warningLock;
    private OutboundQueue outboundQueue;
    private ProcessedPacket processedPacket;
    private volatile PendingPacket pendingPacket;
    private volatile boolean outboundFinalPending;
    private volatile PacketReadState packetReadState;
    private volatile TransportKind transportKind;
    private volatile InetSocketAddress reliableRemoteAddress;
    private volatile long inactivatedTime;
    private volatile long lastActivityTime;
    /**
     * Latest receive timestamp across decoded messages and reliable transport reads.
     */
    private volatile long lastReadTime;
    /**
     * Latest outbound activity timestamp, independent of receive liveness.
     */
    private volatile long lastWriteTime;
    /**
     * Latest reliable receipt; attached datagrams must never renew this deadline.
     */
    private volatile long lastReliableReadTime;
    private volatile boolean closeAfterPendingWriteMarked;

    private int maxIdleTimeInSecond;

    /**
     * Constructor.
     *
     * @since 0.6.7
     */
    public ManagedConnection() {
        this.initialConnectionRequestQueued = new AtomicBoolean();
        this.retirementAction = new AtomicReference<>();
        this.datagramConnection = new AtomicReference<>();
        this.warningLock = new Object();
        id = ID_COUNTER.getAndIncrement();
        transportKind = TransportKind.UNKNOWN;
        atomicState = new AtomicReference<>(State.INITIALIZED);
        playerAssociationLock = new Object();
        atomicAssociatedState = new AtomicReference<>(AssociatedState.NONE);
        readBytes = new AtomicLong();
        writtenBytes = new AtomicLong();
        readMessages = new AtomicLong();
        droppedPackets = new AtomicLong();
        long currentTime = now();
        createdTime = currentTime;
        setLastReadTime(currentTime);
        setLastWriteTime(currentTime);
        setLastReliableReadTime(currentTime);

    }


    /**
     * Requires the runtime-owned I/O capability before accessing native transport state.
     *
     * @param connection the physical connection
     * @return the same runtime connection
     * @throws IllegalArgumentException if the connection has no runtime I/O capability
     */
    public static ManagedConnection require(ReliableConnection connection) {
        if (connection instanceof ManagedConnection context) {
            return context;
        }
        throw new IllegalArgumentException("ReliableConnection has no runtime I/O context");
    }

    /**
     * Tests whether the connection is owned by a managed stream endpoint.
     * Metadata-only connections are not eligible for managed companion attachment.
     * @param connection physical connection candidate
     * @return whether the exact runtime connection belongs to a managed stream
     */
    public static boolean hasManagedStream(ReliableConnection connection) {
        return connection instanceof ManagedConnection context && context.hasManagedStream();
    }

    /**
     * Tests whether the exact physical connection belongs to a managed reliable endpoint.
     * @param connection physical connection candidate
     * @return true for a provider-managed Stream or Message connection
     */
    public static boolean hasManagedReliable(ReliableConnection connection) {
        return connection instanceof ManagedConnection context
                && (context.hasManagedStream() || context.hasManagedMessage());
    }

    @Override
    public long getId() {
        return id;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public void setName(String name) {
        this.name = name;
    }

    @Override
    public boolean isAssociatedToPlayer(AssociatedState associatedState) {
        return atomicAssociatedState.get() == associatedState;
    }

    @Override
    public void setAssociatedToPlayer(AssociatedState associatedState) {
        atomicAssociatedState.set(associatedState);
    }

    /**
     * Updates associated state in thread-safe.
     *
     * @param expectedState the current expected state
     * @param newState      new state
     * @return {@code true} if the update is successful, otherwise returns {@code false}
     * @since 0.6.1
     */
    public boolean transitionAssociatedState(AssociatedState expectedState, AssociatedState newState) {
        return atomicAssociatedState.compareAndSet(expectedState, newState);
    }

    /**
     * Reserves the first decoded connection message before asynchronous admission dispatch.
     * Implementations with reusable/custom connection state should supply a physical-connection
     * scoped one-shot reservation; the default preserves the legacy extension contract.
     *
     * @return whether this initial request may be dispatched
     */
    public boolean tryQueueInitialConnectionRequest() {
        return isAssociatedToPlayer(AssociatedState.NONE)
                && initialConnectionRequestQueued.compareAndSet(false, true);
    }

    /**
     * Atomically binds this connection to a player. The connection implementation owns the lock that
     * protects the association state and the player-side connection reference.
     *
     * @param player the player to associate with this connection
     * @return {@code true} when the association was completed, otherwise {@code false}
     */
    public boolean associatePlayer(Player player) {
        if (player == null) {
            throw new NullPointerException("Unable to associate an unavailable player");
        }
        PlayerOwnership ownership = PlayerOwnership.require(player);
        try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
            synchronized (playerAssociationLock) {
                if (isAssociatedToPlayer(AssociatedState.NONE)
                        && !transitionAssociatedState(AssociatedState.NONE, AssociatedState.DOING)) {
                    return false;
                }
                if (!transitionAssociatedState(AssociatedState.DOING, AssociatedState.DONE)) {
                    return false;
                }
                // The identity guard owns the player-side lifecycle. The connection lock keeps the association
                // state stable until that assignment has completed.
                ownership.setConnection(this);
                return true;
            }
        }
    }

    /**
     * Starts closing this connection's player association. A connection that starts closing cannot be
     * associated with a player again.
     *
     * @return {@code true} when the connection had a completed association that requires player
     * cleanup, otherwise {@code false}
     */
    public boolean beginPlayerAssociationClose() {
        synchronized (playerAssociationLock) {
            if (transitionAssociatedState(AssociatedState.DONE, AssociatedState.CLOSING)) {
                return true;
            }
            transitionAssociatedState(AssociatedState.DOING, AssociatedState.CLOSING);
            return false;
        }
    }

    /**
     * Prepares this connection to be replaced by another connection for the same player.
     *
     * <p>The old connection can no longer submit player messages. Unsent queued updates are
     * discarded. The writer keeps its in-flight claim and any admitted final response. The
     * transport remains active so a connection-scoped final response can follow that write.</p>
     */
    public void prepareForReplacement() {
        synchronized (playerAssociationLock) {
            if (!transitionAssociatedState(AssociatedState.DONE, AssociatedState.CLOSING)) {
                transitionAssociatedState(AssociatedState.DOING, AssociatedState.CLOSING);
            }
            if (outboundQueue != null) {
                outboundQueue.discardPending();
            }
        }
    }

    /**
     * Marks this connection to be closed by the network writer after its queued final response has
     * been delivered.
     *
     * <p>This prevents another server flow from closing the socket between queuing a final response
     * and the writer sending it.</p>
     */
    public void markCloseAfterPendingWrite() {
        closeAfterPendingWriteMarked = true;
    }

    @Override
    public boolean isCloseAfterPendingWriteMarked() {
        return closeAfterPendingWriteMarked;
    }

    /**
     * Tracks an admitted terminal response until its exact route closes or times out.
     *
     * @param pending whether terminal drain is active for this physical connection
     */
    public void setOutboundFinalPending(boolean pending) {
        outboundFinalPending = pending;
    }

    @Override
    public boolean isOrphan() {
        return (!outboundFinalPending && !isAssociatedToPlayer(AssociatedState.DONE) &&
                (now() - createdTime) >= ORPHAN_ALLOWANCE_TIME_IN_MILLISECONDS);
    }

    /**
     * Retrieves an outbound queue of connection which is using to send messages to clients side.
     *
     * @return an instance of {@link OutboundQueue}
     */
    public OutboundQueue fetchOutboundQueue() {
        return outboundQueue;
    }

    /**
     * Sets an outbound queue to connection which is using to send messages to clients side.
     *
     * @param outboundQueue an instance of {@link OutboundQueue}
     * @throws IllegalStateException when an illegal queue is in use
     */
    public void configureOutboundQueue(OutboundQueue outboundQueue) {
        this.outboundQueue = outboundQueue;
    }

    /**
     * Reserves an outbound rejection warning slot shared by capacity and policy warnings.
     * Call only after a rejection whose policy permits logging and when
     * WARN logging is enabled. The standard connection permits the first warning immediately, then at
     * most one per 30 seconds for the connection.
     *
     * @return {@code true} when the writer should log this outbound rejection warning
     */
    public boolean pollOutboundQueueFullWarning() {
        return fullQueueWarnings().outbound.shouldWarn();
    }

    private FullQueueWarnings fullQueueWarnings() {
        var warnings = fullQueueWarnings;
        if (warnings == null) {
            synchronized (warningLock) {
                warnings = fullQueueWarnings;
                if (warnings == null) {
                    warnings = new FullQueueWarnings();
                    fullQueueWarnings = warnings;
                }
            }
        }
        return warnings;
    }

    @Override
    public TransportKind getTransportKind() {
        return transportKind;
    }

    @Override
    public boolean hasReliableRoute() {
        return streamConnection != null || messageConnection != null;
    }

    /** Attaches an idempotent cleanup action for connection-owned resource state.
     * Implementations should run the previous action when replacing a registration.
     * @param retirement exact-generation retirement action
     */
    public void attachRetirementAction(Runnable retirement) {
        if (retirement == null) {
            throw new IllegalArgumentException("Retirement action cannot be null");
        }
        Runnable previous;
        synchronized (retirementAction) {
            previous = atomicState.get() == State.TERMINATED
                    ? retirement : retirementAction.getAndSet(retirement);
        }
        if (previous != null) {
            previous.run();
        }
    }

    private void retireConnectionResources() {
        Runnable retirement;
        synchronized (retirementAction) {
            retirement = retirementAction.getAndSet(null);
        }
        if (retirement != null) {
            retirement.run();
        }
    }

    /**
     * Creates a provider-managed Stream connection with the exact named listener scope.
     * @param stream fresh physical provider route
     * @param remote transport-observed peer address
     * @param scope exact named Stream ownership
     * @return configured, not yet activated runtime connection
     * @since 2.0.0
     */
    public static StreamConnection newProviderStream(ApplicationConnection stream,
            InetSocketAddress remote, DatagramAssociationScope scope) {
        if (stream == null || remote == null || remote.getAddress() == null) {
            throw new IllegalArgumentException("Fresh provider stream connection and permitted peer required");
        }
        var typed = new StreamRoute();
        ManagedConnection connection = typed;
        connection.namedReliableScope = Objects.requireNonNull(scope, "scope");
        connection.streamConnection = stream;
        connection.streamCleanup = new CompletableFuture<>();
        connection.configureStreamTransport(remote);
        return typed;
    }

    /**
     * Retrieves the exact named reliable scope assigned before physical connection admission.
     * @return immutable scope identity, or null for a connection without named listener ownership
     * @since 2.0.0
     */
    public DatagramAssociationScope namedReliableScope() {
        return namedReliableScope;
    }

    /**
     * Initializes framing and peer metadata for an unconfigured reliable stream.
     * Physical channel ownership and close remain with the endpoint.
     *
     * @param remote observed, resolved peer address
     * @throws IllegalCallerException if a transport is already configured
     * @throws IllegalArgumentException if the peer is absent
     */
    protected final void configureStreamTransport(InetSocketAddress remote) {
        if (getTransportKind() != TransportKind.UNKNOWN) {
            throw new IllegalCallerException("A reliable transport is already configured");
        }
        if (remote == null || remote.getAddress() == null) {
            throw new IllegalArgumentException("A resolved peer is required");
        }
        transportKind = TransportKind.STREAM;
        reliableRemoteAddress = remote;
        createPacketSocketHandler();
    }

    /**
     * Requests physical stream retirement without waiting for the endpoint callback.
     *
     * @throws IOException if a transport fails synchronously during retirement
     */
    protected void closeStreamTransport() throws IOException {
        if (streamConnection != null) {
            streamConnection.closeAsync();
        }
    }

    /**
     * Creates a physical runtime connection for a reliable message provider.
     * @param provider current provider connection
     * @param remote transport-observed peer address
     * @param scope exact named reliable listener ownership
     * @return configured but inactive connection
     */
    public static MessageConnection newProviderMessage(ClientConnection provider, InetSocketAddress remote,
                                                DatagramAssociationScope scope) {
        var typed = new MessageRoute();
        ManagedConnection connection = typed;
        connection.namedReliableScope = Objects.requireNonNull(scope, "scope");
        connection.configureMessageConnection(provider, remote);
        return typed;
    }

    /**
     * Distinguishes a provider-managed Message route from metadata-only connections.
     * @return whether the exact physical connection has a managed Message route
     */
    public boolean hasManagedMessage() {
        return messageConnection != null;
    }

    /**
     * Distinguishes provider-managed Stream I/O from other reliable routes.
     * @return whether a managed stream endpoint owns this connection
     */
    public boolean hasManagedStream() {
        return streamConnection != null;
    }


    /**
     * Observes cleanup of managed stream state after the physical connection closes.
     *
     * @return the cleanup completion; ordinary connections need no barrier
     */
    public CompletionStage<Void> streamCleanup() {
        return streamCleanup == null ? CompletableFuture.completedStage(null)
                : streamCleanup.minimalCompletionStage();
    }

    @Override
    public SocketAddress getRemoteAddress() {
        return reliableRemoteAddress;
    }

    /**
     * Retrieves the current processing state on a packet.
     *
     * @return the {@link PacketReadState} current processing state
     */
    public PacketReadState getPacketReadState() {
        return packetReadState;
    }

    /**
     * Updates the current processing state on a packet.
     *
     * @param packetReadState the {@link PacketReadState} current processing state
     */
    public void setPacketReadState(PacketReadState packetReadState) {
        this.packetReadState = packetReadState;
    }

    /**
     * Retrieves the current processing packet.
     *
     * @return the {@link ProcessedPacket} current processing packet
     */
    public ProcessedPacket getProcessedPacket() {
        return processedPacket;
    }

    /**
     * Retrieves the pending process packet.
     *
     * @return the {@link PendingPacket} pending process packet
     */
    public PendingPacket getPendingPacket() {
        return pendingPacket;
    }

    @Override
    public Optional<DatagramConnection> getDatagramConnection() {
        var route = datagramConnection.get();
        return route == null ? Optional.empty() : route.view;
    }

    /**
     * Publishes an immutable authenticated companion under the manager's publication lock.
     *
     * @param sender borrowed listener sender
     * @param routingId assigned wire identifier
     * @param remote authenticated peer address
     * @return exact attached companion
     */
    public DatagramConnection attachDatagram(DatagramSender sender, int routingId, SocketAddress remote) {
        var route = new DatagramRoute(this, sender, routingId, remote);
        if (!datagramConnection.compareAndSet(null, route)) {
            throw new IllegalStateException("A Datagram connection is already attached");
        }
        return route;
    }

    /**
     * Detaches only the exact companion, never a later attachment.
     *
     * @param expected exact previous attachment
     * @return whether the attachment was removed
     */
    public boolean detachDatagram(DatagramConnection expected) {
        return expected instanceof DatagramRoute route && datagramConnection.compareAndSet(route, null);
    }

    /**
     * Retrieves the exact provider facade for a reliable message connection.
     * @return the physical provider facade, or {@code null} before configuration
     * @since 2.0.0
     */
    public ClientConnection fetchMessageConnection() {
        return messageConnection;
    }

    /**
     * Configures a fresh physical reliable message connection once.
     * @param provider the owning provider facade
     * @param remote the resolved address observed by the provider
     * @throws IllegalArgumentException if the facade or address is invalid
     * @throws IllegalCallerException if the connection already has a transport
     * @since 2.0.0
     */
    public void configureMessageConnection(ClientConnection provider, InetSocketAddress remote) {
        if (transportKind != TransportKind.UNKNOWN) {
            throw new IllegalCallerException("ReliableConnection already has a transport");
        }
        if (provider == null || remote == null || remote.getAddress() == null
                || provider.transportConnection() == null
                || provider.transportConnection().messages().isEmpty()) {
            throw new IllegalArgumentException("Fresh message connection and resolved peer required");
        }
        messageConnection = provider;
        reliableRemoteAddress = remote;
        transportKind = TransportKind.MESSAGE;
    }

    /**
     * Sets an instance for the connection filter.
     *
     * @param connectionFilter an instance of {@link ConnectionFilter}
     */
    public void configureConnectionFilter(ConnectionFilter connectionFilter) {
        this.connectionFilter = connectionFilter;
    }

    @Override
    public long getCreatedTime() {
        return createdTime;
    }

    @Override
    public long getLastActivityTime() {
        return lastActivityTime;
    }

    private void setLastActivityTime(long timestamp) {
        lastActivityTime = timestamp;
    }

    @Override
    public long getLastReadTime() {
        return lastReadTime;
    }

    /**
     * Sets the last time when the connection receives the last byte of data from client side.
     *
     * @param timestamp the last reading new data time in milliseconds ({@code long} value)
     */
    public void setLastReadTime(long timestamp) {
        lastReadTime = timestamp;
        setLastActivityTime(timestamp);
    }

    @Override
    public long getLastReliableReadTime() {
        return lastReliableReadTime;
    }

    /**
     * Records reliable transport byte receipt and updates general read/activity timestamps.
     *
     * @param timestamp reliable transport receipt time in epoch milliseconds
     */
    public void setLastReliableReadTime(long timestamp) {
        lastReliableReadTime = timestamp;
        setLastReadTime(timestamp);
    }

    @Override
    public long getLastWriteTime() {
        return lastWriteTime;
    }

    /**
     * Sets the last time when the connection sends the last byte of data to client side.
     *
     * @param timestamp the last writing data time in milliseconds ({@code long} value)
     */
    public void setLastWriteTime(long timestamp) {
        lastWriteTime = timestamp;
        setLastActivityTime(timestamp);
    }

    @Override
    public long getReadBytes() {
        return readBytes.get();
    }

    /**
     * Adds transport-received bytes atomically.
     *
     * @param bytes the additional number of binaries ({@code long} value) which the
     *                    connection receives from client side
     * @throws IllegalArgumentException if numberBytes is negative
     */
    public void addReadBytes(long bytes) {
        if (bytes > 0) {
            readBytes.addAndGet(bytes);
            setLastReadTime(now());
        }
    }

    @Override
    public long getWrittenBytes() {
        return writtenBytes.get();
    }

    /**
     * Adds transport-written bytes atomically.
     *
     * @param bytes the additional number of binaries ({@code long} value) which the
     *                    connection sends to client side
     * @throws IllegalArgumentException if numberBytes is negative
     */
    public void addWrittenBytes(long bytes) {
        if (bytes > 0) {
            writtenBytes.addAndGet(bytes);
            setLastWriteTime(now());
        }
    }

    @Override
    public long getReadMessages() {
        return readMessages.get();
    }

    /**
     * Increases the total number of read messages which the connection receives from client side.
     *
     * @since 0.5.0
     */
    public void increaseReadMessages() {
        readMessages.incrementAndGet();
    }

    @Override
    public long getDroppedPackets() {
        return droppedPackets.get();
    }

    /**
     * Increases the total number of dropped packets which violated the connection's policies and is
     * not able to send to client side.
     *
     * @param packets the additional number of dropped packets ({@code integer} value)
     *                      which violated the connection's policies and is not able to send to client
     *                      side
     * @throws IllegalArgumentException if numberPackets is negative
     */
    public void addDroppedPackets(int packets) {
        if (packets > 0) {
            droppedPackets.addAndGet(packets);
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
        maxIdleTimeInSecond = seconds;
    }

    @Override
    public boolean isIdle() {
        return isConnectionIdle();
    }

    private boolean isConnectionIdle() {
        return (maxIdleTimeInSecond > 0) &&
                ((now() - getLastActivityTime()) / MILLIS_PER_SECOND > maxIdleTimeInSecond);
    }

    @Override
    public boolean isActivated() {
        return atomicState.get() == State.ACTIVATED;
    }

    /**
     * Activates the connection (To be able to perform actions, such as reading or writing data). This
     * method should be invoked when the first time connection created, because even if that connection
     * is orphan (without associated player), it should still be able to transfer data.
     */
    public void activate() {
        if (!transitionState(State.INITIALIZED, State.ACTIVATED)) {
            if (isWarnEnabled()) {
                warn("[Invalid States Transition] Expected State: INITIALIZED, New State: ACTIVATED, " +
                        "But The Actual State: ", atomicState.get());
            }
        }
    }

    @Override
    public long getInactivatedTime() {
        return now() - inactivatedTime;
    }

    /**
     * Sets a connection manager instance.
     *
     * @param connectionManager a {@link ConnectionManager} instance
     */
    public void configureConnectionManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    /**
     * Removes itself from management process.
     */
    public void remove() {
        connectionManager.removeConnection(this);
    }

    @Override
    public void close(ConnectionDisconnectMode connectionDisconnectMode,
                      PlayerDisconnectMode playerDisconnectMode) throws IOException {
        // Only the close winner owns the Core cleanup and signals its completion.
        if (!transitionState(State.INITIALIZED, State.TERMINATED)
                && !transitionState(State.ACTIVATED, State.TERMINATED)) {
            return;
        }
        try {
            finishClose(connectionDisconnectMode, playerDisconnectMode);
        } catch (IOException | RuntimeException | Error failure) {
            if (streamCleanup != null) {
                streamCleanup.completeExceptionally(failure);
            }
            throw failure;
        }
        if (streamCleanup != null) {
            streamCleanup.complete(null);
        }
    }

    private void finishClose(ConnectionDisconnectMode connectionDisconnectMode,
                             PlayerDisconnectMode playerDisconnectMode) throws IOException {
        var cleanup = new Cleanup();
        cleanup.attempt(() -> recordDisconnect(connectionDisconnectMode));
        if (connectionFilter != null && reliableRemoteAddress != null) {
            cleanup.attempt(() -> connectionFilter.removeAddress(reliableRemoteAddress.getAddress().getHostAddress()));
        }
        if (outboundQueue != null) {
            cleanup.attempt(outboundQueue::retire);
        }
        cleanup.attempt(this::retireConnectionResources);
        cleanup.attempt(this::closePhysicalTransport);
        if (connectionManager != null) {
            cleanup.attempt(() -> connectionManager.emitEvent(ServerEvent.CONNECTION_CLOSE_REQUESTED, this,
                    connectionDisconnectMode, playerDisconnectMode));
            cleanup.attempt(() -> connectionManager.removeConnection(this));
        }
        cleanup.finish();
    }

    private void recordDisconnect(ConnectionDisconnectMode connectionDisconnectMode) {
        inactivatedTime = now();
        var history = connectionManager == null ? null : connectionManager.getOperationalHistory();
        if (history != null) {
            history.record(id, String.valueOf(transportKind), OperationalHistory.Kind.DISCONNECT,
                    String.valueOf(connectionDisconnectMode));
        }
    }

    private void closePhysicalTransport() throws IOException {
        switch (transportKind) {
            case STREAM:
                closeStreamTransport();
                break;

            case MESSAGE:
                if (messageConnection != null) {
                    messageConnection.closeAsync().whenComplete((ignored, failure) -> {
                        if (failure != null && isWarnEnabled()) {
                            warn("Message connection close failed: ", failure.getClass().getSimpleName());
                        }
                    });
                }
                break;

            default:
                break;
        }
    }

    private boolean transitionState(State expectedState, State newState) {
        return atomicState.compareAndSet(expectedState, newState);
    }

    /**
     * Creates packet handler objects.
     *
     * @since 0.6.7
     */
    protected void createPacketSocketHandler() {
        packetReadState = PacketReadState.WAIT_NEW_PACKET;
        processedPacket = new ProcessedPacket();
        pendingPacket = new PendingPacket();
    }

    private long now() {
        return TimeUtility.currentTimeMillis();
    }

    @Override
    public boolean equals(Object object) {
        if (!(object instanceof ReliableConnection connection)) {
            return false;
        } else {
            return getId() == connection.getId();
        }
    }

    /**
     * It is generally necessary to override the <b>hashCode</b> method whenever
     * equals method is overridden, to maintain the general contract for the
     * hashCode method, which states that equal objects must have equal hash codes.
     *
     * @see <a href="https://imgur.com/x6rEAZE">Formula</a>
     */
    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }

    @Override
    public String toString() {
        return "ReliableConnection{" +
                "id=" + id +
                ", createdTime=" + createdTime +
                ", name='" + name + '\'' +
                ", transportKind=" + transportKind +
                ", reliableRemoteAddress='" +
                (reliableRemoteAddress == null ? "null" :
                        (reliableRemoteAddress.getAddress() + ":" + reliableRemoteAddress.getPort())) + '\'' +
                ", datagramConnection=" + datagramConnection.get() +
                ", maxIdleTimeInSecond=" + maxIdleTimeInSecond +
                ", inactivatedTime=" + inactivatedTime +
                ", lastActivityTime=" + lastActivityTime +
                ", lastReadTime=" + lastReadTime +
                ", lastWriteTime=" + lastWriteTime +
                ", lastReliableReadTime=" + lastReliableReadTime +
                ", readBytes=" + readBytes.get() +
                ", writtenBytes=" + writtenBytes.get() +
                ", readMessages=" + readMessages.get() +
                ", droppedPackets=" + droppedPackets.get() +
                ", state=" + atomicState.get() +
                ", associatedState=" + atomicAssociatedState.get() +
                ", remainingOutboundQueue=" +
                (outboundQueue == null ? 0 : outboundQueue.getSnapshotSize()) +
                '}';
    }

    /** A provider-managed ordered Stream route. */
    private static final class StreamRoute extends ManagedConnection implements StreamConnection {
        /** Creates an unconfigured Stream owner for the provider factory. */
        private StreamRoute() {
        }
    }

    /** A provider-managed complete Message route. */
    private static final class MessageRoute extends ManagedConnection implements MessageConnection {
        /** Creates an unconfigured Message owner for the provider factory. */
        private MessageRoute() {
        }
    }

    /** Immutable authenticated peer and its exact, independently retired association. */
    public static final class DatagramRoute implements DatagramConnection {

        private final long id;
        private final Optional<DatagramConnection> view;
        private final ManagedConnection owner;
        private final DatagramSender sender;
        private final int routingId;
        private final SocketAddress remote;

        /**
         * Captures a validated companion without exposing mutable endpoint state.
         *
         * @param owner exact reliable owner
         * @param sender borrowed listener
         * @param routingId assigned wire identifier
         * @param remote authenticated peer
         */
        private DatagramRoute(ManagedConnection owner, DatagramSender sender, int routingId, SocketAddress remote) {
            this.id = ID_COUNTER.getAndIncrement();
            this.view = Optional.of(this);
            this.owner = owner;
            this.sender = Objects.requireNonNull(sender, "sender");
            this.remote = Objects.requireNonNull(remote, "remote");
            if (routingId < 0) {
                throw new IllegalArgumentException("Invalid Datagram routing identifier");
            }
            this.routingId = routingId;
        }

        @Override
        public long getId() {
            return id;
        }

        @Override
        public TransportKind getTransportKind() {
            return TransportKind.DATAGRAM;
        }

        @Override
        public SocketAddress getRemoteAddress() {
            return remote;
        }

        @Override
        public int getRoutingId() {
            return routingId;
        }

        @Override
        public ReliableConnection getReliableConnection() {
            return owner;
        }

        @Override
        public boolean isActivated() {
            return owner.isActivated() && owner.datagramConnection.get() == this
                    && owner.isAssociatedToPlayer(AssociatedState.DONE);
        }

        @Override
        public boolean isAvailable() {
            return isActivated() && sender.isAvailable();
        }

        /**
         * Provides the sender already authenticated for this exact route.
         *
         * @return the exact borrowed Datagram sender for this association
         */
        public DatagramSender sender() {
            return sender;
        }
    }

    /**
     * Full-queue warning gates are allocated only after the first WARN-enabled rejection.
     */
    static final class FullQueueWarnings {

        private final OutboundRejectionWarning outbound;

        FullQueueWarnings() {
            this(System::nanoTime);
        }

        FullQueueWarnings(LongSupplier clock) {
            outbound = new OutboundRejectionWarning(clock);
        }
    }
}

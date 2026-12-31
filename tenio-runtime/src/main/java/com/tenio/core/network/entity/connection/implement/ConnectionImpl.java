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
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.internal.DatagramConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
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
public class ConnectionImpl extends AbstractLogger implements ConnectionContext {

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
    private final AtomicBoolean initialConnectionRequestQueued = new AtomicBoolean();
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
    private final AtomicReference<Runnable> retirementAction = new AtomicReference<>();
    private final AtomicReference<DatagramRoute> datagramConnection = new AtomicReference<>();
    private ClientConnection messageConnection;
    private ConnectionFilter connectionFilter;
    private volatile FullQueueWarnings fullQueueWarnings;
    private final Object warningLock = new Object();
    private OutboundQueue outboundQueue;
    private ProcessedPacket processedPacket;
    private volatile PendingPacket pendingPacket;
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
    protected ConnectionImpl() {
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
     * Creates a new connection instance.
     *
     * @return a new instance of {@link ReliableConnection}
     */
    public static ReliableConnection newInstance() {
        return new ConnectionImpl();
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

    @Override
    public boolean transitionAssociatedState(AssociatedState expectedState, AssociatedState newState) {
        return atomicAssociatedState.compareAndSet(expectedState, newState);
    }

    @Override
    public boolean tryQueueInitialConnectionRequest() {
        return isAssociatedToPlayer(AssociatedState.NONE)
                && initialConnectionRequestQueued.compareAndSet(false, true);
    }

    @Override
    public boolean associatePlayer(Player player) {
        if (player == null) {
            throw new NullPointerException("Unable to associate an unavailable player");
        }
        PlayerOwnership ownership = PlayerOwnership.require(player);
        synchronized (playerAssociationLock) {
            if (isAssociatedToPlayer(AssociatedState.NONE)
                    && !transitionAssociatedState(AssociatedState.NONE, AssociatedState.DOING)) {
                return false;
            }
            if (!transitionAssociatedState(AssociatedState.DOING, AssociatedState.DONE)) {
                return false;
            }
            // Player ownership owns the player-side monitor. The connection lock keeps the association
            // state stable until that assignment has completed.
            ownership.setConnection(this);
            return true;
        }
    }

    @Override
    public boolean beginPlayerAssociationClose() {
        synchronized (playerAssociationLock) {
            if (transitionAssociatedState(AssociatedState.DONE, AssociatedState.CLOSING)) {
                return true;
            }
            transitionAssociatedState(AssociatedState.DOING, AssociatedState.CLOSING);
            return false;
        }
    }

    @Override
    public void prepareForReplacement() {
        synchronized (playerAssociationLock) {
            if (!transitionAssociatedState(AssociatedState.DONE, AssociatedState.CLOSING)) {
                transitionAssociatedState(AssociatedState.DOING, AssociatedState.CLOSING);
            }
            if (outboundQueue != null) {
                outboundQueue.clear();
            }
        }
    }

    @Override
    public void markCloseAfterPendingWrite() {
        closeAfterPendingWriteMarked = true;
    }

    @Override
    public boolean isCloseAfterPendingWriteMarked() {
        return closeAfterPendingWriteMarked;
    }

    @Override
    public boolean isOrphan() {
        return (!isAssociatedToPlayer(AssociatedState.DONE) &&
                (now() - createdTime) >= ORPHAN_ALLOWANCE_TIME_IN_MILLISECONDS);
    }

    @Override
    public OutboundQueue fetchOutboundQueue() {
        return outboundQueue;
    }

    @Override
    public void configureOutboundQueue(OutboundQueue outboundQueue) {
        this.outboundQueue = outboundQueue;
    }

    @Override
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

    @Override
    public void attachRetirementAction(Runnable retirement) {
        if (retirement == null) {
            throw new IllegalArgumentException("Retirement action cannot be null");
        }
        synchronized (retirementAction) {
            if (atomicState.get() == State.TERMINATED) {
                retirement.run();
                return;
            }
            Runnable previous = retirementAction.getAndSet(retirement);
            if (previous != null) {
                previous.run();
            }
        }
    }

    private void retireConnectionResources() {
        synchronized (retirementAction) {
            Runnable retirement = retirementAction.getAndSet(null);
            if (retirement != null) {
                retirement.run();
            }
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
        ConnectionImpl connection = typed;
        connection.namedReliableScope = Objects.requireNonNull(scope, "scope");
        connection.streamConnection = stream;
        connection.streamCleanup = new CompletableFuture<>();
        connection.configureStreamTransport(remote);
        return typed;
    }

    @Override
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
        ConnectionImpl connection = typed;
        connection.namedReliableScope = Objects.requireNonNull(scope, "scope");
        connection.configureMessageConnection(provider, remote);
        return typed;
    }

    @Override
    public boolean hasManagedMessage() {
        return messageConnection != null;
    }

    @Override
    public boolean hasManagedStream() {
        return streamConnection != null;
    }


    @Override
    public CompletionStage<Void> streamCleanup() {
        return streamCleanup == null ? ConnectionContext.super.streamCleanup()
                : streamCleanup.minimalCompletionStage();
    }

    @Override
    public SocketAddress getRemoteAddress() {
        return reliableRemoteAddress;
    }

    @Override
    public PacketReadState getPacketReadState() {
        return packetReadState;
    }

    @Override
    public void setPacketReadState(PacketReadState packetReadState) {
        this.packetReadState = packetReadState;
    }

    @Override
    public ProcessedPacket getProcessedPacket() {
        return processedPacket;
    }

    @Override
    public PendingPacket getPendingPacket() {
        return pendingPacket;
    }

    @Override
    public Optional<DatagramConnection> getDatagramConnection() {
        var route = datagramConnection.get();
        return route == null ? Optional.empty() : route.view;
    }

    @Override
    public DatagramConnection attachDatagram(DatagramSender sender, int routingId, SocketAddress remote) {
        var route = new DatagramRoute(this, sender, routingId, remote);
        if (!datagramConnection.compareAndSet(null, route)) {
            throw new IllegalStateException("A Datagram connection is already attached");
        }
        return route;
    }

    @Override
    public boolean detachDatagram(DatagramConnection expected) {
        return expected instanceof DatagramRoute route && datagramConnection.compareAndSet(route, null);
    }

    @Override
    public ClientConnection fetchMessageConnection() {
        return messageConnection;
    }

    @Override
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

    @Override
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

    @Override
    public void setLastReadTime(long timestamp) {
        lastReadTime = timestamp;
        setLastActivityTime(timestamp);
    }

    @Override
    public long getLastReliableReadTime() {
        return lastReliableReadTime;
    }

    @Override
    public void setLastReliableReadTime(long timestamp) {
        lastReliableReadTime = timestamp;
        setLastReadTime(timestamp);
    }

    @Override
    public long getLastWriteTime() {
        return lastWriteTime;
    }

    @Override
    public void setLastWriteTime(long timestamp) {
        lastWriteTime = timestamp;
        setLastActivityTime(timestamp);
    }

    @Override
    public long getReadBytes() {
        return readBytes.get();
    }

    @Override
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

    @Override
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

    @Override
    public void increaseReadMessages() {
        readMessages.incrementAndGet();
    }

    @Override
    public long getDroppedPackets() {
        return droppedPackets.get();
    }

    @Override
    public void addDroppedPackets(int packets) {
        if (packets > 0) {
            droppedPackets.addAndGet(packets);
        }
    }

    @Override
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

    @Override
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

    @Override
    public void configureConnectionManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    @Override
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
        inactivatedTime = now();
        var history = connectionManager == null ? null : connectionManager.getOperationalHistory();
        if (history != null) {
            history.record(id, String.valueOf(transportKind), OperationalHistory.Kind.DISCONNECT,
                    String.valueOf(connectionDisconnectMode));
        }

        if (connectionFilter != null && reliableRemoteAddress != null) {
            connectionFilter.removeAddress(reliableRemoteAddress.getAddress().getHostAddress());
        }

        // clear outbound queue
        if (outboundQueue != null) {
            outboundQueue.clear();
        }

        // Retire connection-owned resources before closing the endpoint.
        retireConnectionResources();

        switch (transportKind) {
            case STREAM:
                closeStreamTransport();
                break;

            case MESSAGE:
                if (messageConnection != null) {
                    messageConnection.closeAsync();
                }
                break;

            default:
                break;
        }

        connectionManager.emitEvent(ServerEvent.CONNECTION_CLOSE_REQUESTED, this,
                connectionDisconnectMode, playerDisconnectMode);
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
        processedPacket = ProcessedPacket.newInstance();
        pendingPacket = PendingPacket.newInstance();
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
    private static final class StreamRoute extends ConnectionImpl implements StreamConnection {
        /** Creates an unconfigured Stream owner for the provider factory. */
        private StreamRoute() {
        }
    }

    /** A provider-managed complete Message route. */
    private static final class MessageRoute extends ConnectionImpl implements MessageConnection {
        /** Creates an unconfigured Message owner for the provider factory. */
        private MessageRoute() {
        }
    }

    /** Immutable authenticated peer and its exact, independently retired association. */
    private static final class DatagramRoute implements DatagramConnectionContext {

        private final long id = ID_COUNTER.getAndIncrement();
        private final Optional<DatagramConnection> view = Optional.of(this);
        private final ConnectionImpl owner;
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
        private DatagramRoute(ConnectionImpl owner, DatagramSender sender, int routingId, SocketAddress remote) {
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

        @Override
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

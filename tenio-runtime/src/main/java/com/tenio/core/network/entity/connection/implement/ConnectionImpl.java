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

import com.tenio.common.data.DataCollection;
import com.tenio.common.logger.AbstractLogger;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.exception.InboundQueueFullException;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * The implementation for session.
 * <p>Directional timestamps are visible across network/watchdog threads, and traffic
 * totals use atomic counters. Attached datagrams contribute to general receive statistics;
 * the reliable receive timestamp is reserved for primary reliable receipt.
 * Creation initializes all timestamps, allowing a new connection a full receive window.
 *
 * @see Connection
 *
 * @since 2.0.0
 */
public class ConnectionImpl extends AbstractLogger implements ConnectionContext {

    private static final AtomicLong ID_COUNTER = new AtomicLong(1L);
    private static final long ORPHAN_ALLOWANCE_TIME_IN_MILLISECONDS = 3000L;

    private final long id;
    private final long createdTime;
    private final Object playerAssociationLock;
    private final AtomicReference<AssociatedState> atomicAssociatedState;
    private final AtomicBoolean initialConnectionRequestQueued = new AtomicBoolean();
    private final AtomicReference<State> atomicState;
    private final Thread inboundProcess;
    private final BlockingQueue<DataCollection> inboundQueue;
    private final AtomicInteger inboundQueueCount;
    private final AtomicLong readBytes;
    private final AtomicLong writtenBytes;
    private final AtomicLong readMessages;
    private final AtomicLong droppedPackets;
    private volatile String name;
    private ConnectionManager sessionManager;
    private ApplicationConnection streamConnection;
    private boolean localStreamPilot;
    private DatagramAssociationScope namedStreamScope;
    private CompletableFuture<Void> streamCleanup;
    private final AtomicReference<Runnable> retirementAction = new AtomicReference<>();
    private DatagramSender datagramChannel;
    private ClientConnection messageConnection;
    private ConnectionFilter connectionFilter;
    private int maxInboundQueueSize;
    private AtomicLong inboundFullRejections;
    private SlowQueueWarning inboundQueueWarning;
    private SlowQueueWarning outboundQueueWarning;
    private volatile FullQueueWarnings fullQueueWarnings;
    private OutboundQueue outboundQueue;
    private ProcessedPacket processedPacket;
    private volatile PendingPacket pendingPacket;
    private volatile PacketReadState packetReadState;
    private volatile TransportKind transportKind;
    private volatile InetSocketAddress reliableRemoteAddress;
    private volatile InetSocketAddress datagramRemoteAddress;
    private volatile int datagramConvey;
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
    private volatile boolean datagramAssociated;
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
        datagramConvey = Connection.EMPTY_DATAGRAM_CONVEY_ID;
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

        inboundQueue = new LinkedBlockingQueue<>();
        inboundQueueCount = new AtomicInteger();
        inboundProcess = Thread.ofVirtual().name("session-" + id).unstarted(this::processInboundQueue);
    }

    /**
     * Creates a new session instance.
     *
     * @return a new instance of {@link Connection}
     */
    public static Connection newInstance() {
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
            // Player ownership owns the player-side monitor. The session lock keeps the association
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
    public void enqueueInbound(DataCollection message) {
        synchronized (inboundQueue) {
            int remaining = inboundQueueCount.intValue();
            var warning = inboundQueueWarning;
            if (warning != null && isWarnEnabled()) {
                if (warning.shouldWarn(remaining)) {
                    warn("[Slow Consuming Inbound Queue] Remaining: ", remaining, " > ", this);
                }
            }
            if (maxInboundQueueSize > 0 && remaining >= maxInboundQueueSize) {
                if (inboundFullRejections != null) {
                    inboundFullRejections.incrementAndGet();
                }
                if (isWarnEnabled() && fullQueueWarnings().inbound.shouldWarn(1)) {
                    warn("[Inbound Queue Full] Rejected message; depth: ", remaining,
                            ", capacity: ", maxInboundQueueSize, ", sessionId: ", id);
                }
                throw new InboundQueueFullException(remaining);
            }
            inboundQueue.add(message);
            inboundQueueCount.incrementAndGet();
        }
    }

    @Override
    public void enableInboundQueueMonitoring() {
        inboundFullRejections = new AtomicLong();
    }

    @Override
    public InboundQueueStatistics inboundQueueStatistics() {
        var rejections = inboundFullRejections;
        return rejections == null ? null : new InboundQueueStatistics(
                Math.max(0, inboundQueueCount.get()), maxInboundQueueSize, rejections.get());
    }

    @Override
    public void configureMaxInboundQueueSize(int queueSize) {
        maxInboundQueueSize = queueSize;
    }

    @Override
    public void configureSlowConsumingInboundQueueWarningThreshold(int threshold) {
        inboundQueueWarning = threshold > 0 ? new SlowQueueWarning(threshold) : null;
    }

    @Override
    public void configureSlowConsumingOutboundQueueWarningThreshold(int threshold) {
        outboundQueueWarning = threshold > 0 ? new SlowQueueWarning(threshold) : null;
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
    public int getRemainingSlowConsumingOutboundQueue() {
        var warning = outboundQueueWarning;
        if (warning == null) {
            return 0;
        }
        int remaining = outboundQueue.getSnapshotSize();
        return remaining >= warning.threshold() ? remaining : 0;
    }

    @Override
    public int pollSlowConsumingOutboundQueueWarning() {
        var warning = outboundQueueWarning;
        if (warning == null) {
            return 0;
        }
        int remaining = outboundQueue.getSnapshotSize();
        return warning.shouldWarn(remaining) ? remaining : 0;
    }

    @Override
    public boolean pollOutboundQueueFullWarning() {
        return fullQueueWarnings().outbound.shouldWarn(1);
    }

    private FullQueueWarnings fullQueueWarnings() {
        var warnings = fullQueueWarnings;
        if (warnings == null) {
            synchronized (inboundQueue) {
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
    public boolean isStream() {
        return getTransportKind() == TransportKind.STREAM;
    }

    @Override
    public boolean hasDatagramAssociation() {
        return datagramAssociated;
    }

    @Override
    public boolean hasReliableRoute() {
        return streamConnection != null || messageConnection != null;
    }

    @Override
    public boolean hasDatagramRoute() {
        var sender = datagramChannel;
        return datagramAssociated && datagramRemoteAddress != null && sender != null && sender.isAvailable();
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
     * Configures an explicitly isolated stream pilot.
     *
     * @param connection the one physical staging route
     * @param remote an address already admitted by the active connection filter
     * @return the configured, not yet activated session
     */
    public static Connection newPilotStream(ApplicationConnection connection, InetSocketAddress remote) {
        return newProviderStream(connection, remote, true);
    }

    /**
     * Creates the runtime session for a provider-managed stream connection.
     * @param connection fresh physical provider route
     * @param remote transport-observed peer address
     * @param localOnly whether this is an isolated staging listener
     * @return configured, not yet activated runtime session
     */
    public static Connection newProviderStream(ApplicationConnection connection, InetSocketAddress remote,
            boolean localOnly) {
        return newProviderStream(connection, remote, localOnly, null);
    }

    /**
     * Creates a provider-managed Stream connection with the exact named listener scope.
     * @param connection fresh physical provider route
     * @param remote transport-observed peer address
     * @param localOnly true for isolated historical pilot only
     * @param scope named Stream ownership, or null for historical raw fixtures
     * @return configured, not yet activated runtime connection
     * @since 2.0.0
     */
    public static Connection newProviderStream(ApplicationConnection connection,
            InetSocketAddress remote, boolean localOnly, DatagramAssociationScope scope) {
        if (connection == null || remote == null || remote.getAddress() == null
                || (localOnly && !remote.getAddress().isLoopbackAddress())) {
            throw new IllegalArgumentException("Fresh provider stream connection and permitted peer required");
        }
        var session = new ConnectionImpl();
        session.localStreamPilot = localOnly;
        session.namedStreamScope = scope;
        session.streamConnection = connection;
        session.streamCleanup = new CompletableFuture<>();
        session.configureStreamTransport(remote);
        return session;
    }

    @Override
    public DatagramAssociationScope namedStreamScope() {
        return namedStreamScope;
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
     * @return configured but inactive connection
     */
    public static Connection newProviderMessage(ClientConnection provider, InetSocketAddress remote) {
        var connection = new ConnectionImpl();
        connection.configureMessageConnection(provider, remote);
        return connection;
    }

    @Override
    public boolean hasManagedStream() {
        return streamConnection != null;
    }

    @Override
    public boolean isLocalStreamPilot() {
        return localStreamPilot;
    }

    @Override
    public CompletionStage<Void> streamCleanup() {
        return streamCleanup == null ? ConnectionContext.super.streamCleanup()
                : streamCleanup.minimalCompletionStage();
    }

    @Override
    public boolean isMessage() {
        return getTransportKind() == TransportKind.MESSAGE;
    }

    @Override
    public SocketAddress getReliableRemoteAddress() {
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
    public void configureDatagramChannel(DatagramSender datagramChannel, int datagramConvey) {
        this.datagramChannel = datagramChannel;
        if (this.datagramChannel == null) {
            datagramRemoteAddress = null;
            this.datagramConvey = Connection.EMPTY_DATAGRAM_CONVEY_ID;
            datagramAssociated = false;
        } else {
            this.datagramConvey = datagramConvey;
            datagramAssociated = true;
        }
    }

    @Override
    public DatagramSender fetchDatagramChannel() {
        return datagramChannel;
    }

    @Override
    public int getDatagramConveyId() {
        return datagramConvey;
    }

    @Override
    public SocketAddress getDatagramRemoteAddress() {
        return datagramRemoteAddress;
    }

    @Override
    public void setDatagramRemoteAddress(SocketAddress datagramRemoteAddress) {
        this.datagramRemoteAddress = (InetSocketAddress) datagramRemoteAddress;
    }

    @Override
    public ClientConnection fetchMessageConnection() {
        return messageConnection;
    }

    @Override
    public void configureMessageConnection(ClientConnection provider, InetSocketAddress remote) {
        if (transportKind != TransportKind.UNKNOWN) {
            throw new IllegalCallerException("Connection already has a transport");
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
                ((now() - getLastActivityTime()) / 1000L > maxIdleTimeInSecond);
    }

    @Override
    public boolean isActivated() {
        return atomicState.get() == State.ACTIVATED;
    }

    @Override
    public void activate() {
        if (transitionState(State.INITIALIZED, State.ACTIVATED)) {
            inboundProcess.start();
        } else {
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
    public void configureConnectionManager(ConnectionManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    @Override
    public void remove() {
        sessionManager.removeConnection(this);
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
        var history = sessionManager == null ? null : sessionManager.getOperationalHistory();
        if (history != null) {
            history.record(id, String.valueOf(transportKind), OperationalHistory.Kind.DISCONNECT,
                    String.valueOf(connectionDisconnectMode));
        }

        if (connectionFilter != null && reliableRemoteAddress != null) {
            connectionFilter.removeAddress(reliableRemoteAddress.getAddress().getHostAddress());
        }

        // clear inbound queue
        inboundProcess.interrupt();
        inboundQueue.clear();
        inboundQueueCount.set(0);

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

        sessionManager.emitEvent(ServerEvent.SESSION_WILL_BE_CLOSED, this,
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

    private void processInboundQueue() {
        while (!Thread.currentThread().isInterrupted()) {
            if (atomicState.get() == State.ACTIVATED) {
                try {
                    DataCollection message = inboundQueue.take();
                    inboundQueueCount.decrementAndGet();
                    sessionManager.emitEvent(ServerEvent.SESSION_READ_MESSAGE, this, message);
                } catch (InterruptedException exception) {
                    // InterruptedException is not an error
                    // It’s a signal to stop the thread
                    Thread.currentThread().interrupt();
                } catch (Throwable cause) {
                    if (isErrorEnabled()) {
                        error(cause);
                    }
                }
            }
        }
    }

    private long now() {
        return TimeUtility.currentTimeMillis();
    }

    @Override
    public boolean equals(Object object) {
        if (!(object instanceof Connection session)) {
            return false;
        } else {
            return getId() == session.getId();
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
        return "Session{" +
                "id=" + id +
                ", createdTime=" + createdTime +
                ", name='" + name + '\'' +
                ", transportKind=" + transportKind +
                ", reliableRemoteAddress='" +
                (reliableRemoteAddress == null ? "null" :
                        (reliableRemoteAddress.getAddress() + ":" + reliableRemoteAddress.getPort())) + '\'' +
                ", datagramRemoteAddress='" + (datagramRemoteAddress == null ? "null" :
                (datagramRemoteAddress.getAddress() + ":" + datagramRemoteAddress.getPort())) + '\'' +
                ", datagramConvey=" + datagramConvey +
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
                ", datagramAssociated=" + datagramAssociated +
                ", associatedState=" + atomicAssociatedState.get() +
                ", remainingInboundQueue=" + inboundQueueCount.intValue() +
                ", remainingOutboundQueue=" +
                (outboundQueue == null ? 0 : outboundQueue.getSnapshotSize()) +
                '}';
    }

    /**
     * Full-queue warning gates are allocated only after the first WARN-enabled rejection.
     */
    static final class FullQueueWarnings {

        private final SlowQueueWarning inbound;
        private final SlowQueueWarning outbound;

        FullQueueWarnings() {
            this(System::nanoTime);
        }

        FullQueueWarnings(LongSupplier clock) {
            inbound = new SlowQueueWarning(1, clock);
            outbound = new SlowQueueWarning(1, clock);
        }
    }
}

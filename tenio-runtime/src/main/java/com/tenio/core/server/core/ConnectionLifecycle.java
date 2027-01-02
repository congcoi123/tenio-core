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

package com.tenio.core.server.core;

import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.common.data.DataCollection;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.api.ServerApi;
import com.tenio.core.command.client.AuthenticatedCommandScope;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.CommandMailboxFullException;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.Binding;
import com.tenio.core.entity.internal.PlayerLifecycleGuard;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.service.Service;
import com.tenio.core.service.admission.BoundedAdmission;
import com.tenio.core.service.admission.BoundedAdmission.SubmissionResult;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.DefaultRecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.server.player.PlayerRetirement;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry.RecoveryBinding;
import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.net.SocketAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import com.tenio.core.network.entity.connection.DatagramConnection;
import com.tenio.core.network.define.TransportKind;

/**
 * Coordinates connection authentication, recovery, Datagram association and message routing without a processor request queue.
 *
 * @since 2.0.0
 */
public final class ConnectionLifecycle extends AbstractManager implements Service {

    /**
     * Player disconnect mode parameter.
     */
    private static final int DISCONNECT_MODE_PARAMETER = 2;

    /**
     * Received payload parameter.
     */
    private static final int MESSAGE_PARAMETER = 2;

    private final ServerApi serverApi;
    private final PlayerRetirement retirement;
    private final DatagramChannelManager datagramChannelManager;
    private ConnectionManager connectionManager;
    private PlayerLifecycleManager playerLifecycle;
    private PlayerManager playerManager;
    /** Default maximum live authentication tasks, not a worker count. */
    public static final int DEFAULT_ADMISSION_CAPACITY = 256;
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(10);
    /**
     * Minimum interval between fallback admission-capacity warnings.
     */
    private static final long ADMISSION_WARNING_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(30);
    private final AtomicLong lastAdmissionWarning;
    private int admissionCapacity;
    private BoundedAdmission admission;
    private NetworkReaderStatistic readerStatistics;
    private int maxNumberPlayers;
    private boolean keepPlayerOnDisconnection;
    private DefaultRecoveryManager recoveryManager;
    private RecoveryPolicy recoveryPolicy;
    private ClientCommandManager clientCommandManager;
    private ClientCommandPolicy clientCommandPolicy;
    // Established once before worker publication. No registry queries on the disabled receive path.
    private boolean automaticClientCommands;

    /**
     * Creates the internal connection lifecycle service.
     *
     * @param eventManager           an instance of {@link EventManager}
     * @param serverApi              an instance of {@link ServerApi}
     * @param datagramChannelManager an instance of {@link DatagramChannelManager}
     */
    public ConnectionLifecycle(EventManager eventManager, ServerApi serverApi,
                              DatagramChannelManager datagramChannelManager) {
        super(eventManager);
        this.lastAdmissionWarning = new AtomicLong(Long.MIN_VALUE);
        this.admissionCapacity = DEFAULT_ADMISSION_CAPACITY;
        this.serverApi = serverApi;
        retirement = new PlayerRetirement(serverApi);
        this.datagramChannelManager = datagramChannelManager;
    }


    @Override
    public void initialize() {
        if (admission != null) {
            throw new IllegalStateException("Admission already initialized");
        }
        admission = new BoundedAdmission(admissionCapacity);
        if (clientCommandManager == null) {
            clientCommandManager = new ClientCommandManager();
        }
        clientCommandManager.enableInboundDispatch();
    }

    @Override
    public void start() {
        if (admission == null) {
            throw new IllegalStateException("Initialize admission first");
        }
        if (isInfoEnabled()) {
            info("START ADMISSION", "maxConcurrent=" + admissionCapacity);
        }
    }

    @Override
    public void activate() {
        admission.activate();
    }

    @Override
    public boolean isActivated() {
        return admission != null && admission.isActivated();
    }

    @Override
    public void shutdown() {
        shutdown(System.nanoTime() + SHUTDOWN_TIMEOUT.toNanos());
    }

    /**
     * Fences and drains admission within the shared server shutdown deadline.
     *
     * @param deadline monotonic time at which framework waits should cease
     */
    public void shutdown(long deadline) {
        if (clientCommandManager != null) {
            clientCommandManager.stopDispatching(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())));
        }
        var remaining = Duration.ofNanos(Math.max(0, deadline - System.nanoTime()));
        var limit = remaining.compareTo(SHUTDOWN_TIMEOUT) < 0 ? remaining : SHUTDOWN_TIMEOUT;
        if (admission != null && !admission.close(limit)) {
            if (isWarnEnabled()) {
                warn("Admission shutdown timed out with " + admission.activeCount() + " active tasks");
            }
        }
    }

    @Override
    public void setName(String name) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int getMaximumStartingTimeInMilliseconds() {
        return 0;
    }

    /**
     * Configures the shared limit on live initial reliable login, recovery and Datagram
     * companion-authentication tasks before initialization. Each slot is held until its entire
     * task exits, including blocked callbacks. Saturation rejects without queuing; established
     * gameplay and idle connections do not consume slots.
     *
     * @param capacity positive live-task limit (zero is invalid)
     * @throws IllegalArgumentException if nonpositive or already initialized
     */
    public void setAdmissionCapacity(int capacity) {
        if (capacity < 1 || admission != null) {
            throw new IllegalArgumentException("Set a positive admission capacity before initialization");
        }
        admissionCapacity = capacity;
    }

    private SubmissionResult admit(Runnable task) {
        if (admission == null) {
            return SubmissionResult.NOT_ACCEPTING;
        }
        return admission.submit(() -> {
            try {
                task.run();
            } catch (RuntimeException | Error failure) {
                if (isErrorEnabled()) {
                    error(failure, "Admission task failed");
                }
            }
        });
    }

    private void closeRejectedAdmission(ReliableConnection connection) {
        closeRejectedAdmission(connection, ConnectionDisconnectMode.REFUSED_CONNECTION);
    }

    private void closeRejectedAdmission(ReliableConnection connection, ConnectionDisconnectMode mode) {
        // A synchronous refusal handler can hand the last reliable write and close to the writer.
        // Immediate lifecycle cleanup would retire the transport before the queued reply is sent.
        if (connection.isCloseAfterPendingWriteMarked()) {
            return;
        }
        try {
            connection.close(mode, PlayerDisconnectMode.CONNECTION_LOST);
        } catch (IOException | RuntimeException failure) {
            if (isErrorEnabled()) {
                error(failure, "Rejected admission cleanup failed");
            }
        }
    }

    private void accountRejectedAdmission() {
        if (readerStatistics != null) {
            readerStatistics.updateReadDroppedPackets(1);
        }
    }

    private void notifyAdmissionCapacity(ServerEvent event, Object... params) {
        if (eventManager.hasSubscriber(event)) {
            try {
                eventManager.emit(event, params);
            } catch (RuntimeException failure) {
                if (isErrorEnabled()) {
                    error(failure, "Admission capacity observer failed");
                }
            }
        } else if (isWarnEnabled()) {
            long now = System.nanoTime();
            long previous = lastAdmissionWarning.get();
            if ((previous == Long.MIN_VALUE || now - previous >= ADMISSION_WARNING_INTERVAL_NANOS)
                    && lastAdmissionWarning.compareAndSet(previous, now)) {
                warn("ADMISSION CAPACITY", "Reached max-concurrent-admissions=", admissionCapacity,
                        "; rejected admissions=", admission.rejectedCount());
            }
        }
    }

    private boolean admissionClosed() {
        return admission != null && admission.isClosed();
    }

    /**
     * Subscribes all events on the server.
     *
     * @param supportReliableConnection sets to {@code true} if a reliable {@link TransportKind#STREAM}
     *                                or {@link TransportKind#MESSAGE} path is supported, otherwise returns {@code false}
     * @param supportDatagramChannel  sets to {@code true} if the {@link TransportKind#DATAGRAM}
     *                                is supported, otherwise returns {@code false}
     */
    public void subscribe(boolean supportReliableConnection, boolean supportDatagramChannel) {
        if (supportReliableConnection) {
            eventManager.on(ServerEvent.CONNECTION_REQUESTED, params -> {
                var connection = (ReliableConnection) params[0];
                var message = (DataCollection) params[1];
                var result = admit(() -> {
                    try {
                        processLogin(connection, message);
                    } catch (RuntimeException | Error failure) {
                        closeRejectedAdmission(connection);
                        throw failure;
                    }
                });
                if (result != SubmissionResult.ACCEPTED) {
                    accountRejectedAdmission();
                    // Initial admission reservation cannot be left stranded, even if an observer fails.
                    try {
                        if (result == SubmissionResult.SATURATED) {
                            notifyAdmissionCapacity(ServerEvent.CONNECTION_ESTABLISHED_RESULT,
                                    ConnectionAdmission.admissionCapacityRefused(connection, message));
                        }
                    } finally {
                        closeRejectedAdmission(connection);
                    }
                }
                return null;
            });

            eventManager.on(ServerEvent.CONNECTION_CLOSE_REQUESTED, params -> {
                var connection = (ReliableConnection) params[0];
                var connectionDisconnectMode = (ConnectionDisconnectMode) params[1];
                var playerDisconnectMode = (PlayerDisconnectMode) params[DISCONNECT_MODE_PARAMETER];
                // The closing process should happen immediately on the caller thread
                processConnectionWillBeClosed(connection, connectionDisconnectMode, playerDisconnectMode);

                return null;
            });

            eventManager.on(ServerEvent.CONNECTION_READ_MESSAGE, params -> {
                var connection = (ReliableConnection) params[0];
                var message = (DataCollection) params[1];
                int bytes = params.length > MESSAGE_BYTE_COUNT_PARAMETER
                        ? (int) params[MESSAGE_BYTE_COUNT_PARAMETER] : 0;
                return submitIncoming(connection, message, bytes);
            });
        }

        if (supportDatagramChannel) {
            eventManager.on(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS, params -> {
                var datagramChannel = (DatagramSender) params[0];
                var remoteAddress = (SocketAddress) params[1];
                var message = (DataCollection) params[MESSAGE_PARAMETER];
                var result = admit(() -> processDatagramAccess(datagramChannel, remoteAddress, message));
                if (result != SubmissionResult.ACCEPTED) {
                    accountRejectedAdmission();
                    if (result == SubmissionResult.SATURATED) {
                        // No authenticated Player or return association has been resolved.
                        notifyAdmissionCapacity(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                                null, null,
                                AccessDatagramChannelResult.REACHED_MAX_CONCURRENT_ADMISSIONS);
                    }
                }
                return null;
            });
        }
    }

    /**
     * Configures automatic command routing before processing begins. Cache
     * whether routing is enabled from the startup command registrations and optional policy.
     *
     * @param clientCommandManager the startup command registry
     * @param clientCommandPolicy  the application envelope policy
     */
    public void configureClientCommands(ClientCommandManager clientCommandManager, ClientCommandPolicy clientCommandPolicy) {
        this.clientCommandManager = clientCommandManager;
        this.clientCommandPolicy = clientCommandPolicy;
        automaticClientCommands = clientCommandManager != null && clientCommandPolicy != null && !clientCommandManager.getHandlers().isEmpty();
    }

    /**
     * Installs optional recovery before processing begins.
     *
     * @param recoveryManager manager that owns recovery claims and retained player state
     * @param recoveryPolicy policy for player recovery
     */
    public void configureRecovery(DefaultRecoveryManager recoveryManager, RecoveryPolicy recoveryPolicy) {
        this.recoveryManager = recoveryManager;
        this.recoveryPolicy = recoveryPolicy;
    }

    /**
     * Executes the admitted reliable connection authentication or recovery.
     * @param connection exact initiating connection
     * @param message authentication input
     */
    public void processLogin(ReliableConnection connection, DataCollection message) {
        // Check if it's a reconnection request first

        // We only consider the fresh connection
        if (admissionClosed() || !connection.isActivated() || !ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE, ReliableConnection.AssociatedState.DOING)) {
            return;
        }

        // When it gets disconnected from client side, the server may not recognize it. In this
        // case, the player is remained on the server side, so we should always check this event
        RecoveryManager.Claim recoveryClaim = null;
        RecoveryBinding logicalRecoveryClaim = null;
        Object reconnectedObject = null;
        try {
            var credentials = recoveryPolicy == null ? null : recoveryPolicy.credentials(connection, message);
            if (credentials != null) {
                recoveryClaim = recoveryManager.claim(credentials);
                if (recoveryClaim == null) {
                    connection.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                    return;
                }
                Player claimedPlayer = recoveryClaim.player();
                if (playerLifecycle != null) {
                    logicalRecoveryClaim = playerLifecycle.claimRecovery(claimedPlayer)
                            .orElse(null);
                    if (logicalRecoveryClaim == null) {
                        recoveryManager.revokeClaim(recoveryClaim);
                        connection.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                        return;
                    }
                }
                reconnectedObject = Optional.of(claimedPlayer);
            } else {
                reconnectedObject = eventManager.emit(ServerEvent.PLAYER_CONNECTION_RETRY, connection, message);
            }
        } catch (Exception exception) {
            if (isErrorEnabled()) {
                if (recoveryPolicy == null) {
                    error(exception, "ReliableConnection admission failed");
                } else {
                    error(exception, "Recovery handshake rejected");
                }
            }
            if (recoveryPolicy != null) {
                try {
                    connection.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                } catch (IOException closeFailure) {
                    if (isErrorEnabled()) {
                        error(closeFailure);
                    }
                }
                return;
            }
        }

        // An external authentication callback may have outlived transport closure or shutdown.
        if (admissionClosed() || !connection.isActivated()) {
            if (recoveryClaim != null) {
                recoveryManager.revokeClaim(recoveryClaim);
                if (playerLifecycle != null && logicalRecoveryClaim != null) {
                    playerLifecycle.abortRecovery(logicalRecoveryClaim);
                }
            }
            return;
        }
        // check reconnected case
        if (reconnectedObject != null) {
            Optional<?> playerOptional = (Optional<?>) reconnectedObject;
            if (playerOptional.isPresent()) {
                Player player = (Player) playerOptional.get();
                Optional<ReliableConnection> optionalConnection = player.getConnection();
                if (optionalConnection.isPresent()) {
                    ReliableConnection currentConnection = optionalConnection.get();
                    // This is to ensure that by any chance, the current connection is not the one who is
                    // trying to reconnect
                    if (currentConnection.isActivated() && !currentConnection.equals(connection)) {
                        try {
                            // Make the previous connection unable to submit or receive normal player traffic
                            // before the application sends its final handover notification.
                            ManagedConnection.require(currentConnection).prepareForReplacement();
                            try {
                                eventManager.emit(ServerEvent.PLAYER_CONNECTION_REPLACING, player, currentConnection, connection);
                            } catch (Exception exception) {
                                if (isErrorEnabled()) {
                                    error(exception, "Error while notifying about connection replacement: ", currentConnection);
                                }
                            }
                            // A duplicate-login handler may have queued a final notification with
                            // ConnectionResponse#writeThenClose(). Let the writer deliver that response before it closes
                            // the stale connection; otherwise the client misses the duplicate-login code and
                            // starts reconnecting again.
                            if (!currentConnection.isCloseAfterPendingWriteMarked()) {
                                currentConnection.close(ConnectionDisconnectMode.RECONNECTION, PlayerDisconnectMode.RECONNECTION);
                            }
                        } catch (IOException exception) {
                            if (isErrorEnabled()) {
                                error(exception, "Error while closing old connection: ", currentConnection);
                            }
                        }
                    }
                }

                // In case the server does not want to hold the player when he gets disconnected, the
                // player should be removed from his current room
                // In case the server wants to keep this player, all the current information (room
                // related data) has to be sent to client to get up-to-date
                if (!keepPlayerOnDisconnection && recoveryClaim == null) {
                    // player should leave room (if applicable) first
                    if (player.isInRoom()) {
                        serverApi.leaveRoom(player, PlayerLeaveRoomMode.RECONNECTION);
                    }
                }

                // Connect the player to the new connection only while this connection still owns the
                // DOING state. A concurrent close changes it to NONE and makes this fail.
                boolean attached = attachPlayerToConnection(player, connection, recoveryClaim);
                var history = connectionManager == null ? null : connectionManager.getOperationalHistory();
                if (history != null) {
                    history.record(connection.getId(), String.valueOf(connection.getTransportKind()), OperationalHistory.Kind.RECONNECT, attached ? "resumed" : "attachment failed");
                }
                if (!attached) {
                    if (recoveryClaim != null) {
                        recoveryManager.revokeClaim(recoveryClaim);
                        if (playerLifecycle != null) {
                            playerLifecycle.abortRecovery(logicalRecoveryClaim);
                        }
                    }
                    try {
                        connection.close(ConnectionDisconnectMode.REFUSED_CONNECTION,
                                PlayerDisconnectMode.CONNECTION_LOST);
                    } catch (IOException failure) {
                        if (isErrorEnabled()) {
                            error(failure, "Failed to close a rejected logical association");
                        }
                    }
                    return;
                }
                player.setLastReadTime(now());
                player.setLastWriteTime(now());
                if (recoveryClaim != null) {
                    try {
                        var claim = recoveryClaim;
                        recoveryPolicy.recover(player, connection, () -> recoveryManager.complete(claim));
                        recoveryManager.finish(claim);
                        if (playerLifecycle != null && !playerLifecycle.finishRecovery(logicalRecoveryClaim)) {
                            throw new IllegalStateException("Player incarnation left recovery state during delivery");
                        }
                    } catch (RuntimeException failure) {
                        boolean revoked = recoveryManager.revokeClaim(recoveryClaim);
                        if (playerLifecycle != null) {
                            playerLifecycle.abortRecovery(logicalRecoveryClaim);
                        }
                        if (revoked) {
                            serverApi.logout(player, ConnectionDisconnectMode.EXCEPTION,
                                    PlayerDisconnectMode.CONNECTION_LOST);
                        } else {
                            try {
                                connection.close(ConnectionDisconnectMode.EXCEPTION,
                                        PlayerDisconnectMode.CONNECTION_LOST);
                            } catch (IOException closeFailure) {
                                failure.addSuppressed(closeFailure);
                            }
                        }
                        if (isErrorEnabled()) {
                            error(failure, "Recovery delivery failed");
                        }
                        return;
                    }
                }
                eventManager.emit(ServerEvent.PLAYER_CONNECTION_RESUMED, player, connection);
            } else {
                establishNewPlayerConnection(connection, message);
            }
        } else {
            establishNewPlayerConnection(connection, message);
        }
    }

    private void establishNewPlayerConnection(ReliableConnection connection, DataCollection message) {
        // check the number of current players
        if (playerManager.getSnapshotPlayerCount() >= maxNumberPlayers) {
            try {
                eventManager.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT,
                        ConnectionAdmission.refused(connection, message));
            } finally {
                if (connection.isActivated()) {
                    closeRejectedAdmission(connection, ConnectionDisconnectMode.REACHED_MAX_PLAYERS);
                }
            }
        } else {
            eventManager.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT,
                    ConnectionAdmission.accepted(connection, message));
        }
    }

    // This should be finished quickly because it's processed on the caller thread
    private void processConnectionWillBeClosed(ReliableConnection connection, ConnectionDisconnectMode connectionDisconnectMode,
                                            PlayerDisconnectMode playerDisconnectMode) {
        Player retired = null;
        try {
            if (releaseConnectionAssociation(connection)) {
                // Emit before detaching so applications can observe the exact closing route.
                notifyCloseObserver(ServerEvent.CONNECTION_WILL_BE_CLOSED, connection, playerDisconnectMode);
                String identity = connection.getName();
                var player = identity == null ? null : playerManager.getPlayerByIdentity(identity);
                detachLogicalOwner(connection);
                if (player != null && retireClosedPlayer(identity, player, connection, connectionDisconnectMode,
                        playerDisconnectMode)) {
                    retired = player;
                }
            } else {
                detachLogicalOwner(connection);
            }
        } finally {
            try {
                ManagedConnection.require(connection).setName(null);
                ManagedConnection.require(connection).remove();
            } finally {
                if (retired != null) {
                    retirement.complete(playerManager, eventManager, retired, PlayerLeaveRoomMode.CONNECTION_CLOSED,
                            playerDisconnectMode);
                }
            }
        }
    }

    /**
     * Commits the exact close or retained detach without dispatching membership callbacks.
     */
    private boolean retireClosedPlayer(String identity, Player player, ReliableConnection connection,
                                       ConnectionDisconnectMode connectionMode, PlayerDisconnectMode playerMode) {
        try (var ignored = PlayerLifecycleGuard.acquire(identity)) {
            if (playerManager.getPlayerByIdentity(identity) != player
                    || player.getConnection().orElse(null) != connection) {
                return false;
            }
            boolean retain = shouldKeepPlayerOnDisconnection(keepPlayerOnDisconnection, connectionMode, playerMode);
            if (recoveryManager != null ? recoveryManager.disconnected(player, connectionMode, retain) : retain) {
                PlayerOwnership.require(player).setConnection(null);
                return false;
            }
            if (playerLifecycle != null) {
                playerLifecycle.detach(player, connection);
                if (PlayerOwnership.incarnationOf(player).isPresent() && !playerLifecycle.close(player)) {
                    return false;
                }
            }
            PlayerOwnership.require(player).setConnection(null);
            return retirement.unpublish(playerManager, player);
        }
    }

    /**
     * Delivers a lifecycle observation without letting a failed handler strand an already closed route.
     */
    private void notifyCloseObserver(ServerEvent event, Object subject, PlayerDisconnectMode mode) {
        try {
            eventManager.emit(event, subject, mode);
        } catch (RuntimeException failure) {
            if (isErrorEnabled()) {
                error("Connection close observer failed: ", event.name(), " ", failure.getClass().getSimpleName());
            }
        }
    }

    private void detachLogicalOwner(ReliableConnection connection) {
        if (playerLifecycle != null && connectionManager != null) {
            connectionManager.getConnectionBinding(connection.getId())
                    .ifPresent(binding -> playerLifecycle.detach(connection.getId(), binding));
        }
    }

    private boolean shouldKeepPlayerOnDisconnection(boolean keepPlayerOnDisconnection,
                                                    ConnectionDisconnectMode connectionDisconnectMode,
                                                    PlayerDisconnectMode playerDisconnectMode) {
        return keepPlayerOnDisconnection &&
                !((connectionDisconnectMode == ConnectionDisconnectMode.CLIENT_REQUEST &&
                        playerDisconnectMode == PlayerDisconnectMode.CLIENT_REQUEST)
                        || (connectionDisconnectMode == ConnectionDisconnectMode.IDLE &&
                        playerDisconnectMode == PlayerDisconnectMode.IDLE));
    }

    /**
     * Atomically claims a fresh connection for this player. The connection owns the association lock, so
     * DONE is never handled before the player-side connection reference is available.
     */
    private boolean attachPlayerToConnection(Player player, ReliableConnection connection, RecoveryManager.Claim claim) {
        try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
            if (admissionClosed() || !connection.isActivated()
                    || (recoveryManager != null && (claim == null ? recoveryManager.isRecovering(player)
                            : !recoveryManager.ownsClaim(claim)))
                    || (playerLifecycle != null && playerManager.getPlayerByIdentity(player.getIdentity()) != player)
                    || !ManagedConnection.require(connection).associatePlayer(player)) {
                return false;
            }
            if (playerLifecycle != null) {
                var physical = connectionManager == null ? null
                        : connectionManager.getConnectionBinding(connection.getId()).orElse(null);
                return playerLifecycle.attach(player, connection, physical);
            }
            return true;
        }
    }

    /**
     * Invalidates a connection that is either being associated or already associated. CLOSING is a
     * terminal association state, so an attachment cannot resurrect a connection once close has started.
     */
    private boolean releaseConnectionAssociation(ReliableConnection connection) {
        return ManagedConnection.require(connection).beginPlayerAssociationClose();
    }

    // In this phase, the connection must be bound with a player, a free connection can only be accepted
    // when it is being handled in the connection established phase
    // The common Player execution lane owns decoded message ordering.
    /**
     * Sets the maximum accepted Player and Room lane occupancy before network activation.
     * @param playerCapacity positive outstanding work limit per Player
     * @param roomCapacity positive outstanding work limit per Room
     */
    public void configureMailboxCapacities(int playerCapacity, int roomCapacity) {
        if (admission != null) {
            throw new IllegalStateException("Configure mailbox capacities before initialization");
        }
        if (clientCommandManager == null) {
            clientCommandManager = new ClientCommandManager();
        }
        clientCommandManager.configureMailboxCapacities(playerCapacity, roomCapacity);
    }

    /** Position of the logical payload size in the internal inbound event. */
    private static final int MESSAGE_BYTE_COUNT_PARAMETER = 2;

    private boolean submitIncoming(ReliableConnection connection, DataCollection message, int bytes) {
        if (admissionClosed() || clientCommandManager == null) {
            return false;
        }
        if (!connection.isActivated() || !connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)) {
            return true;
        }
        var player = playerManager.getPlayerByIdentity(connection.getName());
        if (player == null || player.getConnection().orElse(null) != connection) {
            return true;
        }
        var owner = playerLifecycle == null ? null
                : PlayerOwnership.incarnationOf(player).flatMap(playerLifecycle::capture).orElse(null);
        if (playerLifecycle != null && !playerLifecycle.isCurrent(player, connection, owner)) {
            return true;
        }
        try {
            clientCommandManager.submitInbound(player, connection, bytes, () -> {
                if (!admissionClosed() && connection.isActivated()
                        && player.getConnection().orElse(null) == connection
                        && (playerLifecycle == null || playerLifecycle.isCurrent(player, connection, owner))) {
                    processConnectionReadMessage(connection, message);
                }
            });
            return true;
        } catch (CommandMailboxFullException full) {
            // The ingress counts this rejected message once and keeps the connection.
            notifyRequestRejected(player, connection, owner, PlayerRequestRejectionReason.MAILBOX_FULL, null);
            return false;
        }
    }

    private void processConnectionReadMessage(ReliableConnection connection, DataCollection message) {
        ManagedConnection.require(connection).setLastReadTime(TimeUtility.currentTimeMillis());
        ManagedConnection.require(connection).increaseReadMessages();

        if (connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)) {
            var player = playerManager.getPlayerByIdentity(connection.getName());
            if (player == null) {
                if (isErrorEnabled()) {
                    error("No registered player for connection ", connection.getId());
                }
                return;
            }
            // A player can have moved to a replacement connection after this connection queued the
            // message. Never let an older connection mutate the shared game state after that cutover.
            if (player.getConnection().orElse(null) != connection
                    || (playerLifecycle != null && !playerLifecycle.isCurrent(player, connection))) {
                return;
            }
            if (recoveryManager != null) {
                if (!recoveryManager.awaitReady(player)) {
                    // The claim owner and exact-entry expiry own recovery retirement.
                    return;
                }
                if (!connection.isActivated() || player.getConnection().orElse(null) != connection
                        || (playerLifecycle != null && !playerLifecycle.isCurrent(player, connection))) {
                    return;
                }
            }
            if (automaticClientCommands) {
                routeClientCommand(player, connection, message);
                return;
            }
            if (playerLifecycle == null) {
                eventManager.emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message);
            } else {
                var expected = PlayerOwnership.incarnationOf(player).flatMap(playerLifecycle::capture).orElse(null);
                AuthenticatedCommandScope.runIfCurrent(playerLifecycle, player, connection, expected,
                        () -> eventManager.emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message));
            }
        }
    }

    private void routeClientCommand(Player player, ReliableConnection connection, DataCollection message) {
        // Capture the ownership of the actual sender, never a later player-side connection.
        var logical = PlayerOwnership.incarnationOf(player).orElse(null);
        var owner = playerLifecycle == null || logical == null ? null
                : playerLifecycle.capture(logical).orElse(null);
        if (playerLifecycle != null && !playerLifecycle.isCurrent(player, connection, owner)) {
            return;
        }
        final ClientCommandPolicy.CommandRequest command;
        try {
            command = clientCommandPolicy.applyPolicy(message);
        } catch (RuntimeException malformed) {
            // Do not log an untrusted payload or exception text that could contain credentials.
            if (isDebugEnabled()) {
                debug("CLIENT_COMMAND", "Rejected malformed command envelope");
            }
            return;
        }
        if (command == null) {
            return;
        }
        if (clientCommandManager.getHandler(command.code()) == null) {
            if (isDebugEnabled()) {
                debug("CLIENT_COMMAND", "Rejected unknown command code: " + command.code());
            }
            return;
        }
        try {
            boolean notRateLimited = playerLifecycle == null
                    ? clientCommandManager.invoke(command.code(), player, command.content())
                    : clientCommandManager.invokeAuthenticated(command.code(), player, command.content(),
                            playerLifecycle, connection, owner);
            if (!notRateLimited) {
                notifyRequestRejected(player, connection, owner, PlayerRequestRejectionReason.RATE_LIMITED,
                        command.code());
            }
        } catch (CommandMailboxFullException full) {
            accountRejectedAdmission();
            notifyRequestRejected(player, connection, owner, PlayerRequestRejectionReason.MAILBOX_FULL,
                    command.code());
        }
    }

    private void notifyRequestRejected(Player player, ReliableConnection connection, Binding owner,
                                       PlayerRequestRejectionReason reason, Short commandCode) {
        if (admissionClosed() || !connection.isActivated() || player.getConnection().orElse(null) != connection
                || (playerLifecycle != null && !playerLifecycle.isCurrent(player, connection, owner))) {
            return;
        }
        if (!eventManager.hasSubscriber(ServerEvent.PLAYER_REQUEST_REJECTED)) {
            if (isDebugEnabled()) {
                debug("CLIENT_COMMAND", "Rejected request: ", reason, " command: ", commandCode);
            }
            return;
        }
        // Do not enqueue another callback into the already saturated mailbox. The application must
        // keep this synchronous notification short and nonblocking. Replies remain generation-fenced.
        try {
            Runnable notify = () -> eventManager.emit(ServerEvent.PLAYER_REQUEST_REJECTED, player, reason, commandCode);
            if (playerLifecycle == null) {
                notify.run();
            } else {
                AuthenticatedCommandScope.runIfCurrent(playerLifecycle, player, connection, owner, notify);
            }
        } catch (RuntimeException failure) {
            if (isErrorEnabled()) {
                error(failure, "Player request rejection observer failed");
            }
        }
    }

    /**
     * Executes the admitted Datagram companion authentication.
     * @param datagramChannel exact provider return route
     * @param remoteAddress observed peer
     * @param message authentication input
     */
    public void processDatagramAccess(DatagramSender datagramChannel,
            SocketAddress remoteAddress, DataCollection message) {

        if (admissionClosed()) {
            return;
        }
        // verify the datagram channel accessing request
        Object checkingPlayer = null;
        try {
            checkingPlayer = eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION, message);
        } catch (Exception exception) {
            if (isErrorEnabled()) {
                error(exception, "Datagram admission failed");
            }
        }

        if (admissionClosed() || !(checkingPlayer instanceof Optional<?> optionalPlayer)) {
            return;
        }

        if (optionalPlayer.isEmpty()) {
            eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                    null, null, AccessDatagramChannelResult.PLAYER_NOT_FOUND);
        } else {
            Player player = (Player) optionalPlayer.get();
            var current = player.getConnection();
            if (!player.containsConnection() || current.isEmpty()) {
                eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                        player, null, AccessDatagramChannelResult.CONNECTION_NOT_FOUND);
            } else {
                ReliableConnection connection = current.orElseThrow();
                if (playerLifecycle != null && !playerLifecycle.isCurrent(player, connection)) {
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, null, AccessDatagramChannelResult.CONNECTION_NOT_FOUND);
                } else if (!(connection.getTransportKind() == TransportKind.STREAM) && !(connection.getTransportKind() == TransportKind.MESSAGE)) {
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, null, AccessDatagramChannelResult.INVALID_TRANSPORT_KIND);
                } else if (ManagedConnection.hasManagedReliable(connection)) {
                    int datagramRoutingId = datagramChannelManager.nextDatagramRoutingId();
                    if (datagramRoutingId == DatagramChannelManager.ROUTING_ID_EXHAUSTED) {
                        eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                                player, null, AccessDatagramChannelResult.ROUTING_ID_EXHAUSTED);
                        return;
                    }
                    Optional<DatagramConnection> attached;
                    try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
                        attached = !admissionClosed() && player.getConnection().orElse(null) == connection
                                && (playerLifecycle == null || playerLifecycle.isCurrent(player, connection))
                                ? connectionManager.attachAuthenticatedDatagram(
                                        datagramChannel, datagramRoutingId, connection, remoteAddress)
                                : Optional.empty();
                    }
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, attached.orElse(null),
                            attached.isPresent() ? AccessDatagramChannelResult.SUCCESS
                                    : AccessDatagramChannelResult.INVALID_TRANSPORT_KIND);
                } else {
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, null,
                            AccessDatagramChannelResult.INVALID_TRANSPORT_KIND);
                }
            }
        }
    }

    private long now() {
        return TimeUtility.currentTimeMillis();
    }

    @Override
    public String getName() {
        return "connection-admission";
    }

    /**
     * Sets the admission precheck for new registered Players. Retained detached Players and
     * connectionless bots also count. The Player registry enforces the same configured bound
     * atomically during registration. Existing validated recovery does not create another Player.
     *
     * @param maxNumberPlayers positive maximum number of registered Players
     */
    public void setMaxNumberPlayers(int maxNumberPlayers) {
        this.maxNumberPlayers = maxNumberPlayers;
    }

    /**
     * Configures retention of a detached Player for a later authenticated reconnection.
     *
     * @param keepPlayerOnDisconnection whether eligible disconnected Players are retained
     */
    public void setKeepPlayerOnDisconnection(boolean keepPlayerOnDisconnection) {
        this.keepPlayerOnDisconnection = keepPlayerOnDisconnection;
    }

    /**
     * Sets a connection manager instance.
     *
     * @param connectionManager a {@link ConnectionManager} instance
     */
    public void setConnectionManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    /**
     * Sets the authenticated Player lifecycle authority before processing starts.
     *
     * @param playerLifecycle the server-owned player lifecycle authority
     * @since 2.0.0
     */
    public void setPlayerLifecycleManager(PlayerLifecycleManager playerLifecycle) {
        this.playerLifecycle = playerLifecycle;
    }

    /**
     * Sets a player manager for the server which is used to manage all players.
     *
     * @param playerManager an instance of {@link PlayerManager}
     */
    public void setPlayerManager(PlayerManager playerManager) {
        this.playerManager = playerManager;
    }

    /**
     * Sets a network reader statistic instance which takes responsibility recording the
     * receiving data from clients.
     *
     * @param networkReaderStatistic a {@link NetworkReaderStatistic} instance
     */
    public void setNetworkReaderStatistic(NetworkReaderStatistic networkReaderStatistic) {
        readerStatistics = networkReaderStatistic;
    }


}

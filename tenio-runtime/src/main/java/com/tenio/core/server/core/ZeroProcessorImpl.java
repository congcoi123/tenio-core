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

import com.tenio.common.data.DataCollection;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.api.ServerApi;
import com.tenio.core.command.client.AuthenticatedCommandScope;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.inbound.Request;
import com.tenio.core.network.entity.inbound.implement.ConnectionRequest;
import com.tenio.core.network.entity.inbound.implement.DatagramRequest;
import com.tenio.core.network.entity.inbound.policy.RequestPolicy;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.manager.DatagramChannelManager;
import com.tenio.core.processor.AbstractProcessor;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.server.session.PlayerLifecycleManager;
import com.tenio.core.session.internal.PlayerIncarnationRegistry.RecoveryBinding;
import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.net.SocketAddress;
import java.util.Optional;
import java.util.concurrent.RejectedExecutionException;

/**
 * The implementation for the processor service.
 *
 * @see ZeroProcessor
 */
public final class ZeroProcessorImpl extends AbstractProcessor implements ZeroProcessor {

    private final ServerApi serverApi;
    private final DatagramChannelManager datagramChannelManager;
    private ConnectionManager connectionManager;
    private PlayerLifecycleManager sessionManager;
    private PlayerManager playerManager;
    private RequestPolicy requestPolicy;
    private int maxNumberPlayers;
    private boolean keepPlayerOnDisconnection;
    private RecoveryManager recoveryManager;
    private RecoveryPolicy recoveryPolicy;
    private ClientCommandManager clientCommandManager;
    private ClientCommandPolicy clientCommandPolicy;
    // Established once before worker publication. No registry queries on the disabled receive path.
    private boolean automaticClientCommands;

    private ZeroProcessorImpl(EventManager eventManager, ServerApi serverApi,
                              DatagramChannelManager datagramChannelManager) {
        super(eventManager);
        this.serverApi = serverApi;
        this.datagramChannelManager = datagramChannelManager;
    }

    /**
     * Retrieves a new instance of internal processor.
     *
     * @param eventManager           an instance of {@link EventManager}
     * @param serverApi              an instance of {@link ServerApi}
     * @param datagramChannelManager an instance of {@link DatagramChannelManager}
     * @return a new instance of {@link ZeroProcessor}
     */
    public static ZeroProcessorImpl newInstance(EventManager eventManager,
                                                ServerApi serverApi,
                                                DatagramChannelManager datagramChannelManager) {
        return new ZeroProcessorImpl(eventManager, serverApi, datagramChannelManager);
    }

    @Override
    public void initialize() {
        super.initialize();
    }

    @Override
    public void subscribe(boolean supportSocketConnection, boolean supportDatagramChannel) {
        if (supportSocketConnection) {
            eventManager.on(ServerEvent.SESSION_REQUEST_CONNECTION, params -> {
                var session = (Connection) params[0];
                var message = (DataCollection) params[1];
                var request = ConnectionRequest.newInstance().setEvent(ServerEvent.SESSION_REQUEST_CONNECTION);
                request.setSender(session);
                request.setMessage(message);
                if (requestPolicy != null) {
                    requestPolicy.applyPolicy(request);
                }
                enqueueRequest(request);

                return null;
            });

            eventManager.on(ServerEvent.SESSION_WILL_BE_CLOSED, params -> {
                var session = (Connection) params[0];
                var connectionDisconnectMode = (ConnectionDisconnectMode) params[1];
                var playerDisconnectMode = (PlayerDisconnectMode) params[2];
                // The closing process should happen immediately on the caller thread
                // That's why we DID NOT mark the event SESSION_WILL_BE_CLOSED as @Asynchronous
                processSessionWillBeClosed(session, connectionDisconnectMode, playerDisconnectMode);

                return null;
            });

            eventManager.on(ServerEvent.SESSION_READ_MESSAGE, params -> {
                var session = (Connection) params[0];
                var message = (DataCollection) params[1];
                processSessionReadMessage(session, message);

                return null;
            });
        }

        if (supportDatagramChannel) {
            eventManager.on(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS, params -> {
                var datagramChannel = (DatagramSender) params[0];
                var remoteAddress = (SocketAddress) params[1];
                var message = (DataCollection) params[2];
                var request = DatagramRequest.newInstance().setEvent(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS);
                request.setSender(datagramChannel);
                request.setRemoteAddress(remoteAddress);
                request.setMessage(message);
                if (requestPolicy != null) {
                    requestPolicy.applyPolicy(request);
                }
                enqueueRequest(request);

                return null;
            });
        }
    }

    @Override
    public void subscribe() {
        // Do nothing
    }

    @Override
    public void setRequestPolicy(RequestPolicy requestPolicy) {
        this.requestPolicy = requestPolicy;
    }

    @Override
    public void processRequest(Request request) {
        switch (request.getEvent()) {
            case SESSION_REQUEST_CONNECTION -> processSessionRequestsConnection(request);
            case DATAGRAM_CHANNEL_REQUEST_ACCESS -> processDatagramChannelRequestsAccess(request);
            default -> {
                // do nothing
            }
        }
    }

    @Override
    public void configureClientCommands(ClientCommandManager clientCommandManager, ClientCommandPolicy clientCommandPolicy) {
        this.clientCommandManager = clientCommandManager;
        this.clientCommandPolicy = clientCommandPolicy;
        automaticClientCommands = clientCommandManager != null && clientCommandPolicy != null && !clientCommandManager.getHandlers().isEmpty();
    }

    @Override
    public void configureRecovery(RecoveryManager recoveryManager, RecoveryPolicy recoveryPolicy) {
        this.recoveryManager = recoveryManager;
        this.recoveryPolicy = recoveryPolicy;
    }

    private void processSessionRequestsConnection(Request request) {
        // Check if it's a reconnection request first
        var session = (Connection) request.getSender();

        // We only consider the fresh session
        if (!session.isActivated() || !ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE, Connection.AssociatedState.DOING)) {
            return;
        }

        var message = request.getMessage();

        // When it gets disconnected from client side, the server may not recognize it. In this
        // case, the player is remained on the server side, so we should always check this event
        RecoveryManager.Claim recoveryClaim = null;
        RecoveryBinding logicalRecoveryClaim = null;
        Object reconnectedObject = null;
        try {
            var credentials = recoveryPolicy == null ? null : recoveryPolicy.credentials(session, message);
            if (credentials != null) {
                recoveryClaim = recoveryManager.claim(credentials);
                if (recoveryClaim == null) {
                    session.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                    return;
                }
                Player claimedPlayer = recoveryClaim.player();
                if (sessionManager != null) {
                    logicalRecoveryClaim = sessionManager.claimRecovery(claimedPlayer)
                            .orElse(null);
                    if (logicalRecoveryClaim == null) {
                        recoveryManager.revoke(claimedPlayer);
                        session.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                        return;
                    }
                }
                reconnectedObject = Optional.of(claimedPlayer);
            } else {
                reconnectedObject = eventManager.emit(ServerEvent.PLAYER_CONNECTION_RETRY, session, message);
            }
        } catch (Exception exception) {
            if (isErrorEnabled()) {
                if (recoveryPolicy == null) {
                    error(exception, request);
                } else {
                    error(exception, "Recovery handshake rejected");
                }
            }
            if (recoveryPolicy != null) {
                try {
                    session.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                } catch (IOException closeFailure) {
                    if (isErrorEnabled()) {
                        error(closeFailure);
                    }
                }
                return;
            }
        }

        // check reconnected case
        if (reconnectedObject != null) {
            Optional<?> playerOptional = (Optional<?>) reconnectedObject;
            if (playerOptional.isPresent()) {
                Player player = (Player) playerOptional.get();
                Optional<Connection> optionalSession = player.getConnection();
                if (optionalSession.isPresent()) {
                    Connection currentSession = optionalSession.get();
                    // This is to ensure that by any chance, the current session is not the one who is
                    // trying to reconnect
                    if (currentSession.isActivated() && !currentSession.equals(session)) {
                        try {
                            // Make the previous connection unable to submit or receive normal player traffic
                            // before the application sends its final handover notification.
                            ConnectionContext.require(currentSession).prepareForReplacement();
                            try {
                                eventManager.emit(ServerEvent.PLAYER_CONNECTION_REPLACING, player, currentSession, session);
                            } catch (Exception exception) {
                                if (isErrorEnabled()) {
                                    error(exception, "Error while notifying about connection replacement: ", currentSession);
                                }
                            }
                            // A duplicate-login handler may have queued a final notification with
                            // ConnectionResponse#writeThenClose(). Let the writer deliver that response before it closes
                            // the stale session; otherwise the client misses the duplicate-login code and
                            // starts reconnecting again.
                            if (!currentSession.isCloseAfterPendingWriteMarked()) {
                                currentSession.close(ConnectionDisconnectMode.RECONNECTION, PlayerDisconnectMode.RECONNECTION);
                            }
                        } catch (IOException exception) {
                            if (isErrorEnabled()) {
                                error(exception, "Error while closing old session: ", currentSession);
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

                // Connect the player to the new session only while this session still owns the
                // DOING state. A concurrent close changes it to NONE and makes this fail.
                boolean attached = attachPlayerToSession(player, session);
                var history = connectionManager == null ? null : connectionManager.getOperationalHistory();
                if (history != null) {
                    history.record(session.getId(), String.valueOf(session.getTransportKind()), OperationalHistory.Kind.RECONNECT, attached ? "resumed" : "attachment failed");
                }
                if (!attached) {
                    if (recoveryClaim != null) {
                        recoveryManager.revoke(player);
                        if (sessionManager != null) {
                            sessionManager.abortRecovery(logicalRecoveryClaim);
                        }
                    }
                    try {
                        session.close(ConnectionDisconnectMode.REFUSED_CONNECTION,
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
                        recoveryPolicy.recover(player, session, () -> recoveryManager.complete(claim));
                        recoveryManager.finish(claim);
                        if (sessionManager != null && !sessionManager.finishRecovery(logicalRecoveryClaim)) {
                            throw new IllegalStateException("Logical player session left recovery state during delivery");
                        }
                    } catch (RuntimeException failure) {
                        recoveryManager.revoke(player);
                        if (sessionManager != null) {
                            sessionManager.abortRecovery(logicalRecoveryClaim);
                        }
                        serverApi.logout(player, ConnectionDisconnectMode.EXCEPTION, PlayerDisconnectMode.CONNECTION_LOST);
                        if (isErrorEnabled()) {
                            error(failure, "Recovery delivery failed");
                        }
                        return;
                    }
                }
                eventManager.emit(ServerEvent.PLAYER_CONNECTION_RESUMED, player, session);
            } else {
                establishNewPlayerConnection(session, message);
            }
        } else {
            establishNewPlayerConnection(session, message);
        }
    }

    private void establishNewPlayerConnection(Connection session, DataCollection message) {
        // check the number of current players
        if (playerManager.getSnapshotPlayerCount() >= maxNumberPlayers) {
            eventManager.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, session, message, ConnectionEstablishedResult.REACHED_MAX_CONNECTION);
            try {
                if (session.isActivated()) {
                    session.close(ConnectionDisconnectMode.REACHED_MAX_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                }
            } catch (IOException exception) {
                if (isErrorEnabled()) {
                    error(exception, "Session closed with error: ", session.toString());
                }
            }
        } else {
            eventManager.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, session, message, ConnectionEstablishedResult.SUCCESS);
        }
    }

    // This should be finished quickly because it's processed on the caller thread
    private void processSessionWillBeClosed(Connection session, ConnectionDisconnectMode connectionDisconnectMode,
                                            PlayerDisconnectMode playerDisconnectMode) {
        boolean wasAssociated = releaseSessionAssociation(session);
        if (wasAssociated) {
            // The session is still available to handlers here. Emit before detaching it from the player
            // or removing it, so applications can observe every associated connection close.
            eventManager.emit(ServerEvent.CONNECTION_WILL_BE_CLOSED, session, playerDisconnectMode);
            String playerIdentity = session.getName();
            var player = playerIdentity == null ? null : playerManager.getPlayerByIdentity(playerIdentity);
            detachLogicalOwner(session);
            // the player maybe existed
            if (player != null) {
                synchronized (player) {
                    // A reconnect may have bound a newer session already. A stale close must not
                    // unsubscribe, remove, or clear that player.
                    if (player.getConnection().orElse(null) == session) {
                        boolean retainUnenrolled = shouldKeepPlayerOnDisconnection(keepPlayerOnDisconnection, connectionDisconnectMode, playerDisconnectMode);
                        if (recoveryManager != null
                                ? recoveryManager.disconnected(player, connectionDisconnectMode, retainUnenrolled)
                                : retainUnenrolled) {
                            // Retain room and channel state for reconnection, but detach the closed session.
                            PlayerOwnership.require(player).setConnection(null);
                        } else {
                            // Keep the current session bound until all destructive cleanup has completed.
                            serverApi.unsubscribeFromAllChannels(player);
                            if (player.isInRoom()) {
                                serverApi.leaveRoom(player, PlayerLeaveRoomMode.SESSION_CLOSED);
                            }
                            eventManager.emit(ServerEvent.DISCONNECT_PLAYER, player, playerDisconnectMode);

                            PlayerOwnership.require(player).setConnection(null);
                            var replication = serverApi.getStateReplication();
                            if (replication != null) {
                                replication.removePlayer(player.getIdentity());
                            }
                            var directory = serverApi.getRoomDirectory();
                            if (directory != null) {
                                directory.release(player.getIdentity());
                            }
                            if (sessionManager != null) {
                                sessionManager.detach(player, session);
                                sessionManager.close(player);
                            }
                            playerManager.removePlayerByIdentity(player.getIdentity());
                            player.clean();
                        }
                    }
                }
            } else {
                if (isDebugEnabled()) {
                    debug("SESSION WILL BE REMOVED", "The player ", session.getName(), " should be presented, but it was not");
                }
            }
        } else {
            detachLogicalOwner(session);
        }
        ConnectionContext.require(session).setName(null);
        ConnectionContext.require(session).remove();
    }

    private void detachLogicalOwner(Connection connection) {
        if (sessionManager != null && connectionManager != null) {
            connectionManager.getConnectionBinding(connection.getId())
                    .ifPresent(binding -> sessionManager.detach(connection.getId(), binding));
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
     * Atomically claims a fresh session for this player. The session owns the association lock, so
     * DONE is never handled before the player-side session reference is available.
     */
    private boolean attachPlayerToSession(Player player, Connection connection) {
        if (!ConnectionContext.require(connection).associatePlayer(player)) {
            return false;
        }
        if (sessionManager != null) {
            var physical = connectionManager == null ? null
                    : connectionManager.getConnectionBinding(connection.getId()).orElse(null);
            return sessionManager.attach(player, connection, physical);
        }
        return true;
    }

    /**
     * Invalidates a session that is either being associated or already associated. CLOSING is a
     * terminal association state, so an attachment cannot resurrect a session once close has started.
     */
    private boolean releaseSessionAssociation(Connection session) {
        return ConnectionContext.require(session).beginPlayerAssociationClose();
    }

    // In this phase, the session must be bound with a player, a free session can only be accepted
    // when it is being handled in the connection established phase
    // NOTE: Since version 0.7.0, this kind of request doesn't need to get in the processor queue as it's using
    // its independent session queue (thanks to virtual thread)
    private void processSessionReadMessage(Connection session, DataCollection message) {
        ConnectionContext.require(session).setLastReadTime(TimeUtility.currentTimeMillis());
        ConnectionContext.require(session).increaseReadMessages();

        if (session.isAssociatedToPlayer(Connection.AssociatedState.DONE)) {
            var player = playerManager.getPlayerByIdentity(session.getName());
            if (player == null) {
                if (isErrorEnabled()) {
                    error(new IllegalArgumentException(String.format("Unable to find player for the session: %s", session)));
                }
                return;
            }
            // A player can have moved to a replacement connection after this session queued the
            // message. Never let an older connection mutate the shared game state after that cutover.
            if (player.getConnection().orElse(null) != session
                    || (sessionManager != null && !sessionManager.isCurrent(player, session))) {
                return;
            }
            if (recoveryManager != null && recoveryManager.isRecovering(player)) {
                if (!recoveryManager.awaitReady(player)) {
                    recoveryManager.revoke(player);
                    try {
                        session.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                    } catch (IOException failure) {
                        if (isErrorEnabled()) {
                            error(failure);
                        }
                    }
                    return;
                }
                if (!session.isActivated() || player.getConnection().orElse(null) != session
                        || (sessionManager != null && !sessionManager.isCurrent(player, session))) {
                    return;
                }
            }
            if (automaticClientCommands) {
                routeClientCommand(player, session, message);
                return;
            }
            if (sessionManager == null) {
                eventManager.emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message);
            } else {
                var expected = PlayerOwnership.incarnationOf(player).flatMap(sessionManager::capture).orElse(null);
                AuthenticatedCommandScope.runIfCurrent(sessionManager, player, session, expected,
                        () -> eventManager.emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message));
            }
        }
    }

    private void routeClientCommand(Player player, Connection connection, DataCollection message) {
        // Capture the ownership of the actual sender, never a later player-side connection.
        var logical = PlayerOwnership.incarnationOf(player).orElse(null);
        var owner = sessionManager == null || logical == null ? null
                : sessionManager.capture(logical).orElse(null);
        if (sessionManager != null && !sessionManager.isCurrent(player, connection, owner)) {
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
            if (sessionManager == null) {
                clientCommandManager.invoke(command.code(), player, command.content());
            } else {
                clientCommandManager.invokeAuthenticated(command.code(), player, command.content(),
                        sessionManager, connection, owner);
            }
        } catch (RejectedExecutionException full) {
            if (isDebugEnabled()) {
                debug("CLIENT_COMMAND", "Rejected command: execution mailbox is full");
            }
        }
    }

    private void processDatagramChannelRequestsAccess(Request request) {
        var message = request.getMessage();

        // verify the datagram channel accessing request
        Object checkingPlayer = null;
        try {
            checkingPlayer = eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION, message);
        } catch (Exception exception) {
            if (isErrorEnabled()) {
                error(exception, request);
            }
        }

        if (!(checkingPlayer instanceof Optional<?> optionalPlayer)) {
            return;
        }

        if (optionalPlayer.isEmpty()) {
            eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                    null, Connection.EMPTY_DATAGRAM_CONVEY_ID, AccessDatagramChannelResult.PLAYER_NOT_FOUND);
        } else {
            Player player = (Player) optionalPlayer.get();
            if (!player.containsConnection() || player.getConnection().isEmpty()) {
                eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                        player, Connection.EMPTY_DATAGRAM_CONVEY_ID, AccessDatagramChannelResult.SESSION_NOT_FOUND);
            } else {
                Connection session = player.getConnection().get();
                if (sessionManager != null && !sessionManager.isCurrent(player, session)) {
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, Connection.EMPTY_DATAGRAM_CONVEY_ID, AccessDatagramChannelResult.SESSION_NOT_FOUND);
                } else if (!session.isStream()) {
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, Connection.EMPTY_DATAGRAM_CONVEY_ID, AccessDatagramChannelResult.INVALID_SESSION_PROTOCOL);
                } else if (ConnectionContext.hasManagedStream(session)) {
                    int udpConvey = datagramChannelManager.nextDatagramConveyId();
                    boolean attached;
                    synchronized (player) {
                        attached = player.getConnection().orElse(null) == session
                                && (sessionManager == null || sessionManager.isCurrent(player, session))
                                && connectionManager.attachAuthenticatedDatagram(
                                        (DatagramSender) request.getSender(), udpConvey,
                                        session, request.getRemoteAddress());
                    }
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, attached ? udpConvey : Connection.EMPTY_DATAGRAM_CONVEY_ID,
                            attached ? AccessDatagramChannelResult.SUCCESS
                                    : AccessDatagramChannelResult.INVALID_SESSION_PROTOCOL);
                } else if (DatagramAssociationScope.isScoped((DatagramSender) request.getSender())) {
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, Connection.EMPTY_DATAGRAM_CONVEY_ID,
                            AccessDatagramChannelResult.INVALID_SESSION_PROTOCOL);
                } else {
                    var udpConvey = datagramChannelManager.nextDatagramConveyId();
                    var datagramChannel = (DatagramSender) request.getSender();
                    var remoteAddress = request.getRemoteAddress();

                    boolean attached;
                    synchronized (player) {
                        attached = sessionManager == null || sessionManager.isCurrent(player, session);
                        if (attached) {
                            ConnectionContext.require(session).setDatagramRemoteAddress(remoteAddress);
                            connectionManager.addDatagramForConnection(datagramChannel, udpConvey, session);
                        }
                    }
                    eventManager.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
                            player, attached ? udpConvey : Connection.EMPTY_DATAGRAM_CONVEY_ID,
                            attached ? AccessDatagramChannelResult.SUCCESS : AccessDatagramChannelResult.SESSION_NOT_FOUND);
                }
            }
        }
    }

    private long now() {
        return TimeUtility.currentTimeMillis();
    }

    @Override
    public String getName() {
        return "zero-processor";
    }

    @Override
    protected boolean isEnabledPriority() {
        return requestPolicy != null;
    }

    @Override
    public void setMaxNumberPlayers(int maxNumberPlayers) {
        this.maxNumberPlayers = maxNumberPlayers;
    }

    @Override
    public void setKeepPlayerOnDisconnection(boolean keepPlayerOnDisconnection) {
        this.keepPlayerOnDisconnection = keepPlayerOnDisconnection;
    }

    @Override
    public void setConnectionManager(ConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    @Override
    public void setPlayerLifecycleManager(PlayerLifecycleManager sessionManager) {
        this.sessionManager = sessionManager;
    }

    @Override
    public void setPlayerManager(PlayerManager playerManager) {
        this.playerManager = playerManager;
    }

    @Override
    public void setNetworkReaderStatistic(NetworkReaderStatistic networkReaderStatistic) {
        // Do nothing
    }

    @Override
    public void setNetworkWriterStatistic(NetworkWriterStatistic networkWriterStatistic) {
        // Do nothing
    }

    @Override
    public void onInitialized() {
        // Do nothing
    }

    @Override
    public void onStarted() {
        // Do nothing
    }

    @Override
    public void onRunning() {
        // Do nothing
    }

    @Override
    public void onShutdown() {
        // Do nothing
    }

    @Override
    public void onDestroyed() {
        automaticClientCommands = false;
        clientCommandManager = null;
        clientCommandPolicy = null;
        recoveryManager = null;
        recoveryPolicy = null;
    }
}

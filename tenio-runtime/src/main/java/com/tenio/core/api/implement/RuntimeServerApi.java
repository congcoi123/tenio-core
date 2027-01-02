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

package com.tenio.core.api.implement;

import com.tenio.common.data.DataCollection;
import com.tenio.common.logger.SystemLogger;
import com.tenio.core.api.ServerApi;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Channel;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.define.result.PlayerJoinedRoomResult;
import com.tenio.core.entity.define.result.PlayerLeftRoomResult;
import com.tenio.core.entity.define.result.RoomCreatedResult;
import com.tenio.core.entity.discovery.RoomDirectory;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerLifecycleGuard;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.ChannelManager;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.replication.StateReplication;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.CreatedRoomException;
import com.tenio.core.exception.PlayerJoinedRoomException;
import com.tenio.core.exception.RemovedNonExistentPlayerException;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.server.Server;
import com.tenio.core.server.player.PlayerRetirement;
import com.tenio.core.transport.binding.ConnectionBinding;

import com.tenio.core.utility.Cleanup;
import java.io.IOException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * An implementation for Server APIs.
 *
 * @since 2.0.0
 */
public final class RuntimeServerApi extends SystemLogger implements ServerApi {

    private final Server server;
    private final PlayerRetirement retirement;

    /**
     * Initialization.
     *
     * @param server an instance of {@link Server}
     */
    public RuntimeServerApi(Server server) {
        this.server = server;
        retirement = new PlayerRetirement(this);
    }


    @Override
    public void login(String playerName) {
        Player player = getPlayerManager().createPlayer(playerName);
        publishLogin(player, null);
        getEventManager().emit(ServerEvent.PLAYER_LOGIN, player);
    }

    @Override
    public void login(String playerName, ReliableConnection connection) {
        Player player = getPlayerManager().createPlayerWithConnection(playerName, connection);
        publishLogin(player, connection);
        getEventManager().emit(ServerEvent.PLAYER_LOGIN, player);
    }

    @Override
    public void login(Player player) {
        PlayerOwnership.require(player);
        getPlayerManager().addPlayer(player);
        publishLogin(player, player.getConnection().orElse(null));
        getEventManager().emit(ServerEvent.PLAYER_LOGIN, player);
    }

    private void publishLogin(Player player, ReliableConnection connection) {
        try {
            var connections = server.getConnectionManager();
            ConnectionBinding physical = connection == null || connections == null ? null
                : connections.getConnectionBinding(connection.getId()).orElse(null);
            try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
                if (getPlayerManager().getPlayerByIdentity(player.getIdentity()) != player) {
                    throw new IllegalStateException("Player registration was retired before login publication");
                }
                server.getPlayerLifecycleManager().login(player, connection, physical);
            }
        } catch (RuntimeException failure) {
            // Refuse the connection outside the identity guard. The close callback may need it.
            if (connection != null) {
                try {
                    connection.close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
                } catch (IOException | RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            // A close callback may already have removed the failed player. Do not remove a later
            // login with the same identity or a replacement connection.
            try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
                if (getPlayerManager().getPlayerByIdentity(player.getIdentity()) == player
                    && PlayerOwnership.incarnationOf(player).isEmpty()
                    && (player.getConnection().isEmpty() || player.getConnection().orElse(null) == connection)) {
                    try {
                        if (getPlayerManager().removePlayerIfCurrent(player)) {
                            player.clean();
                        }
                    } catch (RuntimeException cleanup) {
                        failure.addSuppressed(cleanup);
                    }
                }
            }
            throw failure;
        }
    }

    @Override
    public void logout(Player player, ConnectionDisconnectMode connectionDisconnectMode, PlayerDisconnectMode playerDisconnectMode) {
        if (player == null) {
            return;
        }

        try {
            ReliableConnection connection;
            try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
                if (getPlayerManager().getPlayerByIdentity(player.getIdentity()) != player) {
                    return;
                }
                connection = player.getConnection().orElse(null);
                var recovery = server.getRecoveryManager();
                if (recovery != null) {
                    recovery.revoke(player);
                }
            }

            // This closes the physical connection. ConnectionLifecycle may retain the player,
            // depending on keepPlayerOnDisconnection.
            if (connection != null && connection.isActivated()) {
                connection.close(connectionDisconnectMode, playerDisconnectMode);
            }

            // An explicit API logout must always remove the logical player.
            // If ConnectionLifecycle already removed it, this prevents duplicate cleanup.
            try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
                if (getPlayerManager().getPlayerByIdentity(player.getIdentity()) != player) {
                    return;
                }
                ReliableConnection current = player.getConnection().orElse(null);
                if (current != null && current != connection) {
                    return;
                }
                if (!unpublishPlayer(player, connection)) {
                    return;
                }
            }
            retirement.complete(getPlayerManager(), getEventManager(), player, PlayerLeaveRoomMode.LOG_OUT,
                playerDisconnectMode);
        } catch (RemovedNonExistentPlayerException | IOException exception) {
            if (isErrorEnabled()) {
                error(exception, "Remove player: ", player.getIdentity(), " with issue");
            }
        }
    }

    /**
     * Expires a still-detached, expired Player without ever closing a physical connection.
     *
     * @param player candidate from the idle scan
     */
    public void expireIdlePlayer(Player player) {
        try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
            if (getPlayerManager().getPlayerByIdentity(player.getIdentity()) != player
                || !player.isReconnectGracePeriodExpired() || player.getConnection().isPresent()
                || PlayerOwnership.incarnationOf(player).filter(incarnation ->
                incarnation.state() == PlayerIncarnation.State.RECOVERING).isPresent()) {
                return;
            }
            var recovery = server.getRecoveryManager();
            if ((recovery != null && recovery.isRecovering(player)) || !unpublishPlayer(player, null)) {
                return;
            }
            if (recovery != null) {
                recovery.revoke(player);
            }
        }
        retirement.complete(getPlayerManager(), getEventManager(), player, PlayerLeaveRoomMode.LOG_OUT,
            PlayerDisconnectMode.IDLE);
    }

    /**
     * Commits an exact token expiry before selecting its Player for retirement. An expired
     * detached enrollment does not own an active route established by another recovery path.
     *
     * @param player Player whose token entry was nominated
     * @param commit rechecks and removes that exact expired token entry
     */
    public void expireRecoveryPlayer(Player player, BooleanSupplier commit) {
        ReliableConnection connection;
        try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
            var recovery = server.getRecoveryManager();
            boolean recovering = recovery != null && recovery.isRecovering(player);
            if (!commit.getAsBoolean() || getPlayerManager().getPlayerByIdentity(player.getIdentity()) != player) {
                return;
            }
            connection = player.getConnection().orElse(null);
            if ((connection != null && !recovering) || !unpublishPlayer(player, connection)) {
                return;
            }
        }
        try {
            if (connection != null && connection.isActivated()) {
                connection.close(ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.IDLE);
            }
        } catch (IOException failure) {
            if (isErrorEnabled()) {
                error(failure, "Expired recovery connection cleanup failed");
            }
        } finally {
            retirement.complete(getPlayerManager(), getEventManager(), player, PlayerLeaveRoomMode.LOG_OUT,
                PlayerDisconnectMode.IDLE);
        }
    }

    /**
     * Retires the logical owner under the identity guard before releasing name-keyed state.
     */
    private boolean unpublishPlayer(Player player, ReliableConnection connection) {
        var logical = server.getPlayerLifecycleManager();
        if (logical != null && connection != null) {
            logical.detach(player, connection);
        }
        if (logical != null && PlayerOwnership.incarnationOf(player).isPresent() && !logical.close(player)) {
            return false;
        }
        return retirement.unpublish(getPlayerManager(), player);
    }

    @Override
    public Room createRoom(InitialRoomSetting roomSetting, Player roomOwner) {
        Room room = null;
        try {
            if (roomOwner == null) {
                room = getRoomManager().createRoom(roomSetting);
            } else {
                room = getRoomManager().createRoomWithOwner(roomSetting, roomOwner);
            }
            getEventManager().emit(ServerEvent.ROOM_CREATED_RESULT, room, roomSetting, RoomCreatedResult.SUCCESS);
        } catch (IllegalArgumentException exception) {
            getEventManager().emit(ServerEvent.ROOM_CREATED_RESULT, null, roomSetting,
                RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
        } catch (CreatedRoomException exception) {
            getEventManager().emit(ServerEvent.ROOM_CREATED_RESULT, null, roomSetting,
                exception.getResult());
        }
        return room;
    }

    @Override
    public Room addRoom(Room room, InitialRoomSetting roomSetting, Player roomOwner) {
        try {
            getRoomManager().addRoomWithOwner(room, roomSetting, roomOwner);
            getEventManager().emit(ServerEvent.ROOM_CREATED_RESULT, room, roomSetting, RoomCreatedResult.SUCCESS);
            return room;
        } catch (IllegalArgumentException exception) {
            getEventManager().emit(ServerEvent.ROOM_CREATED_RESULT, null, roomSetting,
                RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
        } catch (CreatedRoomException exception) {
            getEventManager().emit(ServerEvent.ROOM_CREATED_RESULT, null, roomSetting,
                exception.getResult());
        }
        return null;
    }

    @Override
    public Optional<Player> getPlayerByIdentity(String identity) {
        return Optional.ofNullable(getPlayerManager().getPlayerByIdentity(identity));
    }

    @Override
    public int getSnapshotPlayerCount() {
        return getPlayerManager().getSnapshotPlayerCount();
    }

    @Override
    public void computePlayers(Consumer<Iterator<Player>> onComputed) {
        getPlayerManager().computePlayers(onComputed);
    }

    @Override
    public List<Player> getSnapshotPlayersList() {
        return getPlayerManager().getSnapshotPlayersList();
    }

    @Override
    public Optional<Room> getRoomById(long roomId) {
        return Optional.ofNullable(getRoomManager().getRoomById(roomId));
    }

    @Override
    public void computeRooms(Consumer<Iterator<Room>> onComputed) {
        getRoomManager().computeRooms(onComputed);
    }

    @Override
    public List<Room> getSnapshotRoomsList() {
        return getRoomManager().getSnapshotRoomsList();
    }

    @Override
    public int getSnapshotRoomCount() {
        return getRoomManager().getSnapshotRoomCount();
    }

    @Override
    public void joinRoom(Player player, Room room, String roomPassword, int slotInRoom, boolean asSpectator) {
        if (player == null || room == null) {
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
                PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
            return;
        }

        if (player.isInRoom()) {
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
                PlayerJoinedRoomResult.PLAYER_IS_IN_ANOTHER_ROOM);
            return;
        }

        var rooms = getRoomManager();
        if (!rooms.beginJoin(room, player)) {
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
                PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
            return;
        }
        try {
            if (player.isInRoom()) {
                getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
                    PlayerJoinedRoomResult.PLAYER_IS_IN_ANOTHER_ROOM);
                return;
            }
            room.addPlayer(player, roomPassword, asSpectator, slotInRoom);
            if (player.getCurrentRoom().orElse(null) != room) {
                player.setCurrentRoom(room);
            }
            refreshDiscovery(room);
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room, PlayerJoinedRoomResult.SUCCESS);
        } catch (PlayerJoinedRoomException exception) {
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room, exception.getResult());
        } catch (AddedDuplicatedPlayerException exception) {
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
                PlayerJoinedRoomResult.DUPLICATED_PLAYER);
        } finally {
            rooms.finishJoin(room, player);
        }
    }

    @Override
    public void changeRoom(Player player, Room room, String roomPassword, int slotInRoom, boolean asSpectator) {
        if (player == null || room == null) {
            getEventManager().emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
                PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
            return;
        }

        if (player.isInRoom()) {
            leaveRoom(player, PlayerLeaveRoomMode.CHANGE_ROOM);
        }

        joinRoom(player, room, roomPassword, slotInRoom, asSpectator);
    }

    @Override
    public void leaveRoom(Player player, PlayerLeaveRoomMode leaveRoomMode) {
        if (!player.isInRoom()) {
            getEventManager().emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, null,
                leaveRoomMode, PlayerLeftRoomResult.PLAYER_ALREADY_LEFT_ROOM);
            return;
        }

        leaveExpectedRoom(player, player.getCurrentRoom().orElse(null), leaveRoomMode);
    }

    private void leaveExpectedRoom(Player player, Room room, PlayerLeaveRoomMode leaveRoomMode) {
        if (room == null || player.getCurrentRoom().orElse(null) != room) {
            return;
        }
        var cleanup = new Cleanup();
        cleanup.attempt(() -> getEventManager().emit(ServerEvent.PLAYER_BEFORE_LEAVE_ROOM, player, room, leaveRoomMode));
        if (player.getCurrentRoom().orElse(null) == room) {
            cleanup.attempt(() -> {
                PlayerLeftRoomResult result;
                try {
                    room.removePlayer(player);
                    refreshDiscovery(room);
                    result = PlayerLeftRoomResult.SUCCESS;
                } catch (RemovedNonExistentPlayerException absent) {
                    result = PlayerLeftRoomResult.PLAYER_ALREADY_LEFT_ROOM;
                }
                getEventManager().emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, room, leaveRoomMode, result);
            });
        }
        cleanup.finishUnchecked();
    }

    @Override
    public void removeRoom(Room room, RoomRemoveMode removeRoomMode) {
        removeRoom(room, removeRoomMode, false);
    }

    /**
     * Retires a room from the automatic idle scan after revalidating its eligibility.
     *
     * @param room scan candidate
     */
    public void removeIdleRoom(Room room) {
        removeRoom(room, RoomRemoveMode.WHEN_EMPTY, true);
    }

    private void removeRoom(Room room, RoomRemoveMode removeRoomMode, boolean onlyIdle) {
        if (room == null || !getRoomManager().beginRemoval(room)) {
            return;
        }

        if (onlyIdle) {
            boolean eligible = false;
            try {
                var state = room.getState();
                eligible = room.getRoomRemoveMode() == RoomRemoveMode.WHEN_EMPTY
                    && room.isSnapshotEmpty() && state != null && state.isIdle();
            } finally {
                if (!eligible) {
                    getRoomManager().cancelRemoval(room);
                }
            }
            if (!eligible) {
                return;
            }
        }
        var cleanup = new Cleanup();
        cleanup.attempt(() -> getEventManager().emit(ServerEvent.ROOM_WILL_BE_REMOVED, room, removeRoomMode));
        cleanup.attempt(() -> room.computePlayers(iterator -> {
            while (iterator.hasNext()) {
                var player = iterator.next();
                cleanup.attempt(() -> leaveExpectedRoom(player, room, PlayerLeaveRoomMode.ROOM_REMOVED));
            }
        }));
        cleanup.attempt(() -> {
            var replication = getStateReplication();
            if (replication != null) {
                replication.removeRoom(room.getId());
            }
        });
        cleanup.attempt(() -> getRoomManager().finishRemoval(room));
        cleanup.finishUnchecked();
    }

    @Override
    public void createChannel(String id, String description) {
        getChannelManager().createChannel(id, description);
    }

    @Override
    public void removeChannel(String id) {
        getChannelManager().removeChannel(id);
    }

    @Override
    public void subscribeToChannel(Channel channel, Player player) {
        getChannelManager().subscribe(channel, player);
    }

    @Override
    public void unsubscribeFromChannel(Channel channel, Player player) {
        getChannelManager().unsubscribe(channel, player);
    }

    @Override
    public void unsubscribeFromAllChannels(Player player) {
        getChannelManager().unsubscribe(player);
    }

    @Override
    public void broadcastToChannel(Channel channel, DataCollection message) {
        getChannelManager().broadcast(channel, message);
    }

    @Override
    public Map<String, Channel> getSubscribedChannelsForPlayer(Player player) {
        return getChannelManager().getSubscribedChannelsForPlayer(player);
    }

    @Override
    public OptionalInt getDatagramPort(ReliableConnection connection) {
        if (!ManagedConnection.hasManagedReliable(connection) || !connection.isActivated()
            || server.getConnectionManager().getConnectionById(connection.getId())
            != connection) {
            return OptionalInt.empty();
        }
        var scope = ManagedConnection.require(connection).namedReliableScope();
        return scope == null ? OptionalInt.empty() : scope.availablePort();
    }

    @Override
    public long getStartedTime() {
        return server.getStartedTime();
    }

    @Override
    public long getUptime() {
        return server.getUptime();
    }

    @Override
    public StateReplication enableStateReplication(int maximumEntities, int maximumBytes, int maximumSubscribers) {
        return server.enableStateReplication(maximumEntities, maximumBytes, maximumSubscribers);
    }

    @Override
    public StateReplication getStateReplication() {
        return server.getStateReplication();
    }

    @Override
    public RoomDirectory enableRoomDiscovery(Set<String> fields, int maximumRooms, int maximumSubscriptions) {
        return getRoomManager().enableDiscovery(fields, maximumRooms, maximumSubscriptions);
    }

    @Override
    public RoomDirectory getRoomDirectory() {
        var manager = getRoomManager();
        return manager == null ? null : manager.getDirectory();
    }

    @Override
    public RecoveryManager getRecoveryManager() {
        return server.getRecoveryManager();
    }

    private void refreshDiscovery(Room room) {
        var directory = getRoomDirectory();
        if (directory != null && room != null) {
            directory.refresh(room);
        }
    }

    private EventManager getEventManager() {
        return server.getEventManager();
    }

    private PlayerManager getPlayerManager() {
        return server.getPlayerManager();
    }

    private RoomManager getRoomManager() {
        return server.getRoomManager();
    }

    private ChannelManager getChannelManager() {
        return server.getChannelManager();
    }
}

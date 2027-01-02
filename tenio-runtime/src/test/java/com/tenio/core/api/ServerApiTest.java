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

package com.tenio.core.api;

import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.common.data.DataCollection;
import com.tenio.core.api.implement.RuntimeServerApi;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Channel;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerBanMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.define.result.PlayerJoinedRoomResult;
import com.tenio.core.entity.define.result.PlayerLeftRoomResult;
import com.tenio.core.entity.define.result.RoomCreatedResult;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.manager.ChannelManager;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.CreatedRoomException;
import com.tenio.core.exception.PlayerJoinedRoomException;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.server.Server;
import com.tenio.core.server.player.PlayerLifecycleManager;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Exercises server api behavior through {@code initialization}, {@code itShouldCreateNewInstance}, {@code
 * playerLoginWithoutConnectionShouldHaveNoException} and related scenarios.
 */
@DisplayName("All unit test cases for the Server Api")
@ExtendWith(MockitoExtension.class)
class ServerApiTest {

    /**
     * Creates a test instance for JUnit.
     */
    ServerApiTest() {
    }

  /**
   * Mock server shared by the tests in this fixture.
   */
  @Mock
  Server server;

  /**
   * Mock player manager shared by the tests in this fixture.
   */
  @Mock
  PlayerManager playerManager;

  /**
   * Mock room manager shared by the tests in this fixture.
   */
  @Mock
  RoomManager roomManager;

  /**
   * Mock channel manager shared by the tests in this fixture.
   */
  @Mock
  ChannelManager channelManager;

  /**
   * Mock datagram channel manager shared by the tests in this fixture.
   */
  @Mock
  DatagramChannelManager datagramChannelManager;

  /**
   * Mock event manager shared by the tests in this fixture.
   */
  @Mock
  EventManager eventManager;

  /**
   * Fixture server api.
   */
  ServerApi serverApi;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void initialization() {
    Mockito.lenient().when(server.getPlayerLifecycleManager()).thenReturn(Mockito.mock(PlayerLifecycleManager.class));
    Mockito.lenient().when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.lenient().when(roomManager.beginJoin(Mockito.any(), Mockito.any())).thenReturn(true);
    serverApi = new RuntimeServerApi(server);
  }

  /**
   * Tests it should create a new instance.
   */
  @Test
  @DisplayName("It should create a new instance")
  void itShouldCreateNewInstance() {
    new RuntimeServerApi(Mockito.mock(Server.class));
  }

  /**
   * Tests when a player login without connection, and it has no exception.
   */
  @Test
  @DisplayName("When a player login without connection, and it has no exception")
  void playerLoginWithoutConnectionShouldHaveNoException() {
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var loginName = "test";
    var loginPlayer = new DefaultPlayer(loginName);
    Mockito.when(playerManager.createPlayer(loginName)).thenReturn(loginPlayer);
    Mockito.when(playerManager.getPlayerByIdentity(loginName)).thenReturn(loginPlayer);
    serverApi.login(loginName);
    Mockito.verify(eventManager, Mockito.times(1))
        .emit(ServerEvent.PLAYER_LOGIN, loginPlayer);
  }

  /**
   * Tests when a player login without connection, and it has duplicated exception.
   */
  @Test
  @DisplayName("When a player login without connection, and it has duplicated exception")
  void playerLoginWithoutConnectionShouldHaveDuplicatedException() {
    var playerManager = new PlayerManager(eventManager);
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var loginName = "test";
    var loginPlayer = new DefaultPlayer(loginName);
    serverApi.login(loginName);
    Assertions.assertThrows(AddedDuplicatedPlayerException.class,
        () -> serverApi.login(loginPlayer));
  }

  /**
   * Tests when a player login with a connection, it should have no exception.
   */
  @Test
  @DisplayName("When a player login with a connection, it should have no exception")
  void playerLoginWithConnectionShouldHaveNoException() {
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var loginName = "test";
    var loginPlayer = new DefaultPlayer(loginName);
    var loginConnection = new ManagedConnection();
    Mockito.when(playerManager.createPlayerWithConnection(loginName, loginConnection))
        .thenReturn(loginPlayer);
    Mockito.when(playerManager.getPlayerByIdentity(loginName)).thenReturn(loginPlayer);
    serverApi.login(loginName, loginConnection);
    Mockito.verify(eventManager, Mockito.times(1))
        .emit(ServerEvent.PLAYER_LOGIN, loginPlayer);
  }

  /**
   * Tests when a player login with an unavailable player instance, it should have null pointer exception.
   */
  @Test
  @DisplayName("When a player login with an unavailable player instance, it should have null pointer exception")
  void playerLoginWithPlayerShouldHaveNullPointerException() {
    Player player = null;
    Assertions.assertThrows(NullPointerException.class, () -> serverApi.login(player));
    Mockito.verify(server, Mockito.never()).getPlayerManager();
    Mockito.verifyNoInteractions(playerManager, eventManager);
  }

  /**
   * Tests when a player login with an unavailable connection, it should have null pointer exception.
   */
  @Test
  @DisplayName("When a player login with an unavailable connection, it should have null pointer exception")
  void playerLoginWithConnectionShouldHaveNullPointerException() {
    var playerManager = new PlayerManager(eventManager);
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);

    var loginName = "test";
    Assertions.assertThrows(NullPointerException.class, () -> serverApi.login(loginName,
        null));
  }

  /**
   * Tests when a player login with a connection, and it has duplicated exception.
   */
  @Test
  @DisplayName("When a player login with a connection, and it has duplicated exception")
  void playerLoginWithConnectionShouldHaveDuplicatedException() {
    var playerManager = new PlayerManager(eventManager);
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var loginName = "test";
    var loginPlayer = new DefaultPlayer(loginName);
    var loginConnection = new ManagedConnection();
    serverApi.login(loginName, loginConnection);
    Assertions.assertThrows(AddedDuplicatedPlayerException.class,
        () -> serverApi.login(loginPlayer));
  }

  /**
   * Tests when it tries to logout a null player, it should not do any further action.
   */
  @Test
  @DisplayName("When it tries to logout a null player, it should not do any further action")
  void itLogoutNullPlayerShouldDoNothingFurther() {
    serverApi.logout(null, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    Mockito.verifyNoMoreInteractions(eventManager, playerManager);
  }

  /**
   * Tests when it tries to logout a player in a room, the player should leave the room first.
   */
  @Test
  @DisplayName("When it tries to logout a player in a room, the player should leave the room first")
  void itLogoutPlayerInRoomShouldLeaveRoomFirst() {
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.when(player.getIdentity()).thenReturn("player-in-room");
    Mockito.when(playerManager.getPlayerByIdentity("player-in-room")).thenReturn(player);
    Mockito.when(playerManager.beginRetirement(player)).thenReturn(true);
    room.addPlayer(player);
    serverApi.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    Mockito.verify(eventManager, Mockito.times(1))
        .emit(ServerEvent.DISCONNECT_PLAYER, player, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests when it tries to logout a player, and remove him from a nonexistent room, an exception
   * RemovedNonExistentPlayer should be thrown.
   */
  @Test
  @DisplayName("When it tries to logout a player, and remove him from a nonexistent room, an " +
      "exception RemovedNonExistentPlayer should be thrown")
  void itLogoutPlayerNotInRoomShouldHaveRemovedNonExistentPlayerException() {
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.when(player.getIdentity()).thenReturn("player-not-in-room");
    Mockito.when(playerManager.getPlayerByIdentity("player-not-in-room")).thenReturn(player);
    Mockito.when(playerManager.beginRetirement(player)).thenReturn(true);
    room.addPlayer(player);
    serverApi.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    Mockito.verify(eventManager, Mockito.times(1))
        .emit(ServerEvent.DISCONNECT_PLAYER, player, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests when it tries to logout a player which has connection, the connection should be closed.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("When it tries to logout a player which has connection, the connection should be closed")
  void itLogoutPlayerHasConnectionShouldCloseConnection() throws IOException {
    var player = Mockito.mock(Player.class);
    ReliableConnection connection = Mockito.mock(ManagedConnection.class);
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(playerManager.getPlayerByIdentity(player.getIdentity())).thenReturn(player);
    Mockito.when(player.getConnection()).thenReturn(Optional.of(connection));
    Mockito.when(connection.isActivated()).thenReturn(true);
    serverApi.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    Mockito.verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests when it tries to logout a player which has connection, and the closed connection has IO exception.
   *
   * @throws IOException declared by the stubbed connection close method
   */
  @Test
  @DisplayName("When it tries to logout a player which has connection, and the closed connection has IO exception")
  void itLogoutPlayerHasConnectionShouldHaveClosedConnectionIoException() throws IOException {
    var player = Mockito.mock(Player.class);
    ReliableConnection connection = Mockito.mock(ManagedConnection.class);
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(playerManager.getPlayerByIdentity(player.getIdentity())).thenReturn(player);
    Mockito.when(player.getConnection()).thenReturn(Optional.of(connection));
    Mockito.when(connection.isActivated()).thenReturn(true);
    Mockito.doThrow(new IOException("close failed")).when(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
    serverApi.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests when it created successfully a new room without owner.
   */
  @Test
  @DisplayName("When it created successfully a new room without owner")
  void itCreateRoomWithoutOwnerShouldBeSuccessful() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var setting = Mockito.mock(InitialRoomSetting.class);
    var createdRoom = Mockito.mock(Room.class);
    Mockito.when(roomManager.createRoom(setting)).thenReturn(createdRoom);
    serverApi.createRoom(setting);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, createdRoom, setting,
        RoomCreatedResult.SUCCESS);
  }

  /**
   * Tests when it failed to create a new room without owner, and throw invalid credentials exception.
   */
  @Test
  @DisplayName("When it failed to create a new room without owner, and throw invalid credentials exception")
  void itCreateRoomWithoutOwnerShouldThrowInvalidCredentialsException() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var setting = Mockito.mock(InitialRoomSetting.class);
    Mockito.doThrow(IllegalArgumentException.class).when(roomManager).createRoom(setting);
    serverApi.createRoom(setting);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
  }

  /**
   * Tests when it failed to create a new room without owner, and throw exceptions.
   */
  @Test
  @DisplayName("When it failed to create a new room without owner, and throw exceptions")
  void itCreateRoomWithoutOwnerShouldThrowExceptions() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var setting = Mockito.mock(InitialRoomSetting.class);
    Mockito.doThrow(new CreatedRoomException("failed", RoomCreatedResult.REACHED_MAX_ROOMS))
        .when(roomManager).createRoom(setting);
    serverApi.createRoom(setting);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.REACHED_MAX_ROOMS);
  }

  /**
   * Tests when it created successfully a new room with an owner.
   */
  @Test
  @DisplayName("When it created successfully a new room with an owner")
  void itCreateRoomWithOwnerShouldBeSuccessful() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var setting = Mockito.mock(InitialRoomSetting.class);
    var createdRoom = Mockito.mock(Room.class);
    var roomOwner = Mockito.mock(Player.class);
    Mockito.when(roomManager.createRoomWithOwner(setting, roomOwner)).thenReturn(createdRoom);
    serverApi.createRoom(setting, roomOwner);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, createdRoom, setting,
        RoomCreatedResult.SUCCESS);
  }

  /**
   * Tests when it failed to create a new room with an owner, and throw invalid credentials exception.
   */
  @Test
  @DisplayName("When it failed to create a new room with an owner, and throw invalid credentials exception")
  void itCreateRoomWithOwnerShouldThrowInvalidCredentialsException() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var setting = Mockito.mock(InitialRoomSetting.class);
    var roomOwner = Mockito.mock(Player.class);
    Mockito.doThrow(IllegalArgumentException.class).when(roomManager).createRoomWithOwner(setting
        , roomOwner);
    serverApi.createRoom(setting, roomOwner);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
  }

  /**
   * Tests when it failed to create a new room with an owner, and throw exceptions.
   */
  @Test
  @DisplayName("When it failed to create a new room with an owner, and throw exceptions")
  void itCreateRoomWithOwnerShouldThrowExceptions() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var setting = Mockito.mock(InitialRoomSetting.class);
    var roomOwner = Mockito.mock(Player.class);
    Mockito.doThrow(new CreatedRoomException("failed", RoomCreatedResult.REACHED_MAX_ROOMS))
        .when(roomManager).createRoomWithOwner(setting, roomOwner);
    serverApi.createRoom(setting, roomOwner);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.REACHED_MAX_ROOMS);
  }

  /**
   * Tests all getter methods should give expected results.
   */
  @Test
  @DisplayName("All getter methods should give expected results")
  @SuppressWarnings("unchecked")
  void getterMethodsShouldReturnExpectedResults() {
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);

    var playerName = "test";
    var player = Mockito.mock(Player.class);
    List<Player> playerList = Mockito.mock(List.class);
    var room = Mockito.mock(Room.class);
    var roomList = Mockito.mock(List.class);

    // getPlayerByIdentity(String playerName)
    Mockito.when(playerManager.getPlayerByIdentity(playerName)).thenReturn(player);
    Assertions.assertEquals(Optional.ofNullable(player), serverApi.getPlayerByIdentity(playerName));

    // getSnapshotPlayerCount()
    Mockito.when(playerManager.getSnapshotPlayerCount()).thenReturn(10);
    Assertions.assertEquals(10, serverApi.getSnapshotPlayerCount());

    // getSnapshotPlayersList()
    Mockito.when(playerManager.getSnapshotPlayersList()).thenReturn(playerList);
    Assertions.assertEquals(playerList, serverApi.getSnapshotPlayersList());

    // getRoomById(long roomId)
    Mockito.when(roomManager.getRoomById(10L)).thenReturn(room);
    Assertions.assertEquals(Optional.ofNullable(room), serverApi.getRoomById(10L));

    // getSnapshotRoomsList()
    Mockito.when(roomManager.getSnapshotRoomsList()).thenReturn(roomList);
    Assertions.assertEquals(roomList, serverApi.getSnapshotRoomsList());

    // An unpaired connection must not inherit another listener’s port.
    var physical = Mockito.mock(ManagedConnection.class);
    var connections = Mockito.mock(ConnectionManager.class);
    Mockito.when(physical.hasManagedStream()).thenReturn(true);
    Mockito.when(physical.isActivated()).thenReturn(true);
    Mockito.when(physical.getId()).thenReturn(17L);
    Mockito.when(server.getConnectionManager()).thenReturn(connections);
    Mockito.when(connections.getConnectionById(17L)).thenReturn(physical);
    Assertions.assertEquals(OptionalInt.empty(), serverApi.getDatagramPort(physical));
    var scope = new DatagramAssociationScope("game", 8048);
    scope.activate();
    Mockito.when(physical.namedReliableScope()).thenReturn(scope);
    Assertions.assertEquals(OptionalInt.of(8048), serverApi.getDatagramPort(physical));

    // getStartedTime
    Mockito.when(server.getStartedTime()).thenReturn(100000L);
    Assertions.assertEquals(100000L, serverApi.getStartedTime());

    // getUptime()
    Mockito.when(server.getUptime()).thenReturn(10000L);
    Assertions.assertEquals(10000L, serverApi.getUptime());
  }

  /**
   * Tests when it tries to join an available player to nonexistent room, it should be failed.
   */
  @Test
  @DisplayName("When it tries to join an available player to nonexistent room, it should be failed")
  void itJoinNullPlayerOrNullRoomShouldBeFailed() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var room = Mockito.mock(Room.class);
    var player = Mockito.mock(Player.class);
    serverApi.joinRoom(null, room, "test", 1, true);
    serverApi.joinRoom(player, null, "test", 0, false);
    serverApi.joinRoom(null, null, "test", 1, true);
    serverApi.joinRoom(null, room);
    serverApi.joinRoom(player, null);
    serverApi.joinRoom(null, null);

    Mockito.verify(eventManager, Mockito.times(2)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        null, room, PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
    Mockito.verify(eventManager, Mockito.times(2)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, null, PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
    Mockito.verify(eventManager, Mockito.times(2)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        null, null, PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
  }

  /**
   * Tests when a player is already in a room, it cannot join another.
   */
  @Test
  @DisplayName("When a player is already in a room, it cannot join another")
  void itCannotJoinInRoomPlayerToAnotherRoom() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.when(player.isInRoom()).thenReturn(true);
    serverApi.joinRoom(player, room, "test", 1, false);
    serverApi.joinRoom(player, room);

    Mockito.verify(eventManager, Mockito.times(2)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.PLAYER_IS_IN_ANOTHER_ROOM);
  }

  /**
   * Tests when a player can join a room, it should be successful.
   */
  @Test
  @DisplayName("When a player can join a room, it should be successful")
  void whenPlayerJoinRoomSuccessfully() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    serverApi.joinRoom(player, room, "test", 1, false);
    serverApi.joinRoom(player, room);

    Mockito.verify(eventManager, Mockito.times(2)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests when a player failed to join room, it should throw exceptions.
   */
  @Test
  @DisplayName("When a player failed to join room, it should throw exceptions")
  void whenPlayerFailedToJoinRoomWithAnyReason() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.doThrow(new PlayerJoinedRoomException(
        "failed", PlayerJoinedRoomResult.ROOM_IS_FULL)).when(room).addPlayer(player, "test", false
        , 1);
    serverApi.joinRoom(player, room, "test", 1, false);

    Mockito.verify(eventManager, Mockito.times(1)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.ROOM_IS_FULL);
  }

  /**
   * Tests when a player was added twice to a room, it should throw exception.
   */
  @Test
  @DisplayName("When a player was added twice to a room, it should throw exception")
  void whenPlayerWasAddedTwiceToRoom() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.doThrow(new AddedDuplicatedPlayerException(player)).when(room).addPlayer(player
        , "test", false, 1);
    serverApi.joinRoom(player, room, "test", 1, false);

    Mockito.verify(eventManager, Mockito.times(1)).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.DUPLICATED_PLAYER);
  }

  /**
   * Tests when a player is asked to leave from a room, but he is not in any room.
   */
  @Test
  @DisplayName("When a player is asked to leave from a room, but he is not in any room")
  void whenItRemovePlayerFromRoomWhoIsNotInAnyRoom() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    Mockito.when(player.isInRoom()).thenReturn(false);
    serverApi.leaveRoom(player, PlayerLeaveRoomMode.LOG_OUT);

    Mockito.verify(eventManager, Mockito.times(1))
        .emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, null,
            PlayerLeaveRoomMode.LOG_OUT, PlayerLeftRoomResult.PLAYER_ALREADY_LEFT_ROOM);
  }

  /**
   * Tests when it tries to remove a null room from from server.
   */
  @Test
  @DisplayName("When it tries to remove a null room from from server")
  void itRemoveNullRoomFromServerShouldDoNothing() {
    serverApi.removeRoom(null, RoomRemoveMode.WHEN_EMPTY);
    Mockito.verifyNoMoreInteractions(roomManager, eventManager);
  }

  /**
   * Tests when it tries to remove a room from from server.
   */
  @Test
  @DisplayName("When it tries to remove a room from from server")
  void itRemoveRoomFromServer() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var room = Mockito.mock(Room.class);
    var playerList = new ArrayList<Player>(5);
    for (int i = 0; i < 5; i++) {
      var player = Mockito.mock(Player.class);
      room.addPlayer(player);
      Mockito.when(player.getCurrentRoom()).thenReturn(Optional.of(room));
      playerList.add(player);
    }

    Mockito.doAnswer(invocation -> {
      Consumer<Iterator<Player>> consumer = invocation.getArgument(0);
      consumer.accept(playerList.iterator()); // simulate what computePlayers would do
      return null;
    }).when(room).computePlayers(Mockito.any());

    Mockito.when(roomManager.beginRemoval(room)).thenReturn(true);
    serverApi.removeRoom(room, RoomRemoveMode.WHEN_EMPTY);

    Mockito.verify(eventManager, Mockito.times(1)).emit(ServerEvent.ROOM_WILL_BE_REMOVED, room,
        RoomRemoveMode.WHEN_EMPTY);
    playerList.forEach(player -> {
      Mockito.verify(eventManager, Mockito.times(1))
          .emit(ServerEvent.PLAYER_BEFORE_LEAVE_ROOM, player, room,
              PlayerLeaveRoomMode.ROOM_REMOVED);
      Mockito.verify(eventManager, Mockito.times(1))
          .emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, room,
              PlayerLeaveRoomMode.ROOM_REMOVED, PlayerLeftRoomResult.SUCCESS);
    });
    Mockito.verify(roomManager).finishRemoval(room);
  }

  /**
   * Tests changeRoom(player, room) default method delegates to 5-arg version.
   */
  @Test
  @DisplayName("changeRoom(player, room) default method delegates to 5-arg version")
  void changeRoomTwoArgDefaultMethodDelegates() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.when(player.isInRoom()).thenReturn(false);
    serverApi.changeRoom(player, room);
    Mockito.verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests changeRoom(player, room, password) default method delegates to 5-arg version.
   */
  @Test
  @DisplayName("changeRoom(player, room, password) default method delegates to 5-arg version")
  void changeRoomThreeArgDefaultMethodDelegates() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.when(player.isInRoom()).thenReturn(false);
    serverApi.changeRoom(player, room, "pass");
    Mockito.verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests unsupported methods should not be called.
   */
  @Test
  @DisplayName("Unsupported methods should not be called")
  void unsupportedMethodsShouldNotBeCalled() {
    Assertions.assertThrows(UnsupportedOperationException.class,
        () -> serverApi.kickPlayer(Mockito.mock(Player.class), "reason", 1));
    Assertions.assertThrows(UnsupportedOperationException.class,
        () -> serverApi.banPlayer(Mockito.mock(Player.class), "reason", PlayerBanMode.BY_IDENTITY, 1,
            1));
    Assertions.assertThrows(UnsupportedOperationException.class,
        () -> serverApi.switchParticipantToSpectator(Mockito.mock(Player.class),
            Mockito.mock(Room.class)));
    Assertions.assertThrows(UnsupportedOperationException.class,
        () -> serverApi.switchSpectatorToParticipant(Mockito.mock(Player.class),
            Mockito.mock(Room.class), 1));
    Assertions.assertThrows(UnsupportedOperationException.class,
        () -> serverApi.sendPublicMessage(Mockito.mock(Player.class),
            Mockito.mock(Room.class), Mockito.mock(DataCollection.class)));
    Assertions.assertThrows(UnsupportedOperationException.class,
        () -> serverApi.sendPrivateMessage(Mockito.mock(Player.class), Mockito.mock(Player.class)
            , Mockito.mock(DataCollection.class)));
  }

  /**
   * Tests joinRoom(player, room, password) 3-arg default delegates to 5-arg version.
   */
  @Test
  @DisplayName("joinRoom(player, room, password) 3-arg default delegates to 5-arg version")
  void joinRoomThreeArgDefaultDelegatesToFiveArg() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var room = Mockito.mock(Room.class);
    Mockito.when(player.isInRoom()).thenReturn(false);
    serverApi.joinRoom(player, room, "password");
    Mockito.verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, room, PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests addRoom succeeds and emits ROOM_CREATED_RESULT SUCCESS.
   */
  @Test
  @DisplayName("addRoom succeeds and emits ROOM_CREATED_RESULT SUCCESS")
  void addRoomSuccessEmitsEvent() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var room = Mockito.mock(Room.class);
    var setting = Mockito.mock(InitialRoomSetting.class);
    var owner = Mockito.mock(Player.class);
    Room result = serverApi.addRoom(room, setting, owner);
    Assertions.assertEquals(room, result);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, room, setting,
        RoomCreatedResult.SUCCESS);
  }

  /**
   * Tests addRoom throws IllegalArgumentException emits INVALID_NAME_OR_PASSWORD.
   */
  @Test
  @DisplayName("addRoom throws IllegalArgumentException emits INVALID_NAME_OR_PASSWORD")
  void addRoomIllegalArgumentEmitsInvalidCredentials() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var room = Mockito.mock(Room.class);
    var setting = Mockito.mock(InitialRoomSetting.class);
    var owner = Mockito.mock(Player.class);
    Mockito.doThrow(IllegalArgumentException.class).when(roomManager).addRoomWithOwner(room, setting, owner);
    Room result = serverApi.addRoom(room, setting, owner);
    Assertions.assertNull(result);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
  }

  /**
   * Tests addRoom throws CreatedRoomException emits the exception result.
   */
  @Test
  @DisplayName("addRoom throws CreatedRoomException emits the exception result")
  void addRoomCreatedRoomExceptionEmitsExceptionResult() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var room = Mockito.mock(Room.class);
    var setting = Mockito.mock(InitialRoomSetting.class);
    var owner = Mockito.mock(Player.class);
    Mockito.doThrow(new CreatedRoomException("fail", RoomCreatedResult.REACHED_MAX_ROOMS))
        .when(roomManager).addRoomWithOwner(room, setting, owner);
    Room result = serverApi.addRoom(room, setting, owner);
    Assertions.assertNull(result);
    Mockito.verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.REACHED_MAX_ROOMS);
  }

  /**
   * Tests computePlayers delegates to playerManager.
   */
  @Test
  @DisplayName("computePlayers delegates to playerManager")
  void computePlayersDelegatesToPlayerManager() {
    Mockito.when(server.getPlayerManager()).thenReturn(playerManager);

    Consumer<Iterator<Player>> consumer = Mockito.mock(Consumer.class);
    serverApi.computePlayers(consumer);
    Mockito.verify(playerManager).computePlayers(consumer);
  }

  /**
   * Tests computeRooms delegates to roomManager.
   */
  @Test
  @DisplayName("computeRooms delegates to roomManager")
  void computeRoomsDelegatesToRoomManager() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);

    Consumer<Iterator<Room>> consumer = Mockito.mock(Consumer.class);
    serverApi.computeRooms(consumer);
    Mockito.verify(roomManager).computeRooms(consumer);
  }

  /**
   * Tests getSnapshotRoomCount delegates to roomManager.
   */
  @Test
  @DisplayName("getSnapshotRoomCount delegates to roomManager")
  void getRoomCountDelegatesToSnapshotRoomManager() {
    Mockito.when(server.getRoomManager()).thenReturn(roomManager);
    Mockito.when(roomManager.getSnapshotRoomCount()).thenReturn(7);
    Assertions.assertEquals(7, serverApi.getSnapshotRoomCount());
  }

  /**
   * Tests createChannel(id, description) delegates to channelManager.
   */
  @Test
  @DisplayName("createChannel(id, description) delegates to channelManager")
  void createChannelWithDescriptionDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    serverApi.createChannel("ch1", "desc");
    Mockito.verify(channelManager).createChannel("ch1", "desc");
  }

  /**
   * Tests createChannel(id) default method delegates to createChannel(id, null).
   */
  @Test
  @DisplayName("createChannel(id) default method delegates to createChannel(id, null)")
  void createChannelOneArgDefaultDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    serverApi.createChannel("ch1");
    Mockito.verify(channelManager).createChannel("ch1", null);
  }

  /**
   * Tests removeChannel delegates to channelManager.
   */
  @Test
  @DisplayName("removeChannel delegates to channelManager")
  void removeChannelDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    serverApi.removeChannel("ch1");
    Mockito.verify(channelManager).removeChannel("ch1");
  }

  /**
   * Tests subscribeToChannel delegates to channelManager.
   */
  @Test
  @DisplayName("subscribeToChannel delegates to channelManager")
  void subscribeToChannelDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    var channel = Mockito.mock(Channel.class);
    var player = Mockito.mock(Player.class);
    serverApi.subscribeToChannel(channel, player);
    Mockito.verify(channelManager).subscribe(channel, player);
  }

  /**
   * Tests unsubscribeFromChannel delegates to channelManager.
   */
  @Test
  @DisplayName("unsubscribeFromChannel delegates to channelManager")
  void unsubscribeFromChannelDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    var channel = Mockito.mock(Channel.class);
    var player = Mockito.mock(Player.class);
    serverApi.unsubscribeFromChannel(channel, player);
    Mockito.verify(channelManager).unsubscribe(channel, player);
  }

  /**
   * Tests unsubscribeFromAllChannels delegates to channelManager.
   */
  @Test
  @DisplayName("unsubscribeFromAllChannels delegates to channelManager")
  void unsubscribeFromAllChannelsDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    var player = Mockito.mock(Player.class);
    serverApi.unsubscribeFromAllChannels(player);
    Mockito.verify(channelManager).unsubscribe(player);
  }

  /**
   * Tests broadcastToChannel delegates to channelManager.
   */
  @Test
  @DisplayName("broadcastToChannel delegates to channelManager")
  void broadcastToChannelDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    var channel = Mockito.mock(Channel.class);
    var message = Mockito.mock(DataCollection.class);
    serverApi.broadcastToChannel(channel, message);
    Mockito.verify(channelManager).broadcast(channel, message);
  }

  /**
   * Tests getSubscribedChannelsForPlayer delegates to channelManager.
   */
  @Test
  @DisplayName("getSubscribedChannelsForPlayer delegates to channelManager")
  void getSubscribedChannelsForPlayerDelegates() {
    Mockito.when(server.getChannelManager()).thenReturn(channelManager);

    var player = Mockito.mock(Player.class);
    Map<String, Channel> expectedMap = new HashMap<>();
    Mockito.when(channelManager.getSubscribedChannelsForPlayer(player)).thenReturn(expectedMap);
    Map<String, Channel> result = serverApi.getSubscribedChannelsForPlayer(player);
    Assertions.assertSame(expectedMap, result);
  }

  /**
   * Tests changeRoom(player, room, password) with player in room calls leaveRoom first.
   */
  @Test
  @DisplayName("changeRoom(player, room, password) with player in room calls leaveRoom first")
  void changeRoomThreeArgWithPlayerInRoomCallsLeaveRoomFirst() {
    Mockito.when(server.getEventManager()).thenReturn(eventManager);

    var player = Mockito.mock(Player.class);
    var currentRoom = Mockito.mock(Room.class);
    var newRoom = Mockito.mock(Room.class);
    // 1st: changeRoom's isInRoom check → true (player is in a room)
    // 2nd: leaveRoom's !isInRoom check → true (still in room, proceed to leave)
    // 3rd: joinRoom's isInRoom check → false (player has left room)
    Mockito.when(player.isInRoom()).thenReturn(true, true, false);
    Mockito.when(player.getCurrentRoom()).thenReturn(Optional.of(currentRoom));
    serverApi.changeRoom(player, newRoom, "pass");
    Mockito.verify(eventManager).emit(ServerEvent.PLAYER_BEFORE_LEAVE_ROOM, player, currentRoom,
        PlayerLeaveRoomMode.CHANGE_ROOM);
    Mockito.verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT,
        player, newRoom, PlayerJoinedRoomResult.SUCCESS);
  }
}

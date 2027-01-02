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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Channel;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.define.result.PlayerJoinedRoomResult;
import com.tenio.core.entity.define.result.PlayerLeftRoomResult;
import com.tenio.core.entity.define.result.RoomCreatedResult;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.ChannelManager;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.CreatedRoomException;
import com.tenio.core.exception.PlayerJoinedRoomException;
import com.tenio.core.exception.RemovedNonExistentPlayerException;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.scheduler.task.AutoDisconnectPlayerTask;
import com.tenio.core.server.Server;
import com.tenio.core.server.player.PlayerLifecycleManager;
import java.io.IOException;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/**
 * Exercises server api impl behavior through {@code testAddRoomSuccess}, {@code testAddRoomInvalidName}, {@code
 * testAddRoomCreatedRoomException} and related scenarios.
 */
@DisplayName("Unit Test Cases For RuntimeServerApi (extended)")
class RuntimeServerApiTest {

    /**
     * Creates a test instance for JUnit.
     */
    RuntimeServerApiTest() {
    }

  private Server server;
  private PlayerManager playerManager;
  private RoomManager roomManager;
  private ChannelManager channelManager;
  private DatagramChannelManager datagramChannelManager;
  private EventManager eventManager;
  private ServerApi api;

  /** Deadline for the callback and scheduler race fixtures. */
  private static final long RACE_TIMEOUT_SECONDS = 5;

  /**
   * Both disconnect callbacks synchronously enter the other player's lifecycle.
   * @throws Exception if a fixture thread fails
   */
  @Test
  void disconnectCallbacksCanEnterOppositeIdentities() throws Exception {
    var players = new PlayerManager(eventManager);
    when(server.getPlayerManager()).thenReturn(players);
    var first = new DefaultPlayer("opposite-first");
    var second = new DefaultPlayer("opposite-second");
    players.addPlayer(first);
    players.addPlayer(second);
    var callbacks = new CountDownLatch(2);
    when(eventManager.emit(ServerEvent.DISCONNECT_PLAYER, first, PlayerDisconnectMode.CLIENT_REQUEST))
        .thenAnswer(ignored -> crossIdentity(players, second, callbacks));
    when(eventManager.emit(ServerEvent.DISCONNECT_PLAYER, second, PlayerDisconnectMode.CLIENT_REQUEST))
        .thenAnswer(ignored -> crossIdentity(players, first, callbacks));
    var workers = Executors.newVirtualThreadPerTaskExecutor();
    try {
      var firstLogout = workers.submit(() -> api.logout(first, ConnectionDisconnectMode.CLIENT_REQUEST,
          PlayerDisconnectMode.CLIENT_REQUEST));
      var secondLogout = workers.submit(() -> api.logout(second, ConnectionDisconnectMode.CLIENT_REQUEST,
          PlayerDisconnectMode.CLIENT_REQUEST));
      firstLogout.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
      secondLogout.get(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    } finally {
      workers.shutdownNow();
    }
    assertEquals(0, players.getSnapshotPlayerCount());
  }

  /** Synchronizes the two callbacks before each enters the opposite identity. */
  private static Object crossIdentity(PlayerManager players, Player other, CountDownLatch callbacks)
      throws InterruptedException {
    callbacks.countDown();
    assertTrue(callbacks.await(RACE_TIMEOUT_SECONDS, TimeUnit.SECONDS));
    players.removePlayerIfCurrent(other);
    return null;
  }

  /**
   * Reproduces recovery between detecting an expired detached Player and attempting logout.
   * @throws IOException if a fixture operation fails
   */
  @Test
  void idleScanCannotCloseConnectionRecoveredDuringPrecheck() throws IOException {
    var recovered = new AtomicBoolean();
    var player = mock(PlayerOwnership.class);
    var connection = mock(ManagedConnection.class);
    when(player.getIdentity()).thenReturn("idle-recovery");
    when(playerManager.getPlayerByIdentity("idle-recovery")).thenReturn(player);
    when(playerManager.getSnapshotPlayersList()).thenReturn(List.of(player));
    when(player.getConnection()).thenAnswer(ignored -> recovered.get() ? Optional.of(connection) : Optional.empty());
    when(player.containsConnection()).thenAnswer(ignored -> recovered.get());
    when(connection.isActivated()).thenReturn(true);
    when(player.isReconnectGracePeriodExpired()).thenAnswer(ignored -> {
      recovered.set(true);
      return true;
    });
    doAnswer(ignored -> {
      ((RuntimeServerApi) api).expireIdlePlayer(player);
      return null;
    }).when(server).expireIdlePlayer(player);
    var sweep = new AutoDisconnectPlayerTask();
    sweep.setPlayerManager(playerManager);
    try (var singleton = mockStatic(Server.class)) {
      singleton.when(Server::getInstance).thenReturn(server);
      sweep.scan();
    }
    verify(connection, never()).close(ArgumentMatchers.any(), ArgumentMatchers.any());
    verify(playerManager, never()).beginRetirement(player);
  }

  /** Verifies that an eligible idle candidate is unpublished and still notifies the application. */
  @Test
  void idleExpiryRetiresExactDetachedPlayer() {
    var players = new PlayerManager(eventManager);
    when(server.getPlayerManager()).thenReturn(players);
    var player = mock(PlayerOwnership.class);
    when(player.getIdentity()).thenReturn("idle-expired");
    when(player.isReconnectGracePeriodExpired()).thenReturn(true);
    players.addPlayer(player);

    ((RuntimeServerApi) api).expireIdlePlayer(player);

    assertNull(players.getPlayerByIdentity("idle-expired"));
    verify(eventManager).emit(ServerEvent.DISCONNECT_PLAYER, player, PlayerDisconnectMode.IDLE);
    verify(player).clean();
  }

  /**
   * Token expiry cannot retire a live route when the expired enrollment was detached.
   * @throws IOException if a fixture operation fails
   */
  @Test
  void tokenExpiryPreservesRouteRecoveredOutsideTokenPolicy() throws IOException {
    var player = mock(PlayerOwnership.class);
    var connection = mock(ManagedConnection.class);
    when(player.getIdentity()).thenReturn("token-expired");
    when(playerManager.getPlayerByIdentity("token-expired")).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(connection));

    ((RuntimeServerApi) api).expireRecoveryPlayer(player, () -> true);

    verify(connection, never()).close(ArgumentMatchers.any(), ArgumentMatchers.any());
    verify(playerManager, never()).beginRetirement(player);
  }

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    server = mock(Server.class);
    when(server.getPlayerLifecycleManager()).thenReturn(mock(PlayerLifecycleManager.class));
    playerManager = mock(PlayerManager.class);
    roomManager = mock(RoomManager.class);
    when(roomManager.beginJoin(any(), any())).thenReturn(true);
    channelManager = mock(ChannelManager.class);
    datagramChannelManager = mock(DatagramChannelManager.class);
    eventManager = mock(EventManager.class);
    when(server.getPlayerManager()).thenReturn(playerManager);
    when(server.getRoomManager()).thenReturn(roomManager);
    when(server.getChannelManager()).thenReturn(channelManager);
    when(server.getDatagramChannelManager()).thenReturn(datagramChannelManager);
    when(server.getEventManager()).thenReturn(eventManager);
    api = new RuntimeServerApi(server);
  }

  // --- addRoom ---

  /**
   * Tests addRoom success emits ROOM_CREATED_RESULT with SUCCESS.
   */
  @Test
  @DisplayName("addRoom success emits ROOM_CREATED_RESULT with SUCCESS")
  void testAddRoomSuccess() {
    var setting = mock(InitialRoomSetting.class);
    var room = mock(Room.class);
    Player owner = mock(PlayerOwnership.class);
    api.addRoom(room, setting, owner);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, room, setting,
        RoomCreatedResult.SUCCESS);
  }

  /**
   * Tests addRoom with invalid name emits ROOM_CREATED_RESULT with INVALID_NAME_OR_PASSWORD.
   */
  @Test
  @DisplayName("addRoom with invalid name emits ROOM_CREATED_RESULT with INVALID_NAME_OR_PASSWORD")
  void testAddRoomInvalidName() {
    var setting = mock(InitialRoomSetting.class);
    var room = mock(Room.class);
    Player owner = mock(PlayerOwnership.class);
    doThrow(IllegalArgumentException.class).when(roomManager).addRoomWithOwner(room, setting,
        owner);
    api.addRoom(room, setting, owner);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
  }

  /**
   * Tests addRoom with CreatedRoomException emits ROOM_CREATED_RESULT with exception result.
   */
  @Test
  @DisplayName("addRoom with CreatedRoomException emits ROOM_CREATED_RESULT with exception result")
  void testAddRoomCreatedRoomException() {
    var setting = mock(InitialRoomSetting.class);
    var room = mock(Room.class);
    Player owner = mock(PlayerOwnership.class);
    doThrow(new CreatedRoomException("fail", RoomCreatedResult.REACHED_MAX_ROOMS))
        .when(roomManager).addRoomWithOwner(room, setting, owner);
    api.addRoom(room, setting, owner);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.REACHED_MAX_ROOMS);
  }

  // --- computePlayers ---

  /**
   * Tests computePlayers delegates to playerManager.
   */
  @Test
  @DisplayName("computePlayers delegates to playerManager")
  @SuppressWarnings("unchecked")
  void testComputePlayers() {
    Consumer<Iterator<Player>> consumer = mock(Consumer.class);
    api.computePlayers(consumer);
    verify(playerManager).computePlayers(consumer);
  }

  // --- computeRooms ---

  /**
   * Tests computeRooms delegates to roomManager.
   */
  @Test
  @DisplayName("computeRooms delegates to roomManager")
  @SuppressWarnings("unchecked")
  void testComputeRooms() {
    Consumer<Iterator<Room>> consumer = mock(Consumer.class);
    api.computeRooms(consumer);
    verify(roomManager).computeRooms(consumer);
  }

  // --- getSnapshotRoomCount ---

  /**
   * Tests getSnapshotRoomCount delegates to roomManager.
   */
  @Test
  @DisplayName("getSnapshotRoomCount delegates to roomManager")
  void testGetSnapshotRoomCount() {
    when(roomManager.getSnapshotRoomCount()).thenReturn(7);
    assertEquals(7, api.getSnapshotRoomCount());
  }

  // --- getPlayerByIdentity when not found ---

  /**
   * Tests getPlayerByIdentity returns empty Optional when player not found.
   */
  @Test
  @DisplayName("getPlayerByIdentity returns empty Optional when player not found")
  void testGetPlayerByIdentityNotFound() {
    when(playerManager.getPlayerByIdentity("ghost")).thenReturn(null);
    assertTrue(api.getPlayerByIdentity("ghost").isEmpty());
  }

  // --- channel operations ---

  /**
   * Tests createChannel delegates to channelManager.
   */
  @Test
  @DisplayName("createChannel delegates to channelManager")
  void testCreateChannel() {
    api.createChannel("ch1", "first channel");
    verify(channelManager).createChannel("ch1", "first channel");
  }

  /**
   * Tests removeChannel delegates to channelManager.
   */
  @Test
  @DisplayName("removeChannel delegates to channelManager")
  void testRemoveChannel() {
    api.removeChannel("ch1");
    verify(channelManager).removeChannel("ch1");
  }

  /**
   * Tests subscribeToChannel delegates to channelManager.
   */
  @Test
  @DisplayName("subscribeToChannel delegates to channelManager")
  void testSubscribeToChannel() {
    var channel = mock(Channel.class);
    Player player = mock(PlayerOwnership.class);
    api.subscribeToChannel(channel, player);
    verify(channelManager).subscribe(channel, player);
  }

  /**
   * Tests unsubscribeFromChannel delegates to channelManager.
   */
  @Test
  @DisplayName("unsubscribeFromChannel delegates to channelManager")
  void testUnsubscribeFromChannel() {
    var channel = mock(Channel.class);
    Player player = mock(PlayerOwnership.class);
    api.unsubscribeFromChannel(channel, player);
    verify(channelManager).unsubscribe(channel, player);
  }

  /**
   * Tests unsubscribeFromAllChannels delegates to channelManager.
   */
  @Test
  @DisplayName("unsubscribeFromAllChannels delegates to channelManager")
  void testUnsubscribeFromAllChannels() {
    Player player = mock(PlayerOwnership.class);
    api.unsubscribeFromAllChannels(player);
    verify(channelManager).unsubscribe(player);
  }

  /**
   * Tests broadcastToChannel delegates to channelManager.
   */
  @Test
  @DisplayName("broadcastToChannel delegates to channelManager")
  void testBroadcastToChannel() {
    var channel = mock(Channel.class);
    var message = mock(DataCollection.class);
    api.broadcastToChannel(channel, message);
    verify(channelManager).broadcast(channel, message);
  }

  /**
   * Tests getSubscribedChannelsForPlayer delegates to channelManager.
   */
  @Test
  @DisplayName("getSubscribedChannelsForPlayer delegates to channelManager")
  void testGetSubscribedChannelsForPlayer() {
    Player player = mock(PlayerOwnership.class);
    @SuppressWarnings("unchecked")
    Map<String, Channel> expected = mock(Map.class);
    when(channelManager.getSubscribedChannelsForPlayer(player)).thenReturn(expected);
    assertEquals(expected, api.getSubscribedChannelsForPlayer(player));
  }

  // --- changeRoom ---

  /**
   * Tests changeRoom when player is in a room first leaves then joins new room.
   */
  @Test
  @DisplayName("changeRoom when player is in a room first leaves then joins new room")
  void testChangeRoomPlayerInRoomLeavesFirst() {
    Player player = mock(PlayerOwnership.class);
    var newRoom = mock(Room.class);
    var currentRoom = mock(Room.class);

    when(player.isInRoom()).thenReturn(true, true, false);
    when(player.getCurrentRoom()).thenReturn(Optional.of(currentRoom));

    api.changeRoom(player, newRoom, "", 0, false);

    verify(eventManager).emit(ServerEvent.PLAYER_BEFORE_LEAVE_ROOM, player, currentRoom,
            PlayerLeaveRoomMode.CHANGE_ROOM);

    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, newRoom,
            PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests changeRoom when player is not in a room just joins new room.
   */
  @Test
  @DisplayName("changeRoom when player is not in a room just joins new room")
  void testChangeRoomPlayerNotInRoomJoinsDirectly() {
    Player player = mock(PlayerOwnership.class);
    var newRoom = mock(Room.class);
    when(player.isInRoom()).thenReturn(false);

    api.changeRoom(player, newRoom, "", 0, false);

    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, newRoom,
        PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests changeRoom with null player emits PLAYER_OR_ROOM_UNAVAILABLE.
   */
  @Test
  @DisplayName("changeRoom with null player emits PLAYER_OR_ROOM_UNAVAILABLE")
  void testChangeRoomNullPlayerEmitsUnavailable() {
    var newRoom = mock(Room.class);
    api.changeRoom(null, newRoom, "", 0, false);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, null, newRoom,
        PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
  }

  // --- leaveRoom ---

  /**
   * Tests leaveRoom when player is in a room emits PLAYER_AFTER_LEFT_ROOM with SUCCESS.
   */
  @Test
  @DisplayName("leaveRoom when player is in a room emits PLAYER_AFTER_LEFT_ROOM with SUCCESS")
  void testLeaveRoomSuccess() {
    Player player = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(player.isInRoom()).thenReturn(true);
    when(player.getCurrentRoom()).thenReturn(Optional.of(room));

    api.leaveRoom(player, PlayerLeaveRoomMode.LOG_OUT);

    verify(eventManager).emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, room,
        PlayerLeaveRoomMode.LOG_OUT, PlayerLeftRoomResult.SUCCESS);
  }

  // --- getSnapshotRoomsList ---

  /**
   * Tests getSnapshotRoomsList delegates to roomManager.
   */
  @Test
  @DisplayName("getSnapshotRoomsList delegates to roomManager")
  void testGetSnapshotRoomsList() {
    List<Room> rooms = Collections.emptyList();
    when(roomManager.getSnapshotRoomsList()).thenReturn(rooms);
    assertEquals(rooms, api.getSnapshotRoomsList());
  }

  // --- logout ---

  /**
   * Tests logout calls connection.close() when connection is activated.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("logout calls connection.close() when connection is activated")
  void testLogoutCallsCloseOnActivatedConnection() throws IOException {
    Player player = mock(PlayerOwnership.class);
    ReliableConnection connection = mock(ManagedConnection.class);
    when(player.getIdentity()).thenReturn("active-logout");
    when(playerManager.getPlayerByIdentity("active-logout")).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isActivated()).thenReturn(true);

    api.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests logout with null player returns immediately without side effects.
   */
  @Test
  @DisplayName("logout with null player returns immediately without side effects")
  void testLogoutNullPlayerReturnsImmediately() {
    api.logout(null, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    // no exception, no event emitted
  }

  /**
   * Tests logout with no-connection player emits DISCONNECT_PLAYER and removes player.
   */
  @Test
  @DisplayName("logout with no-connection player emits DISCONNECT_PLAYER and removes player")
  void testLogoutWithNoConnectionDisconnectsPlayer() {
    Player player = mock(PlayerOwnership.class);
    when(player.isInRoom()).thenReturn(false);
    when(player.getIdentity()).thenReturn("alice");
    when(playerManager.getPlayerByIdentity("alice")).thenReturn(player);

    when(playerManager.beginRetirement(player)).thenReturn(true);
    api.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);

    verify(eventManager).emit(ServerEvent.DISCONNECT_PLAYER, player,
        PlayerDisconnectMode.CLIENT_REQUEST);
    verify(playerManager).beginRetirement(player);
    verify(player).clean();
  }

  // --- login ---

  /**
   * Tests login(String) creates player and emits PLAYER_LOGIN.
   */
  @Test
  @DisplayName("login(String) creates player and emits PLAYER_LOGIN")
  void testLoginWithPlayerName() {
    Player player = mock(PlayerOwnership.class);
    when(playerManager.createPlayer("alice")).thenReturn(player);
    when(player.getIdentity()).thenReturn("alice");
    when(playerManager.getPlayerByIdentity("alice")).thenReturn(player);
    api.login("alice");
    verify(playerManager).createPlayer("alice");
    verify(eventManager).emit(ServerEvent.PLAYER_LOGIN, player);
  }

  /**
   * Tests login(String, ReliableConnection) creates player with connection and emits PLAYER_LOGIN.
   */
  @Test
  @DisplayName("login(String, ReliableConnection) creates player with connection and emits PLAYER_LOGIN")
  void testLoginWithPlayerNameAndConnection() {
    Player player = mock(PlayerOwnership.class);
    ReliableConnection connection = mock(ManagedConnection.class);
    when(playerManager.createPlayerWithConnection("alice", connection)).thenReturn(player);
    when(player.getIdentity()).thenReturn("alice");
    when(playerManager.getPlayerByIdentity("alice")).thenReturn(player);
    api.login("alice", connection);
    verify(playerManager).createPlayerWithConnection("alice", connection);
    verify(eventManager).emit(ServerEvent.PLAYER_LOGIN, player);
  }

  /**
   * Tests login(Player) adds player and emits PLAYER_LOGIN.
   */
  @Test
  @DisplayName("login(Player) adds player and emits PLAYER_LOGIN")
  void testLoginWithPlayer() {
    Player player = mock(PlayerOwnership.class);
    when(player.getIdentity()).thenReturn("alice");
    when(playerManager.getPlayerByIdentity("alice")).thenReturn(player);
    api.login(player);
    verify(playerManager).addPlayer(player);
    verify(eventManager).emit(ServerEvent.PLAYER_LOGIN, player);
  }

  // --- createRoom ---

  /**
   * Tests createRoom with null owner creates room and emits SUCCESS.
   */
  @Test
  @DisplayName("createRoom with null owner creates room and emits SUCCESS")
  void testCreateRoomWithNullOwner() {
    var setting = mock(InitialRoomSetting.class);
    var room = mock(Room.class);
    when(roomManager.createRoom(setting)).thenReturn(room);
    Room result = api.createRoom(setting, null);
    assertEquals(room, result);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, room, setting,
        RoomCreatedResult.SUCCESS);
  }

  /**
   * Tests createRoom with owner creates room and emits SUCCESS.
   */
  @Test
  @DisplayName("createRoom with owner creates room and emits SUCCESS")
  void testCreateRoomWithOwner() {
    var setting = mock(InitialRoomSetting.class);
    Player owner = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(roomManager.createRoomWithOwner(setting, owner)).thenReturn(room);
    Room result = api.createRoom(setting, owner);
    assertEquals(room, result);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, room, setting,
        RoomCreatedResult.SUCCESS);
  }

  /**
   * Tests createRoom with IllegalArgumentException emits INVALID_NAME_OR_PASSWORD.
   */
  @Test
  @DisplayName("createRoom with IllegalArgumentException emits INVALID_NAME_OR_PASSWORD")
  void testCreateRoomIllegalArgumentException() {
    var setting = mock(InitialRoomSetting.class);
    doThrow(IllegalArgumentException.class).when(roomManager).createRoom(setting);
    Room result = api.createRoom(setting, null);
    assertNull(result);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.INVALID_NAME_OR_PASSWORD);
  }

  /**
   * Tests createRoom with CreatedRoomException emits the exception result.
   */
  @Test
  @DisplayName("createRoom with CreatedRoomException emits the exception result")
  void testCreateRoomCreatedRoomException() {
    var setting = mock(InitialRoomSetting.class);
    doThrow(new CreatedRoomException("fail", RoomCreatedResult.REACHED_MAX_ROOMS))
        .when(roomManager).createRoom(setting);
    Room result = api.createRoom(setting, null);
    assertNull(result);
    verify(eventManager).emit(ServerEvent.ROOM_CREATED_RESULT, null, setting,
        RoomCreatedResult.REACHED_MAX_ROOMS);
  }

  // --- joinRoom ---

  /**
   * Tests joinRoom with null player emits PLAYER_OR_ROOM_UNAVAILABLE.
   */
  @Test
  @DisplayName("joinRoom with null player emits PLAYER_OR_ROOM_UNAVAILABLE")
  void testJoinRoomNullPlayer() {
    var room = mock(Room.class);
    api.joinRoom(null, room, "", 0, false);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, null, room,
        PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
  }

  /**
   * Tests joinRoom with null room emits PLAYER_OR_ROOM_UNAVAILABLE.
   */
  @Test
  @DisplayName("joinRoom with null room emits PLAYER_OR_ROOM_UNAVAILABLE")
  void testJoinRoomNullRoom() {
    Player player = mock(PlayerOwnership.class);
    api.joinRoom(player, null, "", 0, false);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, null,
        PlayerJoinedRoomResult.PLAYER_OR_ROOM_UNAVAILABLE);
  }

  /**
   * Tests joinRoom when player is already in another room emits PLAYER_IS_IN_ANOTHER_ROOM.
   */
  @Test
  @DisplayName("joinRoom when player is already in another room emits PLAYER_IS_IN_ANOTHER_ROOM")
  void testJoinRoomPlayerAlreadyInRoom() {
    Player player = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(player.isInRoom()).thenReturn(true);
    api.joinRoom(player, room, "", 0, false);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
        PlayerJoinedRoomResult.PLAYER_IS_IN_ANOTHER_ROOM);
  }

  /**
   * Tests joinRoom success adds player to room and emits SUCCESS.
   */
  @Test
  @DisplayName("joinRoom success adds player to room and emits SUCCESS")
  void testJoinRoomSuccess() {
    Player player = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(player.isInRoom()).thenReturn(false);
    api.joinRoom(player, room, "", 0, false);
    verify(room).addPlayer(player, "", false, 0);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
        PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests joinRoom with PlayerJoinedRoomException emits the exception result.
   */
  @Test
  @DisplayName("joinRoom with PlayerJoinedRoomException emits the exception result")
  void testJoinRoomPlayerJoinedRoomException() {
    Player player = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(player.isInRoom()).thenReturn(false);
    doThrow(new PlayerJoinedRoomException("fail", PlayerJoinedRoomResult.ROOM_IS_FULL))
        .when(room).addPlayer(player, "", false, 0);
    api.joinRoom(player, room, "", 0, false);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
        PlayerJoinedRoomResult.ROOM_IS_FULL);
  }

  /**
   * Tests joinRoom with AddedDuplicatedPlayerException emits DUPLICATED_PLAYER.
   */
  @Test
  @DisplayName("joinRoom with AddedDuplicatedPlayerException emits DUPLICATED_PLAYER")
  void testJoinRoomAddedDuplicatedPlayerException() {
    Player player = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(player.isInRoom()).thenReturn(false);
    when(player.getIdentity()).thenReturn("alice");
    doThrow(new AddedDuplicatedPlayerException(player))
        .when(room).addPlayer(player, "", false, 0);
    api.joinRoom(player, room, "", 0, false);
    verify(eventManager).emit(ServerEvent.PLAYER_JOINED_ROOM_RESULT, player, room,
        PlayerJoinedRoomResult.DUPLICATED_PLAYER);
  }

  // --- leaveRoom edge cases ---

  /**
   * Tests leaveRoom when player is not in a room emits PLAYER_ALREADY_LEFT_ROOM.
   */
  @Test
  @DisplayName("leaveRoom when player is not in a room emits PLAYER_ALREADY_LEFT_ROOM")
  void testLeaveRoomPlayerNotInRoom() {
    Player player = mock(PlayerOwnership.class);
    when(player.isInRoom()).thenReturn(false);
    api.leaveRoom(player, PlayerLeaveRoomMode.LOG_OUT);
    verify(eventManager).emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, null,
        PlayerLeaveRoomMode.LOG_OUT, PlayerLeftRoomResult.PLAYER_ALREADY_LEFT_ROOM);
  }

  /**
   * Tests leaveRoom with RemovedNonExistentPlayerException emits PLAYER_ALREADY_LEFT_ROOM.
   */
  @Test
  @DisplayName("leaveRoom with RemovedNonExistentPlayerException emits PLAYER_ALREADY_LEFT_ROOM")
  void testLeaveRoomRemovedNonExistentPlayerException() {
    Player player = mock(PlayerOwnership.class);
    var room = mock(Room.class);
    when(player.isInRoom()).thenReturn(true);
    when(player.getCurrentRoom()).thenReturn(Optional.of(room));
    doThrow(RemovedNonExistentPlayerException.class).when(room).removePlayer(player);
    api.leaveRoom(player, PlayerLeaveRoomMode.LOG_OUT);
    verify(eventManager).emit(ServerEvent.PLAYER_AFTER_LEFT_ROOM, player, room,
        PlayerLeaveRoomMode.LOG_OUT, PlayerLeftRoomResult.PLAYER_ALREADY_LEFT_ROOM);
  }

  // --- removeRoom ---

  /**
   * Tests removeRoom with null room returns immediately without side effects.
   */
  @Test
  @DisplayName("removeRoom with null room returns immediately without side effects")
  void testRemoveRoomWithNull() {
    api.removeRoom(null, RoomRemoveMode.WHEN_EMPTY);
    // just verify no NPE is thrown
  }

  /**
   * Tests removeRoom emits ROOM_WILL_BE_REMOVED and removes room by id.
   */
  @Test
  @DisplayName("removeRoom emits ROOM_WILL_BE_REMOVED and removes room by id")
  void testRemoveRoomSuccess() {
    var room = mock(Room.class);
    when(room.getId()).thenReturn(42L);
    when(roomManager.beginRemoval(room)).thenReturn(true);
    api.removeRoom(room, RoomRemoveMode.WHEN_EMPTY);
    verify(eventManager).emit(ServerEvent.ROOM_WILL_BE_REMOVED, room, RoomRemoveMode.WHEN_EMPTY);
    verify(roomManager).finishRemoval(room);
  }

  /** Revalidates a scan candidate after a new room member arrives. */
  @Test
  void idleRemovalSkipsRoomThatGainedMember() {
    var rooms = new RoomManager(eventManager);
    when(server.getRoomManager()).thenReturn(rooms);
    var room = mock(Room.class);
    when(room.getRoomRemoveMode()).thenReturn(RoomRemoveMode.WHEN_EMPTY);
    rooms.addRoom(room);

    ((RuntimeServerApi) api).removeIdleRoom(room);

    assertSame(room, rooms.getRoomById(room.getId()));
    verify(eventManager, never()).emit(ServerEvent.ROOM_WILL_BE_REMOVED, room, RoomRemoveMode.WHEN_EMPTY);
    assertTrue(rooms.beginRemoval(room));
    rooms.cancelRemoval(room);
  }

  /** A delayed removal of a room must not remove a replacement with its ID. */
  @Test
  void staleRoomRemovalCannotRemoveReplacement() {
    var rooms = new RoomManager(eventManager);
    when(server.getRoomManager()).thenReturn(rooms);
    var old = mock(Room.class);
    var replacement = mock(Room.class);
    when(old.getId()).thenReturn(42L);
    when(replacement.getId()).thenReturn(42L);
    rooms.addRoom(old);
    api.removeRoom(old, RoomRemoveMode.WHEN_EMPTY);
    rooms.addRoom(replacement);

    api.removeRoom(old, RoomRemoveMode.WHEN_EMPTY);

    assertSame(replacement, rooms.getRoomById(42L));
    verify(eventManager).emit(ServerEvent.ROOM_WILL_BE_REMOVED, old, RoomRemoveMode.WHEN_EMPTY);
  }

  // --- additional simple delegates ---

  /**
   * Tests getSnapshotPlayerCount delegates to playerManager.
   */
  @Test
  @DisplayName("getSnapshotPlayerCount delegates to playerManager")
  void testGetSnapshotPlayerCount() {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(5);
    assertEquals(5, api.getSnapshotPlayerCount());
  }

  /**
   * Tests getSnapshotPlayersList delegates to playerManager.
   */
  @Test
  @DisplayName("getSnapshotPlayersList delegates to playerManager")
  void testGetSnapshotPlayersList() {
    List<Player> list = Collections.emptyList();
    when(playerManager.getSnapshotPlayersList()).thenReturn(list);
    assertEquals(list, api.getSnapshotPlayersList());
  }

  /**
   * Tests getRoomById returns non-empty Optional when room is found.
   */
  @Test
  @DisplayName("getRoomById returns non-empty Optional when room is found")
  void testGetRoomByIdFound() {
    var room = mock(Room.class);
    when(roomManager.getRoomById(1L)).thenReturn(room);
    assertTrue(api.getRoomById(1L).isPresent());
    assertEquals(room, api.getRoomById(1L).get());
  }

  /**
   * Tests getRoomById returns empty Optional when room is not found.
   */
  @Test
  @DisplayName("getRoomById returns empty Optional when room is not found")
  void testGetRoomByIdNotFound() {
    when(roomManager.getRoomById(99L)).thenReturn(null);
    assertTrue(api.getRoomById(99L).isEmpty());
  }

  /**
   * Tests getPlayerByIdentity returns non-empty Optional when player is found.
   */
  @Test
  @DisplayName("getPlayerByIdentity returns non-empty Optional when player is found")
  void testGetPlayerByIdentityFound() {
    Player player = mock(PlayerOwnership.class);
    when(playerManager.getPlayerByIdentity("alice")).thenReturn(player);
    assertTrue(api.getPlayerByIdentity("alice").isPresent());
    assertEquals(player, api.getPlayerByIdentity("alice").get());
  }

  /** Advertises only the live physical Stream's paired, available Datagram endpoint. */
  @Test
  @DisplayName("getDatagramPort uses exact connection and named scope")
  void testGetDatagramPort() {
    var connection = mock(ManagedConnection.class);
    var registry = mock(ConnectionManager.class);
    when(server.getConnectionManager()).thenReturn(registry);
    when(connection.hasManagedStream()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(connection.getId()).thenReturn(42L);
    when(registry.getConnectionById(42L)).thenReturn(connection);

    var scope = new DatagramAssociationScope("game", 9090);
    when(connection.namedReliableScope()).thenReturn(scope);
    assertTrue(api.getDatagramPort(connection).isEmpty());
    scope.activate();
    assertEquals(OptionalInt.of(9090), api.getDatagramPort(connection));
    when(registry.getConnectionById(42L)).thenReturn(null);
    assertTrue(api.getDatagramPort(connection).isEmpty());
    when(registry.getConnectionById(42L)).thenReturn(connection);
    when(connection.namedReliableScope()).thenReturn(new DatagramAssociationScope("other", 0));
    assertTrue(api.getDatagramPort(connection).isEmpty());
    when(connection.namedReliableScope()).thenReturn(scope);
    scope.deactivate();
    assertTrue(api.getDatagramPort(connection).isEmpty());
    assertTrue(api.getDatagramPort(null).isEmpty());
  }

  /**
   * Tests getStartedTime delegates to server.
   */
  @Test
  @DisplayName("getStartedTime delegates to server")
  void testGetStartedTime() {
    when(server.getStartedTime()).thenReturn(12345L);
    assertEquals(12345L, api.getStartedTime());
  }

  /**
   * Tests getUptime delegates to server.
   */
  @Test
  @DisplayName("getUptime delegates to server")
  void testGetUptime() {
    when(server.getUptime()).thenReturn(99L);
    assertEquals(99L, api.getUptime());
  }

  /**
   * Tests logout catches IOException from connection.close without propagating.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("logout catches IOException from connection.close without propagating")
  void testLogoutHandlesIOExceptionFromConnectionClose() throws IOException {
    Player player = mock(PlayerOwnership.class);
    ReliableConnection connection = mock(ManagedConnection.class);
    when(player.getIdentity()).thenReturn("failed-close");
    when(playerManager.getPlayerByIdentity("failed-close")).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isActivated()).thenReturn(true);
    doThrow(new IOException("close failed")).when(connection).close(
        ArgumentMatchers.any(), ArgumentMatchers.any());
    Assertions.assertDoesNotThrow(
        () -> api.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST,
            PlayerDisconnectMode.CLIENT_REQUEST));
  }

  /**
   * Tests logout without connection emits DISCONNECT_PLAYER and removes player.
   */
  @Test
  @DisplayName("logout without connection emits DISCONNECT_PLAYER and removes player")
  void testLogoutWithoutConnectionEmitsDisconnectAndRemovesPlayer() {
    Player player = mock(PlayerOwnership.class);
    when(player.getConnection()).thenReturn(Optional.empty());
    when(player.isInRoom()).thenReturn(false);
    when(player.getIdentity()).thenReturn("test-player");
    when(playerManager.getPlayerByIdentity("test-player")).thenReturn(player);
    when(playerManager.beginRetirement(player)).thenReturn(true);
    api.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    verify(eventManager).emit(ServerEvent.DISCONNECT_PLAYER, player, PlayerDisconnectMode.CLIENT_REQUEST);
    verify(playerManager).beginRetirement(player);
  }

  /**
   * Tests logout removes an active player even when connection close retains it.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  @DisplayName("logout removes an active player even when connection close retains it")
  void testLogoutRemovesActivePlayerAfterConnectionClose() throws IOException {
    Player player = mock(PlayerOwnership.class);
    ReliableConnection connection = mock(ManagedConnection.class);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isActivated()).thenReturn(true);
    when(player.isInRoom()).thenReturn(false);
    when(player.getIdentity()).thenReturn("retained-player");
    when(playerManager.getPlayerByIdentity("retained-player")).thenReturn(player);

    when(playerManager.beginRetirement(player)).thenReturn(true);
    api.logout(player, ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);

    verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
    verify(eventManager).emit(ServerEvent.DISCONNECT_PLAYER, player,
        PlayerDisconnectMode.CLIENT_REQUEST);
    verify(playerManager).beginRetirement(player);
    verify(player).clean();
  }

  /**
   * A removed registration cannot publish a login or remove its replacement.
   */
  @Test
  void retiredRegistrationCannotPublishLogin() {
    Player retired = mock(PlayerOwnership.class);
    Player replacement = mock(PlayerOwnership.class);
    when(retired.getIdentity()).thenReturn("retired");
    when(playerManager.createPlayer("retired")).thenReturn(retired);
    when(playerManager.getPlayerByIdentity("retired")).thenReturn(replacement);

    Assertions.assertThrows(IllegalStateException.class, () -> api.login("retired"));
    verify(playerManager, never()).removePlayerIfCurrent(retired);
    verify(eventManager, never()).emit(ServerEvent.PLAYER_LOGIN, retired);
  }

}

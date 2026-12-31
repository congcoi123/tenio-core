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

package com.tenio.core.entity.manager.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tenio.core.api.implement.RuntimeServerApi;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.entity.setting.strategy.RoomPlayerSlotGeneratedStrategy;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomPlayerSlotGeneratedStrategy;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomCredentialValidatedStrategy;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedRoomException;
import com.tenio.core.exception.CreatedRoomException;
import com.tenio.core.server.Server;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * Exercises room manager impl behavior through {@code newConfiguredRoom}, {@code testNewInstance}, {@code
 * testGetRoomCountInitiallyZero} and related scenarios.
 */
@DisplayName("Unit Test Cases For RoomManager")
class RoomManagerTest {

  /**
   * Latch wait seconds for this fixture.
   */
  private static final int LATCH_WAIT_SECONDS = 5;

  /**
   * Future wait seconds for this fixture.
   */
  private static final int FUTURE_WAIT_SECONDS = 5;

    /**
     * Creates a test instance for JUnit.
     */
    RoomManagerTest() {
    }

  private RoomManager roomManager;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
  void setUp() {
    EventManager eventManager = new EventManager();
    roomManager = new RoomManager(eventManager);
  }

  private Room newConfiguredRoom() {
    Room room = new DefaultRoom();
    room.configureRoomCredentialValidatedStrategy(new DefaultRoomCredentialValidatedStrategy());
    return room;
  }

  /**
   * Tests newInstance creates non-null manager.
   */
  @Test
  @DisplayName("Test newInstance creates non-null manager")
  void testNewInstance() {
    assertNotNull(new RoomManager(new EventManager()));
  }

  /**
   * Tests getSnapshotRoomCount is zero initially.
   */
  @Test
  @DisplayName("Test getSnapshotRoomCount is zero initially")
  void testGetRoomCountInitiallyZero() {
    assertEquals(0, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests addRoom increases room count.
   */
  @Test
  @DisplayName("Test addRoom increases room count")
  void testAddRoomIncreasesCount() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);
    assertEquals(1, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests addRoom duplicate throws AddedDuplicatedRoomException.
   */
  @Test
  @DisplayName("Test addRoom duplicate throws AddedDuplicatedRoomException")
  void testAddRoomDuplicateThrows() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);
    assertThrows(AddedDuplicatedRoomException.class, () -> roomManager.addRoom(room));
  }

  /**
   * Tests containsRoomId returns true when room exists.
   */
  @Test
  @DisplayName("Test containsRoomId returns true when room exists")
  void testContainsRoomIdTrue() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);
    assertTrue(roomManager.containsRoomId(room.getId()));
  }

  /**
   * Tests containsRoomId returns false when room does not exist.
   */
  @Test
  @DisplayName("Test containsRoomId returns false when room does not exist")
  void testContainsRoomIdFalse() {
    assertFalse(roomManager.containsRoomId(99999L));
  }

  /**
   * Tests containsRoomName returns true when room with that name exists.
   */
  @Test
  @DisplayName("Test containsRoomName returns true when room with that name exists")
  void testContainsSnapshotRoomNameTrue() {
    Room room = newConfiguredRoom();
    room.setName("MyRoom");
    roomManager.addRoom(room);
    assertTrue(roomManager.containsSnapshotRoomName("MyRoom"));
  }

  /**
   * Tests containsSnapshotRoomName returns false when no such name exists.
   */
  @Test
  @DisplayName("Test containsSnapshotRoomName returns false when no such name exists")
  void testContainsSnapshotRoomNameFalse() {
    assertFalse(roomManager.containsSnapshotRoomName("NonExistentRoom"));
  }

  /**
   * Tests getRoomById returns room when it exists.
   */
  @Test
  @DisplayName("Test getRoomById returns room when it exists")
  void testGetRoomByIdFound() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);
    assertEquals(room, roomManager.getRoomById(room.getId()));
  }

  /**
   * Tests getRoomById returns null when room does not exist.
   */
  @Test
  @DisplayName("Test getRoomById returns null when room does not exist")
  void testGetRoomByIdNotFound() {
    assertNull(roomManager.getRoomById(99999L));
  }

  /**
   * Tests getSnapshotRoomsList is empty initially.
   */
  @Test
  @DisplayName("Test getSnapshotRoomsList is empty initially")
  void testGetSnapshotRoomsListInitiallyEmpty() {
    assertTrue(roomManager.getSnapshotRoomsList().isEmpty());
  }

  /**
   * Tests getSnapshotRoomsList contains added rooms.
   */
  @Test
  @DisplayName("Test getSnapshotRoomsList contains added rooms")
  void testGetSnapshotRoomsListContainsRooms() {
    Room room1 = new DefaultRoom();
    Room room2 = new DefaultRoom();
    roomManager.addRoom(room1);
    roomManager.addRoom(room2);
    assertEquals(2, roomManager.getSnapshotRoomsList().size());
  }

  /**
   * Tests getSnapshotRoomsListByName returns matching rooms.
   */
  @Test
  @DisplayName("Test getSnapshotRoomsListByName returns matching rooms")
  void testGetSnapshotRoomsListByName() {
    Room room = newConfiguredRoom();
    room.setName("SpecialRoom");
    roomManager.addRoom(room);
    List<Room> result = roomManager.getSnapshotRoomsListByName("SpecialRoom");
    assertEquals(1, result.size());
    assertEquals(room, result.get(0));
  }

  /**
   * Tests getSnapshotRoomsListByName returns empty for unknown name.
   */
  @Test
  @DisplayName("Test getSnapshotRoomsListByName returns empty for unknown name")
  void testGetSnapshotRoomsListByNameEmpty() {
    assertTrue(roomManager.getSnapshotRoomsListByName("Unknown").isEmpty());
  }

  /**
   * Tests computeRooms iterates all rooms.
   */
  @Test
  @DisplayName("Test computeRooms iterates all rooms")
  void testComputeRooms() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);
    AtomicInteger count = new AtomicInteger(0);
    roomManager.computeRooms(iterator -> {
      while (iterator.hasNext()) {
        iterator.next();
        count.incrementAndGet();
      }
    });
    assertEquals(1, count.get());
  }

  /**
   * Tests computeRooms allows the callback to remove a room.
   */
  @Test
  @DisplayName("computeRooms allows the callback to remove a room")
  void testComputeRoomsAllowsCallbackMutation() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);

    roomManager.computeRooms(iterator -> {
      while (iterator.hasNext()) {
        roomManager.removeRoomById(iterator.next().getId());
      }
    });

    assertEquals(0, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests removeRoomById decreases room count.
   */
  @Test
  @DisplayName("Test removeRoomById decreases room count")
  void testRemoveRoomById() {
    Room room = new DefaultRoom();
    roomManager.addRoom(room);
    assertEquals(1, roomManager.getSnapshotRoomCount());
    roomManager.removeRoomById(room.getId());
    assertEquals(0, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests configureMaxRooms limits room creation.
   */
  @Test
  @DisplayName("Test configureMaxRooms limits room creation")
  void testConfigureMaxRooms() {
    roomManager.configureMaxRooms(1);
    Player owner = mock(Player.class);
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("Room1")
        .setMaxParticipants(10)
        .setMaxSpectators(5)
        .setActivated(true)
        .build();
    roomManager.createRoomWithOwner(setting, owner);
    assertThrows(CreatedRoomException.class, () -> roomManager.createRoomWithOwner(setting, owner));
  }

  /**
   * Omitted strategies are resolved at room registration, not by the API builder.
   * Reusing an uncustomized setting must not share mutable participant-slot state.
   */
  @Test
  void defaultStrategiesAreInstalledIndependentlyForEveryRoom() {
    var setting = new InitialRoomSetting.Builder().setName("Shared settings").setMaxParticipants(2).build();
    assertNull(setting.getRoomPlayerSlotGeneratedStrategy());
    assertNull(setting.getRoomCredentialValidatedStrategy());
    Room first = spy(new DefaultRoom());
    Room second = spy(new DefaultRoom());
    roomManager.addRoomWithOwner(first, setting, null);
    roomManager.addRoomWithOwner(second, setting, null);

    var firstSlot = ArgumentCaptor.forClass(RoomPlayerSlotGeneratedStrategy.class);
    var secondSlot = ArgumentCaptor.forClass(RoomPlayerSlotGeneratedStrategy.class);
    verify(first).configurePlayerSlotGeneratedStrategy(firstSlot.capture());
    verify(second).configurePlayerSlotGeneratedStrategy(secondSlot.capture());
    assertInstanceOf(DefaultRoomPlayerSlotGeneratedStrategy.class, firstSlot.getValue());
    assertInstanceOf(DefaultRoomPlayerSlotGeneratedStrategy.class, secondSlot.getValue());
    assertNotSame(firstSlot.getValue(), secondSlot.getValue());
    assertSame(first, firstSlot.getValue().getRoom());
    assertSame(second, secondSlot.getValue().getRoom());
    verify(first).configureRoomCredentialValidatedStrategy(
        isA(DefaultRoomCredentialValidatedStrategy.class));
    verify(second).configureRoomCredentialValidatedStrategy(
        isA(DefaultRoomCredentialValidatedStrategy.class));
  }

  /**
   * Tests createRoomWithOwner creates and adds a room.
   */
  @Test
  @DisplayName("Test createRoomWithOwner creates and adds a room")
  void testCreateRoomWithOwner() {
    Player owner = mock(Player.class);
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("TestRoom")
        .setPassword("pass")
        .setMaxParticipants(10)
        .setMaxSpectators(5)
        .setActivated(true)
        .build();
    Room room = roomManager.createRoomWithOwner(setting, owner);
    assertNotNull(room);
    assertEquals(1, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests changeRoomName updates room name.
   */
  @Test
  @DisplayName("Test changeRoomName updates room name")
  void testChangeRoomName() {
    Room room = newConfiguredRoom();
    room.setName("OldName");
    roomManager.addRoom(room);
    roomManager.changeRoomName(room, "NewName");
    assertEquals("NewName", room.getName());
  }

  /**
   * Tests changeRoomPassword updates room password.
   */
  @Test
  @DisplayName("Test changeRoomPassword updates room password")
  void testChangeRoomPassword() {
    Room room = newConfiguredRoom();
    roomManager.addRoom(room);
    roomManager.changeRoomPassword(room, "newpass");
    assertEquals("newpass", room.getPassword());
  }

  /**
   * Tests changeRoomCapacity with valid capacity updates room.
   */
  @Test
  @DisplayName("Test changeRoomCapacity with valid capacity updates room")
  void testChangeRoomCapacityValid() {
    Room room = new DefaultRoom();
    room.setCapacity(5, 5);
    roomManager.addRoom(room);
    roomManager.changeRoomCapacity(room, 10, 10);
    assertEquals(10, room.getMaxParticipants());
    assertEquals(10, room.getMaxSpectators());
  }

  /**
   * Tests changeRoomCapacity with too-small participants throws.
   */
  @Test
  @DisplayName("Test changeRoomCapacity with too-small participants throws")
  void testChangeRoomCapacityTooSmallParticipantsThrows() {
    Room room = new DefaultRoom();
    room.setCapacity(5, 5);
    roomManager.addRoom(room);
    assertThrows(IllegalArgumentException.class, () -> roomManager.changeRoomCapacity(room, 0, 10));
  }

  /**
   * Tests changeRoomCapacity with too-small spectators throws.
   */
  @Test
  @DisplayName("Test changeRoomCapacity with too-small spectators throws")
  void testChangeRoomCapacityTooSmallSpectatorsThrows() {
    Room room = new DefaultRoom();
    room.setCapacity(5, 5);
    roomManager.addRoom(room);
    assertThrows(IllegalArgumentException.class, () -> roomManager.changeRoomCapacity(room, 10, 0));
  }

  /**
   * Tests createRoom default method creates room without owner.
   */
  @Test
  @DisplayName("Test createRoom default method creates room without owner")
  void testCreateRoomDefaultMethodCreatesRoomWithoutOwner() {
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("DefaultRoom")
        .setMaxParticipants(4)
        .setMaxSpectators(2)
        .setActivated(true)
        .build();
    Room room = roomManager.createRoom(setting);
    assertNotNull(room);
    assertTrue(room.getOwner().isEmpty());
    assertEquals(1, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests addRoomWithOwner throws when max rooms exceeded.
   */
  @Test
  @DisplayName("Test addRoomWithOwner throws when max rooms exceeded")
  void testAddRoomWithOwnerThrowsWhenMaxRoomsExceeded() {
    roomManager.configureMaxRooms(1);
    Player owner = mock(Player.class);
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("Room")
        .setMaxParticipants(4)
        .setMaxSpectators(2)
        .setActivated(true)
        .build();
    Room room1 = new DefaultRoom();
    roomManager.addRoomWithOwner(room1, setting, owner);
    Room room2 = new DefaultRoom();
    assertThrows(CreatedRoomException.class, () -> roomManager.addRoomWithOwner(room2, setting, owner));
  }

  /**
   * Tests addRoomWithOwner with non-null properties applies them to room.
   */
  @Test
  @DisplayName("Test addRoomWithOwner with non-null properties applies them to room")
  void testAddRoomWithOwnerWithProperties() {
    Player owner = mock(Player.class);
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("PropRoom")
        .setMaxParticipants(4)
        .setMaxSpectators(2)
        .setActivated(true)
        .setProperties(Map.of("key1", "val1", "key2", 42))
        .build();
    Room room = new DefaultRoom();
    roomManager.addRoomWithOwner(room, setting, owner);
    assertEquals("val1", room.getProperty("key1"));
    assertEquals(42, room.getProperty("key2"));
  }

  /**
   * Tests createRoomWithOwner with non-null properties applies them to room.
   */
  @Test
  @DisplayName("Test createRoomWithOwner with non-null properties applies them to room")
  void testCreateRoomWithOwnerWithProperties() {
    Player owner = mock(Player.class);
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("PropRoom2")
        .setMaxParticipants(4)
        .setMaxSpectators(2)
        .setActivated(true)
        .setProperties(Map.of("propKey", "propVal"))
        .build();
    Room room = roomManager.createRoomWithOwner(setting, owner);
    assertNotNull(room);
    assertEquals("propVal", room.getProperty("propKey"));
  }

  /**
   * Registers a Room implementation with its own existing membership through the configured path.
   */
  @Test
  void configuredRegistrationPreservesCustomMembership() {
    Room backingRoom = new DefaultRoom();
    backingRoom.setMaxSpectators(2);
    Player member = new DefaultPlayer("member");
    backingRoom.addPlayer(member, true);
    Room customRoom = mock(Room.class, delegatesTo(backingRoom));
    var setting = new InitialRoomSetting.Builder().setName("Custom").setMaxSpectators(2).build();
    Server server = mock(Server.class);
    when(server.getRoomManager()).thenReturn(roomManager);
    when(server.getEventManager()).thenReturn(new EventManager());
    var api = new RuntimeServerApi(server);
    assertSame(customRoom, api.addRoom(customRoom, setting, member));

    assertSame(customRoom, roomManager.getRoomById(customRoom.getId()));
    assertSame(member, customRoom.getOwner().orElseThrow());
    assertSame(member, customRoom.getPlayerByIdentity(member.getIdentity()).orElseThrow());
    assertEquals(List.of(member), customRoom.getSnapshotSpectatorsList());

    var duplicate = new InitialRoomSetting.Builder().setName("Duplicate").build();
    assertThrows(AddedDuplicatedRoomException.class,
        () -> roomManager.addRoomWithOwner(customRoom, duplicate, null));
    assertEquals("Custom", customRoom.getName());
    assertSame(member, customRoom.getOwner().orElseThrow());
    assertEquals(List.of(member), customRoom.getSnapshotSpectatorsList());
    Player guest = new DefaultPlayer("guest");
    api.joinRoom(guest, customRoom, null, Room.DEFAULT_SLOT, true);
    assertSame(customRoom, guest.getCurrentRoom().orElseThrow());
    assertEquals(2, customRoom.getSnapshotSpectatorCount());
    api.leaveRoom(guest, PlayerLeaveRoomMode.CHANGE_ROOM);
    assertTrue(guest.getCurrentRoom().isEmpty());
    assertEquals(List.of(member), customRoom.getSnapshotSpectatorsList());
    customRoom.removePlayer(member);
    assertTrue(customRoom.isSnapshotEmpty());
    assertTrue(customRoom.getOwner().isEmpty());
  }

  /**
   * Reserves capacity while a custom room is configured without publishing it early.
   *
   * @throws Exception if a fixture thread fails
   */
  @Test
  void pendingRegistrationReservesCapacity() throws Exception {
    roomManager.configureMaxRooms(1);
    Room configuringRoom = mock(Room.class);
    Room rejectedRoom = mock(Room.class);
    when(configuringRoom.getId()).thenReturn(101L);
    when(rejectedRoom.getId()).thenReturn(102L);
    var setting = new InitialRoomSetting.Builder().setName("Custom").build();
    var configuring = new CountDownLatch(1);
    var readyToPublish = new CountDownLatch(1);
    doAnswer(call -> {
      configuring.countDown();
      assertTrue(readyToPublish.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      return null;
    }).when(configuringRoom).setName("Custom");

    try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending = tasks.submit(() -> roomManager.addRoomWithOwner(configuringRoom, setting, null));
      try {
        assertTrue(configuring.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        assertNull(roomManager.getRoomById(101L));
        assertEquals(0, roomManager.getSnapshotRoomCount());
        assertThrows(AddedDuplicatedRoomException.class, () -> roomManager.addRoom(configuringRoom));
        assertThrows(CreatedRoomException.class, () -> roomManager.addRoomWithOwner(rejectedRoom, setting, null));
        verify(rejectedRoom).getId();
        verifyNoMoreInteractions(rejectedRoom);
      } finally {
        readyToPublish.countDown();
      }
      pending.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
    }
    assertSame(configuringRoom, roomManager.getRoomById(101L));
    assertEquals(1, roomManager.getSnapshotRoomCount());
  }

  /**
   * A custom setup failure releases the reserved ID and capacity for a subsequent registration.
   */
  @Test
  void failedCustomConfigurationReleasesReservation() {
    roomManager.configureMaxRooms(1);
    Room customRoom = mock(Room.class);
    when(customRoom.getId()).thenReturn(Long.MAX_VALUE);
    doThrow(new IllegalArgumentException("Invalid name")).doNothing().when(customRoom).setName("Custom");
    var setting = new InitialRoomSetting.Builder().setName("Custom").build();

    assertThrows(IllegalArgumentException.class, () -> roomManager.addRoomWithOwner(customRoom, setting, null));
    assertEquals(0, roomManager.getSnapshotRoomCount());
    assertNull(roomManager.getRoomById(Long.MAX_VALUE));
    roomManager.addRoomWithOwner(customRoom, setting, null);
    assertSame(customRoom, roomManager.getRoomById(Long.MAX_VALUE));
  }
}

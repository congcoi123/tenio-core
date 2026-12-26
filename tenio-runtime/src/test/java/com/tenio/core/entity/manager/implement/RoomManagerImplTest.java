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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomCredentialValidatedStrategy;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedRoomException;
import com.tenio.core.exception.CreatedRoomException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises room manager impl behavior through {@code newConfiguredRoom}, {@code testNewInstance}, {@code
 * testGetRoomCountInitiallyZero} and related scenarios.
 */
@DisplayName("Unit Test Cases For RoomManagerImpl")
class RoomManagerImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    RoomManagerImplTest() {
    }

  private RoomManager roomManager;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
  void setUp() {
    EventManager eventManager = EventManager.newInstance();
    roomManager = RoomManagerImpl.newInstance(eventManager);
  }

  private Room newConfiguredRoom() {
    Room room = DefaultRoom.newInstance();
    room.configureRoomCredentialValidatedStrategy(new DefaultRoomCredentialValidatedStrategy());
    return room;
  }

  /**
   * Tests newInstance creates non-null manager.
   */
  @Test
  @DisplayName("Test newInstance creates non-null manager")
  void testNewInstance() {
    assertNotNull(RoomManagerImpl.newInstance(EventManager.newInstance()));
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
    Room room = DefaultRoom.newInstance();
    roomManager.addRoom(room);
    assertEquals(1, roomManager.getSnapshotRoomCount());
  }

  /**
   * Tests addRoom duplicate throws AddedDuplicatedRoomException.
   */
  @Test
  @DisplayName("Test addRoom duplicate throws AddedDuplicatedRoomException")
  void testAddRoomDuplicateThrows() {
    Room room = DefaultRoom.newInstance();
    roomManager.addRoom(room);
    assertThrows(AddedDuplicatedRoomException.class, () -> roomManager.addRoom(room));
  }

  /**
   * Tests containsRoomId returns true when room exists.
   */
  @Test
  @DisplayName("Test containsRoomId returns true when room exists")
  void testContainsRoomIdTrue() {
    Room room = DefaultRoom.newInstance();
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
    Room room = DefaultRoom.newInstance();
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
    Room room1 = DefaultRoom.newInstance();
    Room room2 = DefaultRoom.newInstance();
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
    Room room = DefaultRoom.newInstance();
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
    Room room = DefaultRoom.newInstance();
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
    Room room = DefaultRoom.newInstance();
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
    InitialRoomSetting setting = InitialRoomSetting.Builder.newInstance()
        .setName("Room1")
        .setMaxParticipants(10)
        .setMaxSpectators(5)
        .setActivated(true)
        .build();
    roomManager.createRoomWithOwner(setting, owner);
    assertThrows(CreatedRoomException.class, () -> roomManager.createRoomWithOwner(setting, owner));
  }

  /**
   * Tests createRoomWithOwner creates and adds a room.
   */
  @Test
  @DisplayName("Test createRoomWithOwner creates and adds a room")
  void testCreateRoomWithOwner() {
    Player owner = mock(Player.class);
    InitialRoomSetting setting = InitialRoomSetting.Builder.newInstance()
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
    Room room = DefaultRoom.newInstance();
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
    Room room = DefaultRoom.newInstance();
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
    Room room = DefaultRoom.newInstance();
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
    InitialRoomSetting setting = InitialRoomSetting.Builder.newInstance()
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
    InitialRoomSetting setting = InitialRoomSetting.Builder.newInstance()
        .setName("Room")
        .setMaxParticipants(4)
        .setMaxSpectators(2)
        .setActivated(true)
        .build();
    Room room1 = DefaultRoom.newInstance();
    roomManager.addRoomWithOwner(room1, setting, owner);
    Room room2 = DefaultRoom.newInstance();
    assertThrows(CreatedRoomException.class, () -> roomManager.addRoomWithOwner(room2, setting, owner));
  }

  /**
   * Tests addRoomWithOwner with non-null properties applies them to room.
   */
  @Test
  @DisplayName("Test addRoomWithOwner with non-null properties applies them to room")
  void testAddRoomWithOwnerWithProperties() {
    Player owner = mock(Player.class);
    InitialRoomSetting setting = InitialRoomSetting.Builder.newInstance()
        .setName("PropRoom")
        .setMaxParticipants(4)
        .setMaxSpectators(2)
        .setActivated(true)
        .setProperties(Map.of("key1", "val1", "key2", 42))
        .build();
    Room room = DefaultRoom.newInstance();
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
    InitialRoomSetting setting = InitialRoomSetting.Builder.newInstance()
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
   * Tests clear() default method throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("clear() default method throws UnsupportedOperationException")
  void testClearDefaultMethodThrowsUnsupportedOperation() {
    assertThrows(UnsupportedOperationException.class, roomManager::clear);
  }
}

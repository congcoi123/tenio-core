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

package com.tenio.core.entity.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.RoomState;
import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.define.result.PlayerJoinedRoomResult;
import com.tenio.core.entity.define.result.SwitchedPlayerRoleInRoomResult;
import com.tenio.core.entity.define.room.PlayerRoleInRoom;
import com.tenio.core.entity.setting.strategy.RoomCredentialValidatedStrategy;
import com.tenio.core.entity.setting.strategy.RoomPlayerSlotGeneratedStrategy;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.PlayerJoinedRoomException;
import com.tenio.core.exception.RemovedNonExistentPlayerException;
import com.tenio.core.exception.SwitchedPlayerRoleInRoomException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises default room behavior through {@code testNewInstance}, {@code testSettersAndGetters}, {@code
 * testStateTransitions} and related scenarios.
 */
@DisplayName("Unit Test Cases For DefaultRoom")
class DefaultRoomTest {

    /**
     * Creates a test instance for JUnit.
     */
    DefaultRoomTest() {
    }

  /**
   * Tests creating a new instance.
   */
  @Test
  @DisplayName("Test creating a new instance")
  void testNewInstance() {
    Room actualNewInstanceResult = new DefaultRoom();
    assertFalse(actualNewInstanceResult.isActivated());
    assertEquals(0, actualNewInstanceResult.getSnapshotSpectatorCount());
    assertEquals(RoomRemoveMode.WHEN_EMPTY, actualNewInstanceResult.getRoomRemoveMode());
    assertEquals(0, actualNewInstanceResult.getSnapshotParticipantCount());
    assertTrue(actualNewInstanceResult.getOwner().isEmpty());
    assertEquals(0, actualNewInstanceResult.getMaxSpectators());
    assertEquals(0, actualNewInstanceResult.getMaxParticipants());
  }

  /**
   * Tests room getters/setters.
   */
  @Test
  @DisplayName("Test room getters/setters")
  void testSettersAndGetters() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.configureRoomCredentialValidatedStrategy(mock(RoomCredentialValidatedStrategy.class));
    room.configurePlayerSlotGeneratedStrategy(mock(RoomPlayerSlotGeneratedStrategy.class));
    room.setName("Room1");
    room.setPassword("pass");
    room.setActivated(true);
    room.setMaxParticipants(5);
    room.setMaxSpectators(2);
    room.setCapacity(3, 4);
    room.setRoomRemoveMode(RoomRemoveMode.WHEN_EMPTY);
    room.setOwner(mock(Player.class));
    room.setState(null);
    assertEquals("Room1", room.getName());
    assertEquals("pass", room.getPassword());
    assertTrue(room.isActivated());
    assertEquals(3, room.getMaxParticipants());
    assertEquals(4, room.getMaxSpectators());
    assertEquals(7, room.getCapacity());
    assertEquals(RoomRemoveMode.WHEN_EMPTY, room.getRoomRemoveMode());
    assertTrue(room.getOwner().isPresent());
    assertNull(room.getState());
  }

  /**
   * Tests transitions of room states.
   */
  @Test
  @DisplayName("Test transitions of room states")
  void testStateTransitions() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setState(null);
    assertTrue(room.isState(null));
    RoomState stateA = new RoomState() {
    };
    RoomState stateB = new RoomState() {
    };
    room.setState(stateA);
    assertTrue(room.isState(stateA));
    assertTrue(room.transitionState(stateA, stateB));
    assertTrue(room.isState(stateB));
    assertFalse(room.transitionState(stateA, stateB));
  }

  /**
   * Tests property getters/setters.
   */
  @Test
  @DisplayName("Test property getters/setters")
  void testPropertyMap() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setProperty("key", "value");
    assertEquals("value", room.getProperty("key"));
    assertTrue(room.containsProperty("key"));
    room.removeProperty("key");
    assertFalse(room.containsProperty("key"));
    room.setProperty("a", 1);
    room.clearProperties();
    assertFalse(room.containsProperty("a"));
  }

  /**
   * Tests equals()/hashCode() methods.
   */
  @Test
  @DisplayName("Test equals()/hashCode() methods")
  void testEqualsAndHashCode() {
    DefaultRoom room1 = (DefaultRoom) new DefaultRoom();
    DefaultRoom room2 = (DefaultRoom) new DefaultRoom();
    assertNotEquals(room1, room2);
    assertNotEquals(room1.hashCode(), room2.hashCode());
  }

  /**
   * Tests toString().
   */
  @Test
  @DisplayName("Test toString()")
  void testToString() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    assertTrue(room.toString().contains("DefaultRoom{"));
  }

  /**
   * Tests owner and activation getters/setters.
   */
  @Test
  @DisplayName("Test owner and activation getters/setters")
  void testOwnerAndActivation() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    assertTrue(room.getOwner().isEmpty());
    Player player = mock(Player.class);
    room.setOwner(player);
    assertTrue(room.getOwner().isPresent());
    room.setActivated(true);
    assertTrue(room.isActivated());
    room.setActivated(false);
    assertFalse(room.isActivated());
  }

  /**
   * Tests retrieving snapshot participants and spectators lists.
   */
  @Test
  @DisplayName("Test retrieving snapshot participants and spectators lists")
  void testSnapshotParticipantAndSpectatorLists() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    assertEquals(0, room.getSnapshotParticipantsList().size());
    assertEquals(0, room.getSnapshotSpectatorsList().size());
    assertEquals(0, room.getSnapshotPlayersList().size());
  }

  /**
   * Tests public or private states.
   */
  @Test
  @DisplayName("Test public or private states")
  void testIsPublic() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.configureRoomCredentialValidatedStrategy(mock(RoomCredentialValidatedStrategy.class));
    room.setPassword(null);
    assertTrue(room.isPublic());
    room.setPassword("secret");
    assertFalse(room.isPublic());
  }

  /**
   * Tests room capacity and fullness.
   */
  @Test
  @DisplayName("Test room capacity and fullness")
  void testCapacityAndFullness() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setMaxParticipants(2);
    room.setMaxSpectators(1);
    room.setCapacity(2, 1);
    room.configurePlayerSlotGeneratedStrategy(mock(RoomPlayerSlotGeneratedStrategy.class));
    assertFalse(room.isSnapshotFull());
    assertTrue(room.isSnapshotEmpty());
    room.addPlayer(new DefaultPlayer("first"));
    room.addPlayer(new DefaultPlayer("second"));
    room.addPlayer(new DefaultPlayer("spectator"), true);
    assertTrue(room.isSnapshotFull());
  }

  /**
   * Tests add a player with invalid password into a room should throw exception.
   */
  @Test
  @DisplayName("Add a player with invalid password into a room should throw exception")
  void testExceptionOnInvalidAddPlayer() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.configureRoomCredentialValidatedStrategy(mock(RoomCredentialValidatedStrategy.class));
    room.configurePlayerSlotGeneratedStrategy(mock(RoomPlayerSlotGeneratedStrategy.class));
    Player player = mock(Player.class);
    room.setPassword("pass");
    assertThrows(Exception.class, () -> room.addPlayer(player, "wrong", false, 0));
  }

  /**
   * Tests getSnapshotPlayerCount uses room-owned membership.
   */
  @Test
  @DisplayName("Test getSnapshotPlayerCount uses room-owned membership")
  void testGetSnapshotPlayerCount() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setMaxSpectators(2);
    room.addPlayer(new DefaultPlayer("first"), true);
    room.addPlayer(new DefaultPlayer("second"), true);
    assertEquals(2, room.getSnapshotPlayerCount());
  }

  /**
   * Tests containsPlayerIdentity uses room-owned membership.
   */
  @Test
  @DisplayName("Test containsPlayerIdentity uses room-owned membership")
  void testContainsPlayerIdentity() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setMaxSpectators(1);
    room.addPlayer(new DefaultPlayer("alice"), true);
    assertTrue(room.containsPlayerIdentity("alice"));
    assertFalse(room.containsPlayerIdentity("unknown"));
  }

  /**
   * Tests getPlayerByIdentity uses room-owned membership.
   */
  @Test
  @DisplayName("Test getPlayerByIdentity uses room-owned membership")
  void testGetPlayerByIdentity() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setMaxSpectators(1);
    Player player = new DefaultPlayer("alice");
    room.addPlayer(player, true);
    assertSame(player, room.getPlayerByIdentity("alice").orElseThrow());
    assertFalse(room.getPlayerByIdentity("nobody").isPresent());
  }

  /**
   * Tests computePlayers uses room-owned membership.
   */
  @Test
  @DisplayName("Test computePlayers uses room-owned membership")
  void testComputePlayers() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    room.setMaxSpectators(2);
    Player first = new DefaultPlayer("first");
    room.addPlayer(first, true);
    room.computePlayers(iterator -> {
      room.addPlayer(new DefaultPlayer("second"), true);
      assertSame(first, iterator.next());
      iterator.remove();
      assertFalse(iterator.hasNext());
      assertTrue(room.containsPlayerIdentity(first.getIdentity()));
    });
    assertEquals(2, room.getSnapshotPlayerCount());
  }

  /**
   * Tests addPlayer as participant with empty room succeeds.
   */
  @Test
  @DisplayName("Test addPlayer as participant with empty room succeeds")
  void testAddPlayerAsParticipantSuccess() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Player player = mock(Player.class);
    room.addPlayer(player, null, false, 0);
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
    assertSame(player, room.getSnapshotPlayersList().getFirst());
  }

  /**
   * Tests addPlayer as spectator with empty room succeeds.
   */
  @Test
  @DisplayName("Test addPlayer as spectator with empty room succeeds")
  void testAddPlayerAsSpectatorSuccess() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxSpectators(2);
    Player player = mock(Player.class);
    room.addPlayer(player, null, true, 0);
    verify(player).setRoleInRoom(PlayerRoleInRoom.SPECTATOR);
    verify(player).setPlayerSlotInCurrentRoom(-1);
  }

  /**
   * Tests addPlayer throws when room is full for participants.
   */
  @Test
  @DisplayName("Test addPlayer throws when room is full for participants")
  void testAddPlayerThrowsWhenRoomFullForParticipants() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(0);
    Player player = mock(Player.class);
    PlayerJoinedRoomException ex = assertThrows(PlayerJoinedRoomException.class,
        () -> room.addPlayer(player, null, false, 0));
    assertEquals(PlayerJoinedRoomResult.ROOM_IS_FULL, ex.getResult());
  }

  /**
   * Tests removePlayer removes player and clears slot.
   */
  @Test
  @DisplayName("Test removePlayer removes player and clears slot")
  void testRemovePlayer() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("alice");
    room.setMaxParticipants(2);
    room.addPlayer(player, null, false, 1);
    when(player.getPlayerSlotInCurrentRoom()).thenReturn(1);
    when(player.getRoleInRoom()).thenReturn(PlayerRoleInRoom.PARTICIPANT);
    room.removePlayer(player);
    verify(slotStrategy).freeSlotWhenPlayerLeft(1);
    assertFalse(room.containsPlayerIdentity("alice"));
    verify(player).setCurrentRoom(null);
  }

  /**
   * Tests switchParticipantToSpectator throws when player not in room.
   */
  @Test
  @DisplayName("Test switchParticipantToSpectator throws when player not in room")
  void testSwitchParticipantToSpectatorPlayerNotInRoom() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("alice");
    SwitchedPlayerRoleInRoomException ex = assertThrows(SwitchedPlayerRoleInRoomException.class,
        () -> room.switchParticipantToSpectator(player));
    assertEquals(SwitchedPlayerRoleInRoomResult.PLAYER_NOT_IN_ROOM, ex.getResult());
  }

  /**
   * Tests switchParticipantToSpectator succeeds when slots available.
   */
  @Test
  @DisplayName("Test switchParticipantToSpectator succeeds when slots available")
  void testSwitchParticipantToSpectatorSuccess() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxSpectators(2);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("alice");
    room.setMaxParticipants(1);
    room.addPlayer(player, null, false, 1);
    when(player.getPlayerSlotInCurrentRoom()).thenReturn(1);
    room.switchParticipantToSpectator(player);
    verify(player).setRoleInRoom(PlayerRoleInRoom.SPECTATOR);
    verify(slotStrategy).freeSlotWhenPlayerLeft(1);
  }

  /**
   * Tests switchSpectatorToParticipant throws when player not in room.
   */
  @Test
  @DisplayName("Test switchSpectatorToParticipant throws when player not in room")
  void testSwitchSpectatorToParticipantPlayerNotInRoom() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("bob");
    SwitchedPlayerRoleInRoomException ex = assertThrows(SwitchedPlayerRoleInRoomException.class,
        () -> room.switchSpectatorToParticipant(player, 0));
    assertEquals(SwitchedPlayerRoleInRoomResult.PLAYER_NOT_IN_ROOM, ex.getResult());
  }

  /**
   * Tests switchSpectatorToParticipant succeeds with auto slot.
   */
  @Test
  @DisplayName("Test switchSpectatorToParticipant succeeds with auto slot")
  void testSwitchSpectatorToParticipantSuccessWithAutoSlot() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    when(slotStrategy.getFreePlayerSlotInRoom()).thenReturn(2);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("bob");
    room.setMaxSpectators(1);
    room.addPlayer(player, true);
    room.switchSpectatorToParticipant(player, 0);
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
    verify(player).setPlayerSlotInCurrentRoom(2);
  }

  /**
   * Tests addPlayer(player) default method delegates to addPlayer(player, false).
   */
  @Test
  @DisplayName("Test addPlayer(player) default method delegates to addPlayer(player, false)")
  void testAddPlayerDefaultMethodDelegatesToTwoArg() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Player player = mock(Player.class);
    room.addPlayer(player); // calls addPlayer(player, false) → addPlayer(player, false, 0) → addPlayer(player, null, false, 0)
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
  }

  /**
   * Tests addPlayer(player, asSpectator) default method delegates to addPlayer with slot.
   */
  @Test
  @DisplayName("Test addPlayer(player, asSpectator) default method delegates to addPlayer with slot")
  void testAddPlayerTwoArgDefaultMethod() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Player player = mock(Player.class);
    room.addPlayer(player, false); // calls addPlayer(player, false, DEFAULT_SLOT)
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
  }

  /**
   * Tests addPlayer(player, asSpectator, targetSlot) default method.
   */
  @Test
  @DisplayName("Test addPlayer(player, asSpectator, targetSlot) default method")
  void testAddPlayerThreeArgDefaultMethod() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Player player = mock(Player.class);
    room.addPlayer(player, false, 0); // calls addPlayer(player, null, false, 0)
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
  }

  /**
   * Tests switchSpectatorToParticipant(player) default method.
   */
  @Test
  @DisplayName("Test switchSpectatorToParticipant(player) default method")
  void testSwitchSpectatorToParticipantDefaultMethod() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    when(slotStrategy.getFreePlayerSlotInRoom()).thenReturn(1);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("carol");
    room.setMaxSpectators(1);
    room.addPlayer(player, true);
    room.switchSpectatorToParticipant(player); // calls switchSpectatorToParticipant(player, DEFAULT_SLOT=0)
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
  }

  /**
   * Tests clear() default method throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("Test clear() default method throws UnsupportedOperationException")
  void testClearDefaultMethodThrows() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    assertThrows(UnsupportedOperationException.class, room::clear);
  }

  /**
   * Tests removePlayer clears owner when removed player is the room owner.
   */
  @Test
  @DisplayName("Test removePlayer clears owner when removed player is the room owner")
  void testRemovePlayerClearsOwnerWhenOwner() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    Player owner = mock(Player.class);
    when(owner.getIdentity()).thenReturn("owner");
    room.setMaxSpectators(1);
    room.addPlayer(owner, true);
    room.setOwner(owner);
    room.removePlayer(owner);
    assertTrue(room.getOwner().isEmpty());
  }

  /**
   * Tests switchParticipantToSpectator throws when spectators full.
   */
  @Test
  @DisplayName("Test switchParticipantToSpectator throws when spectators full")
  void testSwitchParticipantToSpectatorThrowsWhenSpectatorsFull() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxSpectators(0);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("alice");
    room.setMaxParticipants(1);
    room.addPlayer(player);
    SwitchedPlayerRoleInRoomException ex = assertThrows(SwitchedPlayerRoleInRoomException.class,
        () -> room.switchParticipantToSpectator(player));
    assertEquals(SwitchedPlayerRoleInRoomResult.TARGET_ROLE_FULL, ex.getResult());
  }

  /**
   * Tests switchSpectatorToParticipant throws when participants full.
   */
  @Test
  @DisplayName("Test switchSpectatorToParticipant throws when participants full")
  void testSwitchSpectatorToParticipantThrowsWhenParticipantsFull() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(0);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("bob");
    room.setMaxSpectators(1);
    room.addPlayer(player, true);
    SwitchedPlayerRoleInRoomException ex = assertThrows(SwitchedPlayerRoleInRoomException.class,
        () -> room.switchSpectatorToParticipant(player, 0));
    assertEquals(SwitchedPlayerRoleInRoomResult.TARGET_ROLE_FULL,
        ex.getResult());
  }

  /**
   * Tests addPlayer with specific valid slot succeeds.
   */
  @Test
  @DisplayName("Test addPlayer with specific valid slot succeeds")
  void testAddPlayerWithSpecificSlotSuccess() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Player player = mock(Player.class);
    room.addPlayer(player, null, false, 2);
    verify(slotStrategy).tryTakeSlot(2);
    verify(player).setPlayerSlotInCurrentRoom(2);
  }

  /**
   * Tests addPlayer with specific slot that is unavailable throws.
   */
  @Test
  @DisplayName("Test addPlayer with specific slot that is unavailable throws")
  void testAddPlayerWithUnavailableSlotThrows() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Mockito.doThrow(new IllegalArgumentException("slot taken"))
        .when(slotStrategy).tryTakeSlot(3);
    Player player = mock(Player.class);
    PlayerJoinedRoomException ex = assertThrows(PlayerJoinedRoomException.class,
        () -> room.addPlayer(player, null, false, 3));
    assertEquals(PlayerJoinedRoomResult.SLOT_UNAVAILABLE_IN_ROOM, ex.getResult());
  }

  /**
   * Tests switchSpectatorToParticipant with specific valid slot succeeds.
   */
  @Test
  @DisplayName("Test switchSpectatorToParticipant with specific valid slot succeeds")
  void testSwitchSpectatorToParticipantWithSpecificSlotSuccess() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("carol");
    room.setMaxSpectators(1);
    room.addPlayer(player, true);
    room.switchSpectatorToParticipant(player, 2);
    verify(slotStrategy).tryTakeSlot(2);
    verify(player).setPlayerSlotInCurrentRoom(2);
    verify(player).setRoleInRoom(PlayerRoleInRoom.PARTICIPANT);
  }

  /**
   * Tests switchSpectatorToParticipant with unavailable specific slot throws.
   */
  @Test
  @DisplayName("Test switchSpectatorToParticipant with unavailable specific slot throws")
  void testSwitchSpectatorToParticipantWithUnavailableSlotThrows() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    Mockito.doThrow(new IllegalArgumentException("slot taken"))
        .when(slotStrategy).tryTakeSlot(5);
    Player player = mock(Player.class);
    when(player.getIdentity()).thenReturn("dave");
    room.setMaxSpectators(1);
    room.addPlayer(player, true);
    SwitchedPlayerRoleInRoomException ex = assertThrows(SwitchedPlayerRoleInRoomException.class,
        () -> room.switchSpectatorToParticipant(player, 5));
    assertEquals(SwitchedPlayerRoleInRoomResult.TARGET_SLOT_UNAVAILABLE, ex.getResult());
  }

  /**
   * Tests classifyPlayersByRoles filters participants and spectators from non-empty list.
   */
  @Test
  @DisplayName("classifyPlayersByRoles filters participants and spectators from non-empty list")
  void testClassifyPlayersByRolesWithNonEmptyList() {
    DefaultRoom room = (DefaultRoom) new DefaultRoom();
    RoomPlayerSlotGeneratedStrategy slotStrategy = mock(RoomPlayerSlotGeneratedStrategy.class);
    RoomCredentialValidatedStrategy credStrategy = mock(RoomCredentialValidatedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slotStrategy);
    room.configureRoomCredentialValidatedStrategy(credStrategy);
    room.setMaxParticipants(4);
    room.setMaxSpectators(2);

    Player participant = new DefaultPlayer("participant");
    Player spectator = new DefaultPlayer("spectator");
    room.addPlayer(participant);
    var firstSnapshot = room.getSnapshotPlayersList();
    room.addPlayer(spectator, true);
    assertEquals(List.of(participant), firstSnapshot);
    assertEquals(List.of(participant), room.getSnapshotParticipantsList());
    assertEquals(List.of(spectator), room.getSnapshotSpectatorsList());
    assertEquals(2, room.getSnapshotPlayerCount());
    assertThrows(UnsupportedOperationException.class, firstSnapshot::clear);
  }
  /** Repeated role switches leave slot reservations and spectator metadata unchanged. */
  @Test
  void repeatedRoleSwitchDoesNotReserveAnotherSlot() {
    var room = new DefaultRoom();
    room.setCapacity(3, 3);
    var slots = mock(RoomPlayerSlotGeneratedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slots);
    var player = new DefaultPlayer("role-switch");
    room.addPlayer(player, true);

    room.switchSpectatorToParticipant(player, 1);
    room.switchSpectatorToParticipant(player, 2);
    assertEquals(1, player.getPlayerSlotInCurrentRoom());
    verify(slots, Mockito.never()).tryTakeSlot(2);

    room.switchParticipantToSpectator(player);
    room.switchParticipantToSpectator(player);
    verify(slots).freeSlotWhenPlayerLeft(1);
    assertEquals(Room.NIL_SLOT, player.getPlayerSlotInCurrentRoom());
    assertEquals(List.of(player), room.getSnapshotSpectatorsList());
  }

  /**
   * Rejects duplicate and stale Player instances before changing slots or room references.
   */
  @Test
  void duplicateAndStalePlayersCannotChangeMembership() {
    var room = new DefaultRoom();
    room.setCapacity(2, 2);
    var slots = mock(RoomPlayerSlotGeneratedStrategy.class);
    room.configurePlayerSlotGeneratedStrategy(slots);
    Player member = new DefaultPlayer("alice");
    Player stale = new DefaultPlayer("alice");
    room.addPlayer(member, false, 1);

    assertThrows(AddedDuplicatedPlayerException.class, () -> room.addPlayer(member, true));
    assertThrows(AddedDuplicatedPlayerException.class, () -> room.addPlayer(stale, true));
    assertThrows(RemovedNonExistentPlayerException.class, () -> room.removePlayer(stale));
    assertThrows(SwitchedPlayerRoleInRoomException.class, () -> room.switchParticipantToSpectator(stale));

    assertSame(member, room.getPlayerByIdentity("alice").orElseThrow());
    assertSame(room, member.getCurrentRoom().orElseThrow());
    assertEquals(1, member.getPlayerSlotInCurrentRoom());
    assertEquals(List.of(member), room.getSnapshotParticipantsList());
    assertTrue(room.getSnapshotSpectatorsList().isEmpty());
    assertTrue(stale.getCurrentRoom().isEmpty());
    verify(slots, Mockito.never()).freeSlotWhenPlayerLeft(Mockito.anyInt());
  }
}

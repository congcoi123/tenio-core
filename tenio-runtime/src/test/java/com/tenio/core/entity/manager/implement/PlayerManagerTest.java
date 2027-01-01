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

import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.RemovedNonExistentPlayerException;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/**
 * Exercises player manager impl behavior through {@code testNewInstance}, {@code
 * testGetSnapshotPlayerCountInitiallyZero}, {@code testAddPlayerIncreasesCount} and related scenarios.
 */
@DisplayName("Unit Test Cases For PlayerManager")
class PlayerManagerTest {

  /**
   * Latch wait seconds for this fixture.
   */
  private static final int LATCH_WAIT_SECONDS = 5;

  /**
   * Future wait seconds for this fixture.
   */
  private static final int FUTURE_WAIT_SECONDS = 6;

    /**
     * Creates a test instance for JUnit.
     */
    PlayerManagerTest() {
    }

  private PlayerManager playerManager;

  /**
   * Two simultaneous approvals cannot both claim the last registration.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void finalPlayerSlotIsAtomicAndReusable() throws Exception {
    assertThrows(IllegalArgumentException.class, () -> playerManager.configurePlayerCapacity(0));
    playerManager.configurePlayerCapacity(1);
    var barrier = new CyclicBarrier(2);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Callable<Boolean> attempt = () -> {
        barrier.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
        try {
          playerManager.createPlayer(Thread.currentThread().getName() + Thread.currentThread().threadId());
          return true;
        } catch (IllegalStateException full) {
          assertEquals("Player capacity exhausted", full.getMessage());
          return false;
        }
      };
      var first = executor.submit(attempt);
      var second = executor.submit(attempt);
      assertNotEquals(first.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS), second.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
    }
    assertEquals(1, playerManager.getSnapshotPlayerCount());
    playerManager.removePlayerByIdentity(playerManager.getPlayersList().getFirst().getIdentity());
    playerManager.createPlayer("reused");
    assertEquals(1, playerManager.getPlayerCount());
  }

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    playerManager = new PlayerManager(new EventManager());
  }

  /**
   * Tests newInstance creates non-null manager.
   */
  @Test
  @DisplayName("Test newInstance creates non-null manager")
  void testNewInstance() {
    assertNotNull(new PlayerManager(new EventManager()));
  }

  /**
   * Tests getSnapshotPlayerCount is zero for fresh manager.
   */
  @Test
  @DisplayName("Test getSnapshotPlayerCount is zero for fresh manager")
  void testGetSnapshotPlayerCountInitiallyZero() {
    assertEquals(0, playerManager.getSnapshotPlayerCount());
  }

  /**
   * Tests addPlayer increases player count.
   */
  @Test
  @DisplayName("Test addPlayer increases player count")
  void testAddPlayerIncreasesCount() {
    Player player = new DefaultPlayer("alice");
    playerManager.addPlayer(player);
    assertEquals(1, playerManager.getSnapshotPlayerCount());
  }

  /**
   * Tests addPlayer with null throws NullPointerException.
   */
  @Test
  @DisplayName("Test addPlayer with null throws NullPointerException")
  void testAddPlayerNullThrows() {
    assertThrows(NullPointerException.class, () -> playerManager.addPlayer(null));
  }

  /**
   * Tests addPlayer duplicate throws AddedDuplicatedPlayerException.
   */
  @Test
  @DisplayName("Test addPlayer duplicate throws AddedDuplicatedPlayerException")
  void testAddPlayerDuplicateThrows() {
    Player player = new DefaultPlayer("bob");
    playerManager.addPlayer(player);
    assertThrows(AddedDuplicatedPlayerException.class, () -> playerManager.addPlayer(player));
  }

  /**
   * Tests createPlayer creates and adds player.
   */
  @Test
  @DisplayName("Test createPlayer creates and adds player")
  void testCreatePlayer() {
    Player player = playerManager.createPlayer("charlie");
    assertNotNull(player);
    assertEquals("charlie", player.getIdentity());
    assertEquals(1, playerManager.getSnapshotPlayerCount());
  }

  /**
   * Tests createPlayerWithConnection with null connection throws NullPointerException.
   */
  @Test
  @DisplayName("Test createPlayerWithConnection with null connection throws NullPointerException")
  void testCreatePlayerWithConnectionNullThrows() {
    assertThrows(NullPointerException.class,
        () -> playerManager.createPlayerWithConnection("dave", null));
  }

  /**
   * Tests createPlayerWithConnection binds an active fresh connection after registering player.
   */
  @Test
  @DisplayName("Test createPlayerWithConnection binds an active fresh connection after registering player")
  void testCreatePlayerWithConnection() {
    ReliableConnection connection = mock(ManagedConnection.class);
    when(ManagedConnection.require(connection).associatePlayer(ArgumentMatchers.any(Player.class))).thenReturn(true);

    Player player = playerManager.createPlayerWithConnection("dave", connection);

    assertEquals(player, playerManager.getPlayerByIdentity("dave"));
    verify(ManagedConnection.require(connection)).associatePlayer(player);
  }

  /**
   * Tests getPlayerByIdentity returns existing player.
   */
  @Test
  @DisplayName("Test getPlayerByIdentity returns existing player")
  void testGetPlayerByIdentityFound() {
    Player player = new DefaultPlayer("eve");
    playerManager.addPlayer(player);
    assertEquals(player, playerManager.getPlayerByIdentity("eve"));
  }

  /**
   * Tests getPlayerByIdentity returns null for non-existent player.
   */
  @Test
  @DisplayName("Test getPlayerByIdentity returns null for non-existent player")
  void testGetPlayerByIdentityNotFound() {
    assertNull(playerManager.getPlayerByIdentity("nobody"));
  }

  /**
   * Tests containsPlayerIdentity returns true when player exists.
   */
  @Test
  @DisplayName("Test containsPlayerIdentity returns true when player exists")
  void testContainsPlayerIdentityTrue() {
    Player player = new DefaultPlayer("frank");
    playerManager.addPlayer(player);
    assertTrue(playerManager.containsPlayerIdentity("frank"));
  }

  /**
   * Tests containsPlayerIdentity returns false when player does not exist.
   */
  @Test
  @DisplayName("Test containsPlayerIdentity returns false when player does not exist")
  void testContainsPlayerIdentityFalse() {
    assertFalse(playerManager.containsPlayerIdentity("ghost"));
  }

  /**
   * Tests getSnapshotPlayersList returns all added players.
   */
  @Test
  @DisplayName("Test getSnapshotPlayersList returns all added players")
  void testGetSnapshotPlayersList() {
    Player p1 = new DefaultPlayer("grace");
    Player p2 = new DefaultPlayer("henry");
    playerManager.addPlayer(p1);
    playerManager.addPlayer(p2);
    List<Player> list = playerManager.getSnapshotPlayersList();
    assertEquals(2, list.size());
  }

  /**
   * Tests computePlayers iterates all players.
   */
  @Test
  @DisplayName("Test computePlayers iterates all players")
  void testComputePlayers() {
    Player player = new DefaultPlayer("iris");
    playerManager.addPlayer(player);
    AtomicInteger count = new AtomicInteger(0);
    playerManager.computePlayers(iterator -> {
      while (iterator.hasNext()) {
        iterator.next();
        count.incrementAndGet();
      }
    });
    assertEquals(1, count.get());
  }

  /**
   * Tests computePlayers allows the callback to remove a player.
   */
  @Test
  @DisplayName("computePlayers allows the callback to remove a player")
  void testComputePlayersAllowsCallbackMutation() {
    Player player = new DefaultPlayer("snapshot-player");
    playerManager.addPlayer(player);

    playerManager.computePlayers(iterator -> {
      while (iterator.hasNext()) {
        playerManager.removePlayerByIdentity(iterator.next().getIdentity());
      }
    });

    assertEquals(0, playerManager.getSnapshotPlayerCount());
  }

  /**
   * Tests removePlayerByIdentity decreases player count.
   */
  @Test
  @DisplayName("Test removePlayerByIdentity decreases player count")
  void testRemovePlayerByIdentityDecreasesCount() {
    Player player = new DefaultPlayer("jack");
    playerManager.addPlayer(player);
    assertEquals(1, playerManager.getSnapshotPlayerCount());
    playerManager.removePlayerByIdentity("jack");
    assertEquals(0, playerManager.getSnapshotPlayerCount());
  }

  /**
   * Tests removePlayerByIdentity for non-existent player throws.
   */
  @Test
  @DisplayName("Test removePlayerByIdentity for non-existent player throws")
  void testRemovePlayerByIdentityNonExistentThrows() {
    assertThrows(RemovedNonExistentPlayerException.class,
        () -> playerManager.removePlayerByIdentity("unknown"));
  }

  /**
   * Tests clear removes all players.
   */
  @Test
  @DisplayName("Test clear removes all players")
  void testClearRemovesAllPlayers() {
    playerManager.addPlayer(new DefaultPlayer("kate"));
    playerManager.addPlayer(new DefaultPlayer("leo"));
    assertEquals(2, playerManager.getSnapshotPlayerCount());
    playerManager.clear();
    assertEquals(0, playerManager.getSnapshotPlayerCount());
    assertTrue(playerManager.getSnapshotPlayersList().isEmpty());
  }

  /**
   * Tests configureMaxIdleTimeInSeconds does not throw.
   */
  @Test
  @DisplayName("Test configureMaxIdleTimeInSeconds does not throw")
  void testConfigureMaxIdleTimeInSeconds() {
    playerManager.configureMaxIdleTimeInSeconds(30);
    // no exception expected
  }

  /**
   * Tests a room join and leave preserve the detached Player lifecycle.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Room membership does not alter a detached Player")
  void testRoomMembershipKeepsReconnectGracePeriod() throws Exception {
    playerManager.configureMaxIdleTimeInSeconds(1);
    Player player = new DefaultPlayer("reconnecting", mock(ManagedConnection.class));
    playerManager.addPlayer(player);

    PlayerOwnership.require(player).setConnection(null);
    player.setActivated(false);
    player.setLoggedIn(false);
    long lastLogin = player.getLastLoggedInTime();
    var room = new DefaultRoom();
    room.setMaxSpectators(1);
    room.addPlayer(player, true);
    assertSame(player, room.getPlayerByIdentity(player.getIdentity()).orElseThrow());
    assertFalse(player.isActivated());
    assertFalse(player.isLoggedIn());
    assertEquals(lastLogin, player.getLastLoggedInTime());
    assertTrue(player.getConnection().isEmpty());
    room.removePlayer(player);
    assertSame(player, playerManager.getPlayerByIdentity(player.getIdentity()));
    Field field = DefaultPlayer.class.getDeclaredField("disconnectedTime");
    field.setAccessible(true);
    field.set(player, System.currentTimeMillis() - 2000L);

    assertTrue(player.isReconnectGracePeriodExpired());
  }

  /**
   * Tests addPlayer activates and logs in the player.
   */
  @Test
  @DisplayName("Test addPlayer activates and logs in the player")
  void testAddPlayerSetsActivatedAndLoggedIn() {
    Player player = new DefaultPlayer("mia");
    playerManager.addPlayer(player);
    assertTrue(player.isActivated());
    assertTrue(player.isLoggedIn());
  }

  /**
   * Tests getSnapshotPlayersList is empty initially.
   */
  @Test
  @DisplayName("Test getSnapshotPlayersList is empty initially")
  void testGetSnapshotPlayersListInitiallyEmpty() {
    assertTrue(playerManager.getSnapshotPlayersList().isEmpty());
  }

  /**
   * A cleanup for a retired registration cannot remove a newer player with the same identity.
   */
  @Test
  void staleRegistrationCannotRemoveReplacement() {
    Player first = playerManager.createPlayer("same-identity");
    assertTrue(playerManager.removePlayerIfCurrent(first));
    Player replacement = playerManager.createPlayer("same-identity");
    assertFalse(playerManager.removePlayerIfCurrent(first));
    assertSame(replacement, playerManager.getPlayerByIdentity("same-identity"));
    assertEquals(1, playerManager.getSnapshotPlayerCount());
  }

  /** Verifies that deferred cleanup reserves the retired instance, not its logical identity. */
  @Test
  void retirementReservesOnlyTheRetiredInstance() {
    Player retired = playerManager.createPlayer("retiring-identity");
    assertTrue(playerManager.beginRetirement(retired));
    assertThrows(AddedDuplicatedPlayerException.class, () -> playerManager.addPlayer(retired));
    Player replacement = playerManager.createPlayer("retiring-identity");

    playerManager.finishRetirement(retired);

    assertSame(replacement, playerManager.getPlayerByIdentity("retiring-identity"));
    assertTrue(playerManager.removePlayerIfCurrent(replacement));
    playerManager.addPlayer(retired);
    assertSame(retired, playerManager.getPlayerByIdentity("retiring-identity"));
  }

}

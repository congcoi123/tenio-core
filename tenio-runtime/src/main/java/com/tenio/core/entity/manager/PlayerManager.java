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

package com.tenio.core.entity.manager;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.internal.PlayerLifecycleGuard;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import com.tenio.core.exception.RemovedNonExistentPlayerException;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.scheduler.task.AutoDisconnectPlayerTask;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Manages the lifecycle and operations of players in the game server.
 * This class provides comprehensive player management capabilities including
 * player creation, removal, and state tracking.
 *
 * <p>Key features:
 * <ul>
 *   <li>Player lifecycle management (creation, removal, cleanup)</li>
 *   <li>Player state tracking (idle time, activity monitoring)</li>
 *   <li>Thread-safe player operations</li>
 *   <li>Player identity management</li>
 *   <li>Player property management</li>
 *   <li>Player event handling</li>
 * </ul>
 *
 * <p>Thread safety: This class is thread-safe
 * as it handles concurrent player operations. The class provides atomic
 * operations for player management and state changes.
 *
 * <p>Note: This class is designed to work in conjunction with the
 * {@link AutoDisconnectPlayerTask} for automatic player cleanup based on
 * idle time and activity status.
 *
 * @see Player
 * @see AutoDisconnectPlayerTask
 * @see RemovedNonExistentPlayerException
 * @since 0.5.0
 */
public final class PlayerManager extends AbstractManager {

  private final Map<String, Player> players;
  private final Object playersLock;
  /** Exact instances undergoing unlocked retirement notifications and cleanup. */
  private final Set<Player> retiringPlayers;
  private volatile List<Player> snapshotPlayersList;
  private volatile int snapshotPlayerCount;
  private volatile int maxIdleTimeInSecond;
  private int playerCapacity;

  /**
   * Bounds registration under the same lock as Player publication. Includes attached Players,
   * detached retained Players and connectionless bots. Only removing a registered Player
   * releases capacity; replacing or detaching its ReliableConnection does not. This is separate from
   * per-IP connection limits and live admission-task capacity.
   *
   * @param maximum positive registration limit
   * @throws IllegalArgumentException if the limit is nonpositive
   * @since 2.0.0
   */
  public void configurePlayerCapacity(int maximum) {
    if (maximum < 1) {
      throw new IllegalArgumentException("Positive player capacity required");
    }
    synchronized (playersLock) {
      playerCapacity = maximum;
    }
  }

  /**
   * Creates the player manager.
   *
   * @param eventManager the instance of {@link EventManager}
   */
  public PlayerManager(EventManager eventManager) {
    super(eventManager);
    this.retiringPlayers = Collections.newSetFromMap(new IdentityHashMap<>());
    this.playerCapacity = Integer.MAX_VALUE;
    players = new HashMap<>();
    playersLock = new Object();
    snapshotPlayersList = new ArrayList<>();
  }


  /**
   * Adds a new player in to the management list.
   *
   * @param player a created {@link Player}
   * @throws AddedDuplicatedPlayerException when a same player is already available in the
   *                                        management list, but it is mentioned again
   */
  public void addPlayer(Player player) {
    if (player == null) {
      throw new NullPointerException("Unable to process an unavailable player");
    }

    try (var ignored = PlayerLifecycleGuard.acquire(player.getIdentity())) {
      synchronized (playersLock) {
        if (players.containsKey(player.getIdentity()) || retiringPlayers.contains(player)) {
          throw new AddedDuplicatedPlayerException(player);
        }
        if (players.size() >= playerCapacity) {
          throw new IllegalStateException("Player capacity exhausted");
        }
        configureInitialPlayer(player);
        players.put(player.getIdentity(), player);
        snapshotPlayersList = players.values().stream().toList();
        snapshotPlayerCount = players.size();
      }
    }
  }

  /**
   * Creates a new player without connection and adds it in to the management list.
   *
   * @param playerName a unique player's name ({@link String} value) on the server
   * @return a new instance of {@link Player}
   * @throws AddedDuplicatedPlayerException when a same player is already available in the
   *                                        management list, but it is mentioned again
   */
  public Player createPlayer(String playerName) {
    Player player = new DefaultPlayer(playerName);
    addPlayer(player);
    return player;
  }

  /**
   * Creates a new player with connection and adds it in to the management list.
   *
   * @param playerName a unique player's name ({@link String} value) on the server
   * @param connection    a {@link ReliableConnection} associated with the player
   * @return a new instance of {@link Player}
   * @throws AddedDuplicatedPlayerException when a same player is already available in the
   *                                        management list, but it is mentioned again
   * @throws NullPointerException           when the attaching connection could not be found
   */
  public Player createPlayerWithConnection(String playerName, ReliableConnection connection) {
    if (connection == null) {
      throw new NullPointerException("Unable to assign a null connection to the player");
    }

    // Register the player before publishing the connection association. The close handler can then
    // always find the player after it observes DONE.
    try (var ignored = PlayerLifecycleGuard.acquire(playerName)) {
      Player player = new DefaultPlayer(playerName);
      addPlayer(player);
      if (!associateConnection(player, connection)) {
        removePlayerIfCurrent(player);
        throw new IllegalStateException("Unable to associate a closing connection with player: "
            + playerName);
      }
      return player;
    }
  }

  /**
   * Retrieves a player by their unique identity.
   * This method provides thread-safe access to player instances.
   *
   * @param playerIdentity the unique identifier of the player
   * @return the {@link Player} instance if found, otherwise returns {@code null}
   */
  public Player getPlayerByIdentity(String playerIdentity) {
    synchronized (playersLock) {
      return players.get(playerIdentity);
    }
  }

  /**
   * Ensures the calculation on the player list is thread-safe.
   *
   * @param onComputed a {@link Consumer} to handle the logic
   * @since 0.6.6
   */
  public void computePlayers(Consumer<Iterator<Player>> onComputed) {
    List<Player> playersSnapshot;
    synchronized (playersLock) {
      playersSnapshot = new ArrayList<>(players.values());
    }
    onComputed.accept(playersSnapshot.iterator());
  }

  /**
   * Retrieves a snapshot of the read-only player management list.
   * This is expected to provide the most recent update of the player list.
   * This method should be used to prevent the "escape references" issue
   * and provides thread-safe access to the player collection.
   *
   * @return the recent update of the list of all {@link Player}s in the management list
   * @see List
   * @since 0.7.3
   */
  public List<Player> getSnapshotPlayersList() {
    return snapshotPlayersList;
  }

  /**
   * Retrieves the read-only player management list.
   * This method is costly, use it with caution.
   * This method should be used to prevent the "escape references" issue
   * and provides thread-safe access to the player collection.
   *
   * @return the list of all {@link Player}s in the management list
   * @see List
   * @since 0.7.3
   */
  public List<Player> getPlayersList() {
    synchronized (playersLock) {
      snapshotPlayersList = players.values().stream().toList();
      return getSnapshotPlayersList();
    }
  }

  /**
   * Removes a player from the management list.
   * This operation is atomic and thread-safe.
   *
   * @param playerIdentity the player's unique identifier
   * @throws RemovedNonExistentPlayerException when the player is not present in the
   *                                           management list
   */
  public void removePlayerByIdentity(String playerIdentity) {
    try (var ignored = PlayerLifecycleGuard.acquire(playerIdentity)) {
      synchronized (playersLock) {
        if (!players.containsKey(playerIdentity)) {
          throw new RemovedNonExistentPlayerException(playerIdentity);
        }
        players.remove(playerIdentity);
        snapshotPlayersList = players.values().stream().toList();
        snapshotPlayerCount = players.size();
      }
    }
  }

  /**
   * Removes only the exact registered player instance, never a later player with the same identity.
   *
   * @param expected the player being retired
   * @return whether that exact registration was removed
   * @since 2.0.0
   */
  public boolean removePlayerIfCurrent(Player expected) {
    try (var ignored = PlayerLifecycleGuard.acquire(expected.getIdentity())) {
      synchronized (playersLock) {
        if (players.get(expected.getIdentity()) != expected) {
          return false;
        }
        players.remove(expected.getIdentity());
        snapshotPlayersList = players.values().stream().toList();
        snapshotPlayerCount = players.size();
        return true;
      }
    }
  }

  /**
   * Unpublishes the current Player and reserves the retired instance until cleanup ends.
   * Call under the identity guard after retiring the logical ownership.
   *
   * @param expected exact registration that owns the retirement
   * @return whether the registration was removed
   */
  public boolean beginRetirement(Player expected) {
    try (var ignored = PlayerLifecycleGuard.acquire(expected.getIdentity())) {
      synchronized (playersLock) {
        if (players.get(expected.getIdentity()) != expected) {
          return false;
        }
        retiringPlayers.add(expected);
        players.remove(expected.getIdentity());
        snapshotPlayersList = players.values().stream().toList();
        snapshotPlayerCount = players.size();
        return true;
      }
    }
  }

  /**
   * Allows the retired instance to be registered again after its notifications and cleanup.
   *
   * @param retired exact instance that completed retirement
   */
  public void finishRetirement(Player retired) {
    synchronized (playersLock) {
      retiringPlayers.remove(retired);
    }
  }

  /**
   * Determines whether the management list contains a player by checking their identity.
   * This operation is thread-safe.
   *
   * @param playerIdentity the player's unique identifier
   * @return {@code true} if the player is available, otherwise returns {@code false}
   */
  public boolean containsPlayerIdentity(String playerIdentity) {
    synchronized (playersLock) {
      return players.containsKey(playerIdentity);
    }
  }

  /**
   * Retrieves the snapshot of the number of players in the management list.
   * This is expected to provide the most recent update of the player count.
   * This operation is thread-safe and provides an atomic count.
   *
   * @return the most recent update of the number of players in the list
   * @since 0.7.3
   */
  public int getSnapshotPlayerCount() {
    return snapshotPlayerCount;
  }

  /**
   * Retrieves the current number of players in the management list.
   * This method is costly, use it with caution.
   * This operation is thread-safe and provides an atomic count.
   *
   * @return the current number of players in the list
   * @since 0.7.3
   */
  public int getPlayerCount() {
    synchronized (playersLock) {
      snapshotPlayerCount = players.size();
      return getSnapshotPlayerCount();
    }
  }

  /**
   * Sets the reconnect grace period in seconds for disconnected retained players.
   *
   * @param seconds the reconnect grace period in seconds
   * @see AutoDisconnectPlayerTask
   */
  public void configureMaxIdleTimeInSeconds(int seconds) {
    maxIdleTimeInSecond = seconds;
  }

  /**
   * Removes all players from the list.
   */
  public void clear() {
    synchronized (playersLock) {
      players.clear();
      snapshotPlayersList = new ArrayList<>();
      snapshotPlayerCount = 0;
    }
  }

  /**
   * Configures basic info when a player is initially created, or before it is added into
   * the management list.
   *
   * @param player the target player
   */
  private void configureInitialPlayer(Player player) {
    if (maxIdleTimeInSecond > 0) {
      player.configureMaxIdleTimeInSeconds(maxIdleTimeInSecond);
    }
    player.setActivated(true);
    player.setLoggedIn(true);
  }

  /**
   * The connection owns the synchronization for association publication, so close cannot change the
   * association to CLOSING between the state transition and the player-side reference update.
   */
  private boolean associateConnection(Player player, ReliableConnection connection) {
    return ManagedConnection.require(connection).associatePlayer(player);
  }
}

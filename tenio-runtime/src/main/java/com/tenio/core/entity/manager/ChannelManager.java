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

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Channel;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.internal.PlayerLifecycleGuard;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ChannelNotExistException;
import com.tenio.core.exception.CreatedDuplicatedChannelException;
import com.tenio.core.utility.Cleanup;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Manages the lifecycle and operations of communication channels in the game server.
 * This class provides comprehensive channel management capabilities including
 * creation, deletion, and player management within channels.
 *
 * <p>Key features:
 * <ul>
 *   <li>Channel lifecycle management (creation, deletion, cleanup)</li>
 *   <li>Player membership management within channels</li>
 *   <li>Message broadcasting across channels</li>
 *   <li>Channel state tracking and validation</li>
 *   <li>Thread-safe channel operations</li>
 *   <li>Channel event handling</li>
 * </ul>
 *
 * <p>Thread safety: This class is thread-safe
 * as it handles concurrent channel operations. The class provides atomic
 * operations for channel management and player membership changes.
 *
 * <p>Note: This class is designed to work in conjunction with the
 * {@link Channel} class for managing communication channels and their
 * associated players.
 *
 * @see Channel
 * @see Player
 * @see CreatedDuplicatedChannelException
 * @since 0.6.3
 */
public final class ChannelManager {

  private final EventManager eventManager;
  private final PlayerManager players;
  private final Map<String, Registration> channels;

  /**
   * Creates a new instance.
   *
   * @param players current Player registry
   * @param eventManager instance of {@link EventManager}
   */
  public ChannelManager(EventManager eventManager, PlayerManager players) {
    this.eventManager = eventManager;
    this.players = players;
    channels = new ConcurrentHashMap<>();
  }


  /**
   * Creates a new channel.
   *
   * @param id          a unique value and should not be duplicated
   * @param description the description of channel
   * @throws CreatedDuplicatedChannelException when a channel which has its id to be already
   *                                           registered is added onto server.
   */
  public void createChannel(String id, String description) {
    var registration = new Registration(this, id, description);
    if (channels.putIfAbsent(id, registration) != null) {
      throw new CreatedDuplicatedChannelException(id);
    }
    eventManager.emit(ServerEvent.CHANNEL_CREATED, registration.channel);
  }

  /**
   * Removes a channel from management.
   *
   * @param id the channel's id
   */
  public void removeChannel(String id) {
    var registration = channels.get(id);
    if (registration == null) {
      return;
    }
    List<Player> members = registration.detach(channels);
    if (members == null) {
      return;
    }
    var cleanup = new Cleanup();
    cleanup.attempt(() -> eventManager.emit(ServerEvent.CHANNEL_WILL_BE_REMOVED, registration.channel));
    registration.members.clear();
    for (Player member : members) {
      cleanup.attempt(() -> departed(registration.channel, member));
    }
    cleanup.finishUnchecked();
  }

  /**
   * A player subscribes to a channel.
   *
   * @param channel an instance of {@link Channel}
   * @param player an instance of {@link Player}
   */
  public void subscribe(Channel channel, Player player) {
    if (player == null) {
      return;
    }
    var registration = requireRegistered(channel);
    String identity = player.getIdentity();
    Player previous;
    try (var ignored = PlayerLifecycleGuard.acquire(identity)) {
      if (players.getPlayerByIdentity(identity) != player) {
        return;
      }
      previous = registration.subscribe(channels, identity, player);
    }
    if (previous == player) {
      return;
    }
    var cleanup = new Cleanup();
    if (previous != null) {
      cleanup.attempt(() -> departed(channel, previous));
    }
    cleanup.attempt(() -> eventManager.emit(ServerEvent.PLAYER_SUBSCRIBED_CHANNEL, channel, player));
    cleanup.finishUnchecked();
  }

  /**
   * A player unsubscribes from a channel.
   *
   * @param channel an instance of {@link Channel}
   * @param player an instance of {@link Player}
   */
  public void unsubscribe(Channel channel, Player player) {
    if (channel == null || player == null) {
      return;
    }
    var registration = channels.get(channel.getId());
    if (registration == null || registration.channel != channel) {
      return;
    }
    if (registration.unsubscribe(channels, player.getIdentity(), player)) {
      departed(channel, player);
    }
  }

  /**
   * A player unsubscribes from all channels.
   *
   * @param player an instance of {@link Player}
   */
  public void unsubscribe(Player player) {
    if (player == null) {
      return;
    }
    var cleanup = new Cleanup();
    for (var registration : channels.values()) {
      cleanup.attempt(() -> unsubscribe(registration.channel, player));
    }
    cleanup.finishUnchecked();
  }

  /**
   * Broadcasts a message to a channel.
   *
   * @param channel an instance of {@link Channel}
   * @param message an instance of {@link DataCollection}
   */
  public void broadcast(Channel channel, DataCollection message) {
    var registration = requireRegistered(channel);
    for (Player player : channel.getReadonlyPlayers()) {
      String identity = player.getIdentity();
      if (channels.get(channel.getId()) == registration && registration.members.get(identity) == player
          && players.getPlayerByIdentity(identity) == player) {
        eventManager.emit(ServerEvent.BROADCAST_TO_CHANNEL, channel, player, message);
      }
    }
  }

  /**
   * Retrieves all channels that a player is subscribing to.
   *
   * @param player an instance of {@link Player}
   * @return a map of subscribing {@link Channel}
   */
  public Map<String, Channel> getSubscribedChannelsForPlayer(Player player) {
    String identity = player.getIdentity();
    if (players.getPlayerByIdentity(identity) != player) {
      return Map.of();
    }
    return channels.values().stream()
        .filter(registration -> registration.members.get(identity) == player
            && channels.get(registration.channel.getId()) == registration)
        .map(registration -> registration.channel)
        .collect(Collectors.toUnmodifiableMap(Channel::getId, Function.identity()));
  }

  /**
   * Creates a new channel.
   *
   * @param id a unique value and should not be duplicated
   * @throws CreatedDuplicatedChannelException when a channel which has its id to be already
   *                                           registered is added onto server.
   */
  public void createChannel(String id) throws CreatedDuplicatedChannelException {
    createChannel(id, null);
  }

  private Registration requireRegistered(Channel channel) {
    var registration = channel == null ? null : channels.get(channel.getId());
    if (registration == null || registration.channel != channel) {
      throw new ChannelNotExistException();
    }
    return registration;
  }

  private void departed(Channel channel, Player player) {
    eventManager.emit(ServerEvent.PLAYER_UNSUBSCRIBED_CHANNEL, channel, player);
  }

  /** Exact registration and membership owned by this manager. */
  private static final class Registration {
    private final Channel channel;
    private final Map<String, Player> members;

    private Registration(ChannelManager owner, String id, String description) {
      members = new ConcurrentHashMap<>();
      channel = new Channel(id, description, members, owner::subscribe, owner::unsubscribe);
    }

    private synchronized List<Player> detach(Map<String, Registration> live) {
      return live.remove(channel.getId(), this) ? List.copyOf(members.values()) : null;
    }

    private synchronized Player subscribe(Map<String, Registration> live, String identity, Player player) {
      if (live.get(channel.getId()) != this) {
        throw new ChannelNotExistException();
      }
      return members.put(identity, player);
    }

    private synchronized boolean unsubscribe(Map<String, Registration> live, String identity, Player player) {
      if (live.get(channel.getId()) != this || members.get(identity) != player) {
        return false;
      }
      members.remove(identity);
      return true;
    }
  }
}

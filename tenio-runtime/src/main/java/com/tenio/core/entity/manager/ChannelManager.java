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
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ChannelNotExistException;
import com.tenio.core.exception.CreatedDuplicatedChannelException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
  private final Map<String, Channel> channels;

  /**
   * Creates a new instance.
   *
   * @param eventManager instance of {@link EventManager}
   */
  public ChannelManager(EventManager eventManager) {
    this.eventManager = eventManager;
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
    Channel channel = new Channel(id, description,
        (memberChannel, memberPlayer) -> eventManager.emit(ServerEvent.PLAYER_SUBSCRIBED_CHANNEL, memberChannel, memberPlayer),
        (memberChannel, memberPlayer) -> eventManager.emit(ServerEvent.PLAYER_UNSUBSCRIBED_CHANNEL, memberChannel, memberPlayer));
    if (channels.putIfAbsent(channel.getId(), channel) != null) {
      throw new CreatedDuplicatedChannelException(id);
    }
    eventManager.emit(ServerEvent.CHANNEL_CREATED, channel);
  }

  /**
   * Removes a channel from management.
   *
   * @param id the channel's id
   */
  public void removeChannel(String id) {
    Channel channel = channels.remove(id);
    if (channel != null) {
      eventManager.emit(ServerEvent.CHANNEL_WILL_BE_REMOVED, channel);
      channel.removePlayers();
    }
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
    if (channel == null) {
      throw new ChannelNotExistException();
    }
    channel.addPlayer(player);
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
    channel.removePlayer(player);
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
    channels.values().forEach(channel -> channel.removePlayer(player));
  }

  /**
   * Broadcasts a message to a channel.
   *
   * @param channel an instance of {@link Channel}
   * @param message an instance of {@link DataCollection}
   */
  public void broadcast(Channel channel, DataCollection message) {
    if (channel == null) {
      throw new ChannelNotExistException();
    }
    channel.getReadonlyPlayers()
        .forEach(player -> eventManager.emit(ServerEvent.BROADCAST_TO_CHANNEL, channel, player, message));
  }

  /**
   * Retrieves all channels that a player is subscribing to.
   *
   * @param player an instance of {@link Player}
   * @return a map of subscribing {@link Channel}
   */
  public Map<String, Channel> getSubscribedChannelsForPlayer(Player player) {
    return channels.values().stream()
        .filter(channel -> channel.containsPlayer(player.getIdentity()))
        .collect(Collectors.toMap(Channel::getId, channel -> channel));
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
}

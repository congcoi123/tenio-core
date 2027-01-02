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

package com.tenio.core.entity;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Framework-owned player subscription channel with a concurrent membership map.
 * Membership notifications are provided by the owning runtime at construction.
 * Application users receive registered channels through the server API and channel events.
 *
 * @since 2.0.0
 */
public final class Channel {

    private final String id;
    private final Map<String, Player> players;
    private final Map<String, Player> standaloneMembers;
    private final BiConsumer<Channel, Player> subscribed;
    private final BiConsumer<Channel, Player> unsubscribed;
    private volatile String description;

    /**
     * Creates a framework channel with explicit membership notifications.
     *
     * @param id           channel identity
     * @param description  channel description
     * @param subscribed   notification after a player subscribes
     * @param unsubscribed notification after a player unsubscribes
     */
    public Channel(String id, String description, BiConsumer<Channel, Player> subscribed,
                   BiConsumer<Channel, Player> unsubscribed) {
        this(id, description, new ConcurrentHashMap<>(), subscribed, unsubscribed, true);
    }

    /**
     * Creates a channel handle whose owner supplies membership and processes mutations.
     *
     * @param id channel identity
     * @param description channel description
     * @param members concurrent membership map owned by the caller
     * @param subscribe owner operation for subscribing a player
     * @param unsubscribe owner operation for unsubscribing a player
     * @since 2.0.0
     */
    public Channel(String id, String description, Map<String, Player> members,
                   BiConsumer<Channel, Player> subscribe, BiConsumer<Channel, Player> unsubscribe) {
        this(id, description, members, subscribe, unsubscribe, false);
    }

    private Channel(String id, String description, Map<String, Player> members,
                    BiConsumer<Channel, Player> subscribed, BiConsumer<Channel, Player> unsubscribed,
                    boolean standalone) {
        this.id = id;
        this.players = Collections.unmodifiableMap(members);
        this.standaloneMembers = standalone ? members : null;
        this.subscribed = Objects.requireNonNull(subscribed);
        this.unsubscribed = Objects.requireNonNull(unsubscribed);
        this.description = description;
    }

    /**
     * Retrieves the channel's id.
     *
     * @return the channel's id
     */
    public String getId() {
        return id;
    }

    /**
     * Retrieves the channel's description.
     *
     * @return the channel's description
     */
    public String getDescription() {
        return description;
    }

    /**
     * Sets description to the channel.
     *
     * @param description the description
     */
    public void setDescription(String description) {
        this.description = description;
    }

    /**
     * Retrieves the players who are subscribing the channel.
     *
     * @return an immutable snapshot of subscribing players by identity
     */
    public Map<String, Player> getPlayers() {
        return Map.copyOf(players);
    }

    /**
     * Retrieves the snapshot of subscribing players.
     *
     * @return a {@link List} of {@link Player} instance
     */
    public List<Player> getReadonlyPlayers() {
        return players.values().stream().toList();
    }

    /**
     * Retrieves the current number of subscribing players.
     *
     * @return the current number of subscribing players
     */
    public int countPlayer() {
        return players.size();
    }

    /**
     * Determines whether a player is subscribing the channel.
     *
     * @param playerIdentity the player's identity value
     * @return {@code true} if the player is subscribing the channel, otherwise returns {@code false}
     */
    public boolean containsPlayer(String playerIdentity) {
        return players.containsKey(playerIdentity);
    }

    /**
     * Adds a player into the subscribing management.
     *
     * @param player an instance of {@link Player}
     */
    public void addPlayer(Player player) {
        if (standaloneMembers == null || standaloneMembers.put(player.getIdentity(), player) != player) {
            subscribed.accept(this, player);
        }
    }

    /**
     * Removes the exact subscribed Player and notifies the owner only when membership changes.
     *
     * @param player an instance of {@link Player}
     */
    public void removePlayer(Player player) {
        if (standaloneMembers == null) {
            unsubscribed.accept(this, player);
            return;
        }
        boolean[] removed = {false};
        standaloneMembers.computeIfPresent(player.getIdentity(), (identity, current) -> {
            if (current != player) {
                return current;
            }
            removed[0] = true;
            return null;
        });
        if (removed[0]) {
            unsubscribed.accept(this, player);
        }
    }

    /**
     * Removes all players from the subscribing management.
     */
    public void removePlayers() {
        players.values().forEach(this::removePlayer);
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        Channel channel = (Channel) o;
        return Objects.equals(id, channel.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return "Channel{" +
            "id='" + id + '\'' +
            ", description='" + description + '\'' +
            ", playerCount=" + players.size() +
            '}';
    }
}

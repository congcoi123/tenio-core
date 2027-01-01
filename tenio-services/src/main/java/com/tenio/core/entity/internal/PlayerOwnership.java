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

package com.tenio.core.entity.internal;

import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.ReliableConnection;

import java.util.Objects;
import java.util.Optional;

/**
 * Internal player binding capability. The framework publishes the incarnation reference
 * and changes its physical owner using the player instance itself. Application
 * handlers receive Player; custom player implementations should extend DefaultPlayer
 * or implement this contract with equivalent atomic ownership behavior. Connection mutations
 * must participate in the shared identity-scoped {@link PlayerLifecycleGuard}, not the public
 * Player instance monitor.
 *
 * @since 2.0.0
 */
public interface PlayerOwnership extends Player {

    /**
     * Requires a player capable of participating in framework ownership transactions.
     *
     * @param player application-approved player
     * @return the same player with its ownership capability
     * @throws IllegalArgumentException if the player exposes metadata only
     * @throws NullPointerException     if the player is null
     */
    static PlayerOwnership require(Player player) {
        Objects.requireNonNull(player, "player");
        if (player instanceof PlayerOwnership ownership) {
            return ownership;
        }
        throw new IllegalArgumentException("Player has no incarnation ownership capability");
    }

    /**
     * Reads the current incarnation from a framework player, if available.
     *
     * @param player the player being inspected
     * @return the exact incarnation, or empty for a metadata-only player
     * @since 2.0.0
     */
    static Optional<PlayerIncarnation> incarnationOf(Player player) {
        return player instanceof PlayerOwnership ownership ? ownership.getIncarnation() : Optional.empty();
    }

    /**
     * Retrieves the framework-owned incarnation without exposing it through Player.
     *
     * @return the retained incarnation, or empty outside authenticated lifecycle
     * @since 2.0.0
     */
    Optional<PlayerIncarnation> getIncarnation();

    /**
     * Publishes or clears the exact incarnation reference. Intended for runtime ownership
     * management, not for authenticating a player or changing a physical connection.
     *
     * @param expected    the current reference, or null when no incarnation is published
     * @param replacement the new reference, or null to clear the expected reference
     * @return whether the expected reference was replaced
     * @since 2.0.0
     */
    boolean compareAndSetIncarnation(PlayerIncarnation expected, PlayerIncarnation replacement);

    /**
     * Associates a connection with the player.
     *
     * @param connection the associated physical {@link ReliableConnection}
     * @since 2.0.0
     */
    void setConnection(ReliableConnection connection);
}

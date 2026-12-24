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

import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Membership storage contract used by a room. Implementations must serialize
 * membership mutations and supply consistent player snapshots. Player lifecycle
 * and authentication are not responsibilities of this contract.
 *
 * @since 2.0.0
 */
public interface RoomMembership {

    /**
     * Adds the supplied player to this membership.
     *
     * @param player the player to add
     */
    void addPlayer(Player player);

    /**
     * Removes the member identified by the given identity.
     *
     * @param identity the member's identity
     */
    void removePlayerByIdentity(String identity);

    /**
     * Returns the current member or null when absent.
     *
     * @param identity the member's identity
     * @return the member, or null
     */
    Player getPlayerByIdentity(String identity);

    /**
     * Checks whether a member with the identity exists.
     *
     * @param identity the member's identity
     * @return whether the member exists
     */
    boolean containsPlayerIdentity(String identity);

    /**
     * Retrieves the current member count.
     *
     * @return the current snapshot of the membership count
     */
    int getSnapshotPlayerCount();

    /**
     * Retrieves a stable membership snapshot.
     *
     * @return a read-only snapshot of current members
     */
    List<Player> getSnapshotPlayersList();

    /**
     * Computes membership with the implementation's established synchronization rules.
     *
     * @param onComputed the callback receiving the iterator
     */
    void computePlayers(Consumer<Iterator<Player>> onComputed);
}

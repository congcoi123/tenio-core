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

package com.tenio.core.entity.replication;

import java.util.Map;

/**
 * Owns explicitly registered replicated player and room state.
 *
 * @since 2.0.0
 */
public interface StateReplication extends AutoCloseable {

    /**
     * Registers empty state for a player.
     *
     * @param identity authenticated identity
     * @param schema   declared fields
     * @return newly registered state
     */
    ReplicatedState createPlayer(String identity, Map<String, ReplicatedState.Definition> schema);

    /**
     * Registers empty state for a room.
     *
     * @param id     room identifier
     * @param owner  optional authenticated owner
     * @param schema declared fields
     * @return newly registered state
     */
    ReplicatedState createRoom(long id, String owner, Map<String, ReplicatedState.Definition> schema);

    /**
     * Looks up player state.
     *
     * @param identity authenticated identity
     * @return registered state, or null
     */
    ReplicatedState player(String identity);

    /**
     * Looks up room state.
     *
     * @param id room identifier
     * @return registered state, or null
     */
    ReplicatedState room(long id);

    /**
     * Removes player state and releases subscriptions.
     *
     * @param identity authenticated identity
     */
    void removePlayer(String identity);

    /**
     * Removes room state and releases subscriptions.
     *
     * @param id room identifier
     */
    void removeRoom(long id);

    /**
     * Closes the registry and releases all state.
     */
    @Override
    void close();
}

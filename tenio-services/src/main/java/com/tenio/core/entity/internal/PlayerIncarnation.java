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

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Internal authenticated Player incarnation, used to fence ownership and recovery.
 *
 * <p>The identifier is stable across physical connection replacement while the Player is retained.
 * It does not expose a socket, provider-specific channel or raw network queue. This is internal state, not a separate public lifecycle. The runtime alone
 * mutates lifecycle, player association and activity timestamps. Pre-authentication
 * connections have no incarnation; the runtime publishes one on login.
 *
 * @since 2.0.0
 */
public interface PlayerIncarnation {

    /**
     * Retrieves the stable incarnation identifier.
     *
     * @return the identifier of this player incarnation
     */
    String id();

    /**
     * Retrieves the current lifecycle state.
     *
     * @return the current state at the time of this call
     */
    State state();

    /**
     * Retrieves the associated player identity, if established.
     *
     * @return the associated identity, or an empty optional before association
     */
    Optional<String> playerId();

    /**
     * Retrieves internal incarnation metadata as an immutable snapshot.
     *
     * @return metadata at the time of the call
     */
    Map<String, String> attributes();

    /**
     * Stores or replaces metadata under a nonblank key.
     *
     * @param key the metadata key
     * @param value the non-null value
     * @throws IllegalArgumentException if the key is blank
     * @throws NullPointerException if either argument is null
     */
    void putAttribute(String key, String value);

    /**
     * Removes metadata under the specified key, if present.
     *
     * @param key the nonblank metadata key
     * @throws IllegalArgumentException if the key is blank
     * @throws NullPointerException if the key is null
     */
    void removeAttribute(String key);

    /**
     * Retrieves the recorded activity time.
     *
     * @return the last recorded activity timestamp
     */
    Instant lastActivity();

    /**
     * Incarnation lifecycle states, distinct from physical connection state.
     *
     * @since 2.0.0
     */
    enum State {
        /** Newly created, before activation. */
        CREATED,
        /** Activated incarnation; it may be physically detached. */
        ACTIVE,
        /** Recovery claim is in progress. */
        RECOVERING,
        /** Permanent close has started. */
        CLOSING,
        /** Permanently closed, with no permitted successor state. */
        CLOSED
    }
}

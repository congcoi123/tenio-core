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

/**
 * The authenticated lifetime of one Player. Its immutable identity survives connection replacement
 * but is never reused after permanent removal. Only the registry may mutate its lifecycle state.
 * Application properties and activity timestamps belong to the Player, not this fencing token.
 *
 * @since 2.0.0
 */
public final class PlayerIncarnation {

    private final String id;
    private final String playerId;
    private volatile State state;

    /**
     * Only the registry creates an already approved, active incarnation.
     */
    PlayerIncarnation(String id, String playerId) {
        this.state = State.ACTIVE;
        this.id = id;
        this.playerId = playerId;
    }

    /**
     * Retrieves the stable lifetime identifier.
     *
     * @return the stable opaque identifier of this authenticated lifetime
     */
    public String id() {
        return id;
    }

    /**
     * Retrieves the immutable approved identity.
     *
     * @return the associated immutable player identity
     */
    public String playerId() {
        return playerId;
    }

    /**
     * Observes the current state without changing the lifetime.
     *
     * @return the current lifecycle state
     */
    public State state() {
        return state;
    }

    /**
     * Changes recovery state only within the registry's exclusive identity transaction.
     *
     * @param expected the expected state
     * @param next     the next recovery state
     * @return whether the transition was applied
     */
    boolean transition(State expected, State next) {
        if (state != expected) {
            return false;
        }
        state = next;
        return true;
    }

    /**
     * Permanently closes an incarnation after the registry has removed its exact entry.
     */
    void close() {
        state = State.CLOSED;
    }

    /**
     * States visible to the internal lifecycle manager. Pre-authentication connections do not own
     * an incarnation; removal is fenced atomically by the registry before CLOSED is published.
     */
    public enum State {

        /**
         * Authenticated and retained, with or without a reliable connection.
         */
        ACTIVE,
        /**
         * Exclusive recovery claim in progress.
         */
        RECOVERING,
        /**
         * Permanently retired; cannot be rebound.
         */
        CLOSED
    }
}

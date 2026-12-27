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

package com.tenio.core.recovery;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;

import java.util.List;

/**
 * Coordinates authenticated Player recovery and bounded replay.
 * Applications issue credentials and record replayable updates; runtime owns attachment,
 * expiry and claim completion.
 *
 * @since 2.0.0
 */
public interface RecoveryManager extends AutoCloseable {

    /**
     * Enrolls an authenticated player or rotates its existing token. Retained state is reset.
     *
     * @param player authenticated, logged-in player owned by this server
     * @return opaque token to send privately to that player
     */
    String issue(Player player);

    /**
     * Records only application-selected replayable messages. Call in game-state mutation order.
     *
     * @param player  enrolled player
     * @param message detached during this call
     * @return assigned sequence, or zero when not enrolled
     */
    long record(Player player, DataCollection message);

    /**
     * Marks eligible transport failures as recoverable. Unenrolled players are not retained;
     * explicit logout, kick and ban remove an existing enrollment.
     *
     * @param player the player whose connection closed
     * @param reason the connection close reason
     * @return whether recovery retains the player
     */
    boolean disconnected(Player player, ConnectionDisconnectMode reason);

    /**
     * Resolves recovery retention atomically with enrollment lookup. Enrolled players follow the
     * recovery policy independently of legacy retention. Unenrolled players use the caller's
     * retention decision. Explicit closes of enrolled players never fall back to legacy retention.
     *
     * @param player           the player whose connection closed
     * @param reason           the connection close reason
     * @param retainUnenrolled the caller's retention decision when this player is not enrolled
     * @return whether the player should be retained; a closed recovery manager always returns false
     */
    boolean disconnected(Player player, ConnectionDisconnectMode reason, boolean retainUnenrolled);

    /**
     * Claims a token exactly once. Active connections may be replaced using their valid token.
     *
     * @param credentials application handshake credentials
     * @return exclusive claim, or null for invalid/expired credentials or replay gaps
     */
    Claim claim(RecoveryPolicy.Credentials credentials);

    /**
     * Completes a successful transport attachment and captures recovery material. Application
     * snapshot construction executes outside this manager's monitor.
     *
     * @param claim exclusive accepted claim
     * @return immutable result, or throws when state cannot safely be reconstructed
     */
    Result complete(Claim claim);

    /**
     * Finishes recovery after its snapshot/replay response has been queued successfully.
     *
     * @param claim exclusive accepted claim
     */
    void finish(Claim claim);

    /**
     * Determines whether attachment or recovery delivery is in progress.
     *
     * @param player retained player
     * @return whether a token claim is currently attaching/delivering this player's state
     */
    boolean isRecovering(Player player);

    /**
     * Revokes a player's token and discards replay state after explicit logout or recovery failure.
     *
     * @param player player to remove from recovery
     */
    void revoke(Player player);

    /**
     * Waits for an in-flight recovery delivery before dispatching queued inbound gameplay. Only the
     * connection's reader should call this; never call from a recovery callback. Wait is bounded
     * to five seconds, and interruption/failed delivery terminates admission explicitly.
     *
     * @param player player whose snapshot/replay must precede incoming gameplay
     * @return whether delivery finished and its original enrollment remains valid
     */
    boolean awaitReady(Player player);

    /**
     * Removes expired disconnected entries and invokes cleanup outside the manager's monitor.
     */
    void expire();

    /**
     * Revokes all credentials and releases stored application state.
     */
    @Override
    void close();

    /**
     * Immutable encoded message; both construction and access copy the payload bytes.
     *
     * @param sequence   replay sequence
     * @param type       encoded message type
     * @param bytes      copied encoded payload
     * @param recordedAt creation time in milliseconds
     */
    record Message(long sequence, DataType type, byte[] bytes, long recordedAt) {

        /**
         * Copies the supplied payload before retaining it.
         */
        public Message {
            bytes = bytes.clone();
        }

        /**
         * Returns the encoded length without allocating a payload copy.
         *
         * @return encoded payload length in bytes
         */
        public int byteSize() {
            return bytes.length;
        }

        /**
         * Returns a detached copy of the encoded payload.
         *
         * @return copied payload bytes
         */
        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }

    /**
     * Material for the new connection. Snapshot may be null in replay-only mode.
     *
     * @param token    rotated secret, delivered only to the recovered client
     * @param sequence newest replay cursor represented by the result
     * @param snapshot snapshot bytes, or null
     * @param events   ordered events after the acknowledged/snapshot cursor
     */
    record Result(String token, long sequence, Message snapshot, List<Message> events) {

        /**
         * Copies the supplied event list before retaining it.
         */
        public Result {
            events = List.copyOf(events);
        }

        @Override
        public String toString() {
            return "RecoveryResult[redacted]";
        }
    }

    /**
     * An exclusive token claim, valid until completed or aborted.
     *
     * @param player      retained player
     * @param credentials authenticated recovery credentials
     */
    record Claim(Player player, RecoveryPolicy.Credentials credentials) {

        @Override
        public String toString() {
            return "RecoveryClaim[redacted]";
        }
    }
}

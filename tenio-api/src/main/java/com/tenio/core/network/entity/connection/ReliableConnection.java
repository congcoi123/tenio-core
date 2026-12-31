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

package com.tenio.core.network.entity.connection;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;

import java.io.IOException;
import java.util.Optional;

/**
 * A reliable primary connection to the server, independent of any transport provider.
 * A retained Player can survive replacement of this endpoint. Use game responses
 * to address the Player and connection responses for explicitly addressed
 * protocol replies.
 *
 * <p>Connection metadata and lifecycle operations do not expose native handles, packet
 * decoder state, mutable queues, association publishing or transport bookkeeping.
 * Application handlers use the server login, logout and recovery operations. A connection
 * can still be explicitly closed; use a connection response for a final reliable reply.
 *
 * @since 2.0.0
 */
public interface ReliableConnection extends Connection {

    /**
     * Retrieves the connection's name. It is usually assigned by the player's name if applicable.
     *
     * @return the {@link String} name of connection
     */
    String getName();

    /**
     * Returns the exact authenticated companion of this reliable route, if attached.
     * An attached companion may be unavailable; it never survives reliable replacement.
     *
     * @return the current Datagram connection or empty when no companion is attached
     */
    Optional<DatagramConnection> getDatagramConnection();

    /**
     * Determines whether the connection connected to the server (It is ready to associate to a player).
     *
     * @param associatedState the {@link AssociatedState} instance
     * @return {@code true} if the player associated state matches with the parameter, otherwise
     * returns {@code false}
     * @since 0.5.0
     */
    boolean isAssociatedToPlayer(AssociatedState associatedState);

    /**
     * Determines whether the network writer owns this connection's pending close.
     *
     * @return {@code true} when the reliable writer owns the best-effort final response and close
     */
    boolean isCloseAfterPendingWriteMarked();

    /**
     * In allowance period of time, if the connection can not be associated to any player, it is
     * considered as an orphan connection and will be removed.
     *
     * @return {@code true} if the connection is orphan, otherwise returns {@code false}
     * @see Player
     * @since 0.5.0
     */
    boolean isOrphan();

    /**
     * Reports whether this physical connection has a reliable delivery path.
     * A stream or a message channel can provide the path; this does not
     * guarantee current queue capacity or remote receipt.
     *
     * @return whether reliable delivery is configured for this connection
     * @since 2.0.0
     */
    boolean hasReliableRoute();

    /**
     * Retrieves the creation time of connection.
     *
     * @return the creation time of connection in milliseconds ({@code long} value)
     */
    long getCreatedTime();

    /**
     * Retrieves the last activity timestamp supplied by a read or write update.
     *
     * @return the last activity time in milliseconds ({@code long} value)
     */
    long getLastActivityTime();

    /**
     * Retrieves the last receive timestamp.
     *
     * @return the last reading new data time in milliseconds ({@code long} value)
     */
    long getLastReadTime();

    /**
     * Retrieves the last reliable Stream byte or Message application-data receipt time.
     * Datagram traffic and outbound writes do not renew this timestamp.
     *
     * @return last reliable receipt timestamp, or creation time before the first receipt
     */
    long getLastReliableReadTime();

    /**
     * Retrieves the last outbound activity timestamp.
     *
     * @return the last writing data time in milliseconds ({@code long} value)
     */
    long getLastWriteTime();

    /**
     * Retrieves the thread-safe total of bytes reported by this connection's transport readers.
     *
     * @return the total number of binaries ({@code long} value) which the connection receives from
     * client side
     */
    long getReadBytes();

    /**
     * Retrieves the thread-safe total of bytes reported by this connection's transport writers.
     *
     * @return the total number of binaries ({@code long} value) which the connection sends to
     * client side
     */
    long getWrittenBytes();

    /**
     * Retrieves the thread-safe total of decoded messages processed for this connection.
     *
     * @return the total number of messages ({@code long} value) which the connection receives from
     * client side
     * @since 0.5.0
     */
    long getReadMessages();

    /**
     * Retrieves the thread-safe total of outbound packet drops reported for this connection.
     *
     * @return the total number of dropped packets ({@code long} value) which violated the
     * connection's policies and is not able to send to client side
     */
    long getDroppedPackets();

    /**
     * Determines whether the connection got in IDLE state (Do not perform any action, such as reading
     * or writing data).
     *
     * @return {@code true} if the connection got in IDLE state, otherwise returns {@code false}
     */
    boolean isIdle();

    /**
     * Retrieves how long since the connection is inactivated.
     *
     * @return how long since the connection is inactivated in milliseconds ({@code long} value)
     */
    long getInactivatedTime();

    /**
     * Closes the connection, disconnects the connection between client side and the server.
     *
     * @param connectionDisconnectMode a {@link ConnectionDisconnectMode} regarding rules are
     *                                 applied when the connection is closed, and the connection is
     *                                 disconnected
     * @param playerDisconnectMode     a {@link PlayerDisconnectMode} regarding rules are applied
     *                                 when a player associating to the connection is disconnected to
     *                                 the server
     * @throws IOException when the closing process went through any issue
     */
    void close(ConnectionDisconnectMode connectionDisconnectMode, PlayerDisconnectMode playerDisconnectMode)
        throws IOException;

    /**
     * Closes the connection, disconnects the connection between client side and the server in all
     * default modes.
     *
     * @throws IOException when the closing process went through any issue
     * @see ConnectionDisconnectMode#EXCEPTION
     * @see PlayerDisconnectMode#EXCEPTION
     */
    default void close() throws IOException {
        close(ConnectionDisconnectMode.EXCEPTION, PlayerDisconnectMode.EXCEPTION);
    }

    /**
     * The main state of connection.
     *
     * @since 0.7.1
     */
    enum State {

        /**
         * The connection is created.
         */
        INITIALIZED,
        /**
         * The connection is activated.
         */
        ACTIVATED,
        /**
         * The connection is terminated.
         */
        TERMINATED
    }

    /**
     * The state values present the phase of associating between a connection and a player.
     */
    enum AssociatedState {

        /**
         * The connection is not associated with any {@link Player}.
         */
        NONE,
        /**
         * The connection is trying to associate with a {@link Player}.
         */
        DOING,
        /**
         * The connection is associated with a {@link Player}.
         */
        DONE,
        /**
         * The connection is closing and must not be associated with a player again.
         */
        CLOSING,
    }
}

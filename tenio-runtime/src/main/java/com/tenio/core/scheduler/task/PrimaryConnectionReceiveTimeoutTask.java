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

package com.tenio.core.scheduler.task;

import com.tenio.common.logger.SystemLogger;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import com.tenio.core.network.define.TransportKind;

/**
 * Monitors authenticated primary reliable connections, whether Stream or Message.
 * Closes a connection that stops receiving reliable application bytes or messages; heartbeat
 * input counts, but outbound traffic and Datagram activity do not renew the deadline.
 * The normal connection-close pipeline emits connection loss and detaches the connection;
 * this task never removes the Player or decides room and reconnect-grace policy.
 *
 * @since 2.0.0
 */
public final class PrimaryConnectionReceiveTimeoutTask extends SystemLogger {

    /**
     * Creates the task that checks primary connection liveness.
     */
    public PrimaryConnectionReceiveTimeoutTask() {
    }

    private PlayerManager playerManager;
    private volatile long timeoutMillis;

    /**
     * Supplies the owner of authenticated player connections before scheduling begins.
     *
     * @param playerManager instance-local player registry
     */
    public void setPlayerManager(PlayerManager playerManager) {
        this.playerManager = playerManager;
    }

    /**
     * Sets the maximum time since reliable inbound bytes were received.
     *
     * @param timeoutSeconds receive deadline in seconds; zero disables expiry
     * @throws IllegalArgumentException if the timeout is negative
     */
    public void setTimeoutSeconds(int timeoutSeconds) {
        if (timeoutSeconds < 0) {
            throw new IllegalArgumentException("primary-connection-receive-timeout-seconds must not be negative");
        }
        timeoutMillis = TimeUnit.SECONDS.toMillis(timeoutSeconds);
    }

    /**
     * Scans current primary reliable connections without removing retained Players.
     * Replaced, inactive and non-reliable connections are skipped; one failed close cannot prevent
     * another player from being checked. A future read timestamp is treated as recent activity.
     * A zero timeout makes this method a no-op.
     *
     * @param currentTimeMillis current wall-clock time in milliseconds
     */
    public void scan(long currentTimeMillis) {
        long receiveTimeoutMillis = timeoutMillis;
        if (receiveTimeoutMillis == 0) {
            return;
        }
        for (Player player : playerManager.getSnapshotPlayersList()) {
            try {
                ReliableConnection connection = player.getConnection().orElse(null);
                if (connection != null && ((connection.getTransportKind() == TransportKind.STREAM) || (connection.getTransportKind() == TransportKind.MESSAGE)) && connection.isActivated()
                        && player.getConnection().orElse(null) == connection
                        && currentTimeMillis - connection.getLastReliableReadTime() >= receiveTimeoutMillis) {
                    connection.close(ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.CONNECTION_LOST);
                }
            } catch (IOException | RuntimeException exception) {
                if (isErrorEnabled()) {
                    error(exception);
                }
            }
        }
    }
}

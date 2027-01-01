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

package com.tenio.core.server.player;

import com.tenio.common.logger.SystemLogger;
import com.tenio.core.api.ServerApi;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;

/**
 * Separates identity-owned cleanup from callbacks that may enter another Player lifecycle.
 */
public final class PlayerRetirement extends SystemLogger {

    private final ServerApi api;

    /**
     * Creates the retirement operations for a runtime.
     *
     * @param api runtime API used to remove membership and identity-owned service state
     */
    public PlayerRetirement(ServerApi api) {
        this.api = api;
    }

    /**
     * Unpublishes the retired Player and removes name-keyed state while the identity guard is held.
     *
     * @param players Player registry
     * @param player exact retired Player
     * @return whether retirement started
     */
    public boolean unpublish(PlayerManager players, Player player) {
        if (!players.beginRetirement(player)) {
            return false;
        }
        runCleanup("replication", () -> {
            var replication = api.getStateReplication();
            if (replication != null) {
                replication.removePlayer(player.getIdentity());
            }
        });
        runCleanup("room directory", () -> {
            var directory = api.getRoomDirectory();
            if (directory != null) {
                directory.release(player.getIdentity());
            }
        });
        return true;
    }

    /**
     * Completes membership cleanup and notifies the application after releasing the identity guard.
     *
     * @param players Player registry
     * @param events lifecycle event manager
     * @param player exact retired Player
     * @param leaveMode room departure reason
     * @param mode Player disconnect reason
     */
    public void complete(PlayerManager players, EventManager events, Player player,
                         PlayerLeaveRoomMode leaveMode, PlayerDisconnectMode mode) {
        try {
            runCleanup("channel departure", () -> api.unsubscribeFromAllChannels(player));
            runCleanup("room departure", () -> {
                if (player.isInRoom()) {
                    api.leaveRoom(player, leaveMode);
                }
            });
            runCleanup("disconnect observer", () -> events.emit(ServerEvent.DISCONNECT_PLAYER, player, mode));
        } finally {
            try {
                player.clean();
            } finally {
                players.finishRetirement(player);
            }
        }
    }

    /**
     * Allows a subsequent retirement step to run even when an earlier observer fails.
     */
    private void runCleanup(String operation, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException failure) {
            if (isErrorEnabled()) {
                error("Player retirement failed: ", operation, " ", failure.getClass().getSimpleName());
            }
        }
    }
}

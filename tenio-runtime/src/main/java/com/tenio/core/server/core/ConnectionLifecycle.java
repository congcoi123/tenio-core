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

package com.tenio.core.server.core;

import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.service.Service;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.server.player.PlayerLifecycleManager;

/**
 * The internal connection authentication, recovery and message lifecycle service.
 */
public interface ConnectionLifecycle extends Service {

    /**
     * Subscribes all events on the server.
     *
     * @param supportSocketConnection sets to {@code true} if a reliable {@link TransportKind#STREAM}
     *                                or {@link TransportKind#MESSAGE} path is supported, otherwise returns {@code false}
     * @param supportDatagramChannel  sets to {@code true} if the {@link TransportKind#DATAGRAM}
     *                                is supported, otherwise returns {@code false}
     */
    void subscribe(boolean supportSocketConnection, boolean supportDatagramChannel);

    /**
     * Configures the maximum concurrently executing login/recovery and Datagram admissions.
     * @param capacity positive live-task limit
     */
    void setAdmissionCapacity(int capacity);

    /**
     * Sets the maximum number of players allowed participating on the server.
     *
     * @param maxPlayers {@code integer} value, the maximum number of players allowed
     *                   participating on the server
     */
    void setMaxNumberPlayers(int maxPlayers);

    /**
     * Determines if a player could be kept its connection when it is disconnected from the server
     * for a while.
     *
     * @param keepPlayerOnDisconnection sets to {@code true} if a player could be kept its
     *                                  connection when it is disconnected from the server for a
     *                                  while, otherwise returns {@code false}
     */
    void setKeepPlayerOnDisconnection(boolean keepPlayerOnDisconnection);

    /**
     * Sets a connection manager instance.
     *
     * @param connectionManager a {@link ConnectionManager} instance
     */
    void setConnectionManager(ConnectionManager connectionManager);

    /**
     * Sets the authenticated connection manager before processing starts.
     *
     * @param connectionManager the server-owned connection authority
     * @since 2.0.0
     */
    void setPlayerLifecycleManager(PlayerLifecycleManager connectionManager);

    /**
     * Sets a player manager for the server which is used to manage all players.
     *
     * @param playerManager an instance of {@link PlayerManager}
     */
    void setPlayerManager(PlayerManager playerManager);

    /**
     * Sets a network reader statistic instance which takes responsibility recording the
     * receiving data from clients.
     *
     * @param networkReaderStatistic a {@link NetworkReaderStatistic} instance
     */
    void setNetworkReaderStatistic(NetworkReaderStatistic networkReaderStatistic);

    /**
     * Sets a network writer statistic instance which takes responsibility recording the
     * sending data from the network.
     *
     * @param networkWriterStatistic a {@link NetworkWriterStatistic} instance
     */
    void setNetworkWriterStatistic(NetworkWriterStatistic networkWriterStatistic);

    /**
     * Configures automatic command routing before processing begins. Implementations must cache
     * whether routing is enabled from the startup command registrations and optional policy.
     *
     * @param clientCommandManager the startup command registry
     * @param clientCommandPolicy  the application envelope policy
     */
    void configureClientCommands(ClientCommandManager clientCommandManager, ClientCommandPolicy clientCommandPolicy);

    /**
     * Sets the maximum accepted Player and Room lane occupancy before network activation.
     * @param playerCapacity positive outstanding work limit per Player
     * @param roomCapacity positive outstanding work limit per Room
     */
    void configureMailboxCapacities(int playerCapacity, int roomCapacity);

    /**
     * Installs optional recovery before processing begins.
     *
     * @param recoveryManager manager that owns recovery claims and retained player state
     * @param recoveryPolicy policy for player recovery
     */
    void configureRecovery(RecoveryManager recoveryManager, RecoveryPolicy recoveryPolicy);
}

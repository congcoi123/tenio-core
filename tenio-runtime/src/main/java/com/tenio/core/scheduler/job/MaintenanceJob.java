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

package com.tenio.core.scheduler.job;

import com.tenio.common.configuration.Configuration;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.bootstrap.annotation.Scheduled;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.scheduler.ScheduledJobs;
import com.tenio.core.scheduler.task.AutoCleanOrphanConnectionTask;
import com.tenio.core.scheduler.task.AutoDisconnectPlayerTask;
import com.tenio.core.scheduler.task.AutoRemoveRoomTask;
import com.tenio.core.scheduler.task.PrimaryConnectionReceiveTimeoutTask;
import com.tenio.core.server.Server;

/**
 * Performs regular room, player and orphan-connection cleanup.
 */
@Component
public final class MaintenanceJob {

    /**
     * Creates the maintenance jobs before their services are configured.
     */
    public MaintenanceJob() {
        this.emptyRooms = new AutoRemoveRoomTask();
        this.idlePlayers = new AutoDisconnectPlayerTask();
        this.orphanConnections = new AutoCleanOrphanConnectionTask();
        this.primaryReceiveTimeout = new PrimaryConnectionReceiveTimeoutTask();
    }

    /**
     * Delay before the scheduled job first runs, in seconds.
     */
    private static final int INITIAL_DELAY_SECONDS = 60;
    /**
     * Interval between empty-room cleanup scans, in seconds.
     */
    private static final int REMOVE_EMPTY_ROOMS_INTERVAL_SECONDS = 30;
    /**
     * Interval between idle-player cleanup scans, in seconds.
     */
    private static final int DISCONNECT_IDLE_PLAYERS_INTERVAL_SECONDS = 45;
    /**
     * Interval between orphan-connection cleanup scans, in seconds.
     */
    private static final int CLEAN_ORPHAN_CONNECTIONS_INTERVAL_SECONDS = 45;

    private final AutoRemoveRoomTask emptyRooms;
    private final AutoDisconnectPlayerTask idlePlayers;
    private final AutoCleanOrphanConnectionTask orphanConnections;

    /**
     * Name of the scheduled primary-connection receive timeout scan.
     */
    private static final String PRIMARY_RECEIVE_TIMEOUT_TASK_NAME = "SCAN_PRIMARY_CONNECTION_RECEIVE_TIMEOUT";
    private final PrimaryConnectionReceiveTimeoutTask primaryReceiveTimeout;

    /**
     * Binds the information and scheduler used by the maintenance jobs.
     *
     * @param connections the registry of active connections
     * @param configuration the server configuration
     * @param jobs the scheduler for the maintenance work
     */
    public void configure(ConnectionManager connections, Configuration configuration, ScheduledJobs jobs) {
        var server = Server.getInstance();
        emptyRooms.setRoomManager(server.getRoomManager());
        idlePlayers.setPlayerManager(server.getPlayerManager());
        orphanConnections.setConnectionManager(connections);
        primaryReceiveTimeout.setPlayerManager(server.getPlayerManager());
        int timeout = optionalSeconds(configuration, CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS);
        int interval = optionalSeconds(configuration, CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN);
        primaryReceiveTimeout.setTimeoutSeconds(timeout);
        if (timeout > 0 && interval > 0) {
            jobs.registerMaintenance(PRIMARY_RECEIVE_TIMEOUT_TASK_NAME,
                    () -> primaryReceiveTimeout.scan(System.currentTimeMillis()), interval, interval);
        }
    }

    private static int optionalSeconds(Configuration configuration, CoreConfigurationType type) {
        return configuration.getString(type) == null ? 0 : configuration.getInt(type);
    }

    /**
     * Runs the scheduled cleanup of empty rooms.
     */
    @Scheduled(threadName = "REMOVE_EMPTY_ROOMS", intervalSeconds = REMOVE_EMPTY_ROOMS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void emptyRooms() {
        emptyRooms.scan();
    }

    /**
     * Runs the scheduled cleanup of idle players.
     */
    @Scheduled(threadName = "DISCONNECT_IDLE_PLAYERS", intervalSeconds = DISCONNECT_IDLE_PLAYERS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void idlePlayers() {
        idlePlayers.scan();
    }

    /**
     * Runs the scheduled cleanup of connections with no active owner.
     */
    @Scheduled(threadName = "CLEAN_ORPHAN_CONNECTIONS", intervalSeconds = CLEAN_ORPHAN_CONNECTIONS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void orphanConnections() {
        orphanConnections.scan();
    }
}

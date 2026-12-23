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

package com.tenio.core.server;

import com.tenio.common.configuration.Configuration;
import com.tenio.core.admin.PerformanceHistory;
import com.tenio.core.admin.ServerInspection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.bootstrap.BootstrapHandler;
import com.tenio.core.bootstrap.Bootstrapper;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.configuration.ConfigurationSource;
import com.tenio.core.entity.manager.ChannelManager;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.replication.StateReplication;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.LocalStagedTcp;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.server.session.SessionManager;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.zero.engine.manager.DatagramChannelManager;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.transport.configuration.LocalStagedTcpSettings;
import io.netty.bootstrap.Bootstrap;

/**
 * This class manages the workflow of the current server. The instruction's orders are important,
 * event subscribes must be set last and all configuration values should be confirmed.
 */
public interface Server {

    /**
     * Starts the server bases on the configurations.
     *
     * @param bootstrapHandler a {@link BootstrapHandler} handles all processes concerning the DI
     *                         mechanism
     * @param params           a list of {@link String} arguments used by the boostrap
     * @throws Exception whenever any issue emerged
     * @see Bootstrap
     * @see Bootstrapper
     */
    void start(BootstrapHandler bootstrapHandler, String[] params) throws Exception;

    /**
     * Starts with XML already read by the application launcher.
     */
    default void start(BootstrapHandler bootstrapHandler, String[] params, ConfigurationSource source) throws Exception {
        start(bootstrapHandler, params);
    }

    /**
     * Shuts down the server and closes all services.
     */
    void shutdown();

    /**
     * Starts a separate localhost-only pilot after normal server initialization. It uses
     * the existing login, recovery, command, and session lifecycle without replacing any listener.
     *
     * @param port staging TCP port (zero requests an ephemeral loopback port)
     * @return a bound pilot with aggregate use and drain observations
     */
    default LocalStagedTcp openLocalStagedTcp(int port) {
        throw new UnsupportedOperationException("Staged TCP is not available");
    }

    /**
     * Opens the explicitly selected bounded localhost-only TCP pilot. Only one may run;
     * a distinct pilot may be opened after the previous successful retirement.
     *
     * @param settings validated staging settings; ordinary routes and filters are unchanged
     * @return the bound pilot owned by the active lifecycle
     */
    default LocalStagedTcp openLocalStagedTcp(LocalStagedTcpSettings settings) {
        throw new UnsupportedOperationException("Configurable staged TCP is not available");
    }

    /**
     * Returns the active TCP and WebSocket connection filter.
     */
    default ConnectionFilter getConnectionFilter() {
        return null;
    }

    /**
     * Retrieves a server APIs object which provides all supporting APIs on the server.
     *
     * @return an instance of {@link ServerApi}
     */
    ServerApi getApi();

    /**
     * Retrieves a management object of self-defined user commands.
     *
     * @return an instance of {@link ClientCommandManager}
     * @since 0.5.0
     */
    ClientCommandManager getClientCommandManager();

    /**
     * Retrieves an event manager object which manages all events supporting on the server.
     *
     * @return an instance of {@link EventManager}
     */
    EventManager getEventManager();

    /**
     * Retrieves a player manager object which manages all players on the server.
     *
     * @return an instance of {@link PlayerManager}
     */
    PlayerManager getPlayerManager();

    /**
     * Retrieves a room manager object which manages all rooms on the server.
     *
     * @return an instance of {@link RoomManager}
     */
    RoomManager getRoomManager();

    /**
     * Retrieves a channel manager object which manages channels.
     *
     * @return an instance of {@link ChannelManager}
     * @since 0.6.3
     */
    ChannelManager getChannelManager();

    /**
     * Retrieves a data channel manager object which allows managing UDP related information.
     *
     * @return an instance of {@link DatagramChannelManager}
     */
    DatagramChannelManager getDatagramChannelManager();

    /**
     * Retrieves the current server's configuration.
     *
     * @return the current {@link Configuration} of server
     * @since 0.4.0
     */
    Configuration getConfiguration();

    /**
     * Retrieves the time when server starts in milliseconds.
     *
     * @return started time in milliseconds
     */
    long getStartedTime();

    /**
     * Retrieves the current uptime of server in milliseconds.
     *
     * @return the current server's uptime in milliseconds
     */
    long getUptime();

    /**
     * Available when the local admin window or operational history is enabled.
     */
    default ServerInspection getInspection() {
        return null;
    }

    /**
     * Resolves a runtime-owned response and passes its internal dispatch view to the network.
     * Application handlers normally call their logical or connection response builder directly.
     *
     * @param response runtime-created response builder
     * @param markedAsLast whether only explicitly addressed reliable connections are allowed
     * @throws IllegalArgumentException if the response is not a runtime-owned builder
     * @throws IllegalStateException if a final write has logical or UDP-only targets
     * @since 2.0.0
     */
    void write(Response response, boolean markedAsLast);

    /**
     * Returns the optional recovery authority configured through a RecoveryPolicy bean.
     *
     * @return authority, or null when recovery is not enabled
     */
    RecoveryManager getRecoveryManager();

    /**
     * Returns the physical connection manager used by the active network runtime.
     *
     * @return physical connection manager, or null before network initialization
     */
    ConnectionManager getConnectionManager();

    /**
     * Returns the runtime authority for authenticated logical sessions.
     *
     * @return the logical session manager
     * @since 2.0.0
     */
    SessionManager getSessionManager();

    /**
     * @return optional persistent performance recorder, or null when disabled
     */
    PerformanceHistory getPerformanceHistory();

    /**
     * Enables explicitly replicated state during startup; never copies existing property maps.
     */
    StateReplication enableStateReplication(int maximumEntities, int maximumBytes, int maximumSubscribers);

    /**
     * @return enabled replication service, or null
     */
    StateReplication getStateReplication();
}

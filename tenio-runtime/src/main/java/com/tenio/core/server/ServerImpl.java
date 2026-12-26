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
import com.tenio.common.logger.SystemLogger;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.admin.AdminWindow;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.admin.PerformanceHistory;
import com.tenio.core.admin.ServerInspection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.api.implement.ServerApiImpl;
import com.tenio.core.bootstrap.BootstrapHandler;
import com.tenio.core.bootstrap.injector.ProfileSelection;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.command.system.SystemCommandManager;
import com.tenio.core.configuration.ConfigurationSource;
import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.configuration.DefaultCoreConfiguration;
import com.tenio.core.configuration.constant.CoreConstant;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.configuration.legacy.ConfiguredNioTcpSettings;
import com.tenio.core.configuration.legacy.LegacyProviderConfigurationType;
import com.tenio.core.configuration.legacy.TcpTransportSelection;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.manager.ChannelManager;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.manager.implement.ChannelManagerImpl;
import com.tenio.core.entity.manager.implement.PlayerManagerImpl;
import com.tenio.core.entity.manager.implement.RoomManagerImpl;
import com.tenio.core.entity.replication.StateReplication;
import com.tenio.core.entity.replication.implement.DefaultStateReplication;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.Network;
import com.tenio.core.network.NetworkImpl;
import com.tenio.core.network.StreamEndpoint;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoderImpl;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoderImpl;
import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.inbound.policy.RequestPolicy;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.zero.engine.manager.DatagramChannelManager;
import com.tenio.core.network.zero.engine.reader.policy.DatagramPacketPolicy;
import com.tenio.core.network.zero.engine.reader.policy.DefaultDatagramPacketPolicy;
import com.tenio.core.recovery.DefaultRecoveryManager;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.scheduler.ScheduledJobs;
import com.tenio.core.scheduler.job.MaintenanceJob;
import com.tenio.core.scheduler.job.MetricReportJob;
import com.tenio.core.scheduler.job.PerformanceJob;
import com.tenio.core.server.core.ZeroProcessor;
import com.tenio.core.server.core.ZeroProcessorImpl;
import com.tenio.core.server.session.PlayerLifecycleManager;
import com.tenio.core.server.setting.ConfigurationAssessment;
import com.tenio.core.transport.api.DatagramListenerProviders;
import com.tenio.core.transport.api.MessageListenerProviders;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.awt.GraphicsEnvironment;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * This class manages the workflow of the current server. The instruction's orders are important,
 * event subscribes must be set last and all configuration values should be confirmed.
 */
public final class ServerImpl extends SystemLogger implements Server {

    private final EventManager eventManager;
    private final RoomManager roomManager;
    private final PlayerManager playerManager;
    private final PlayerLifecycleManager sessions = new PlayerLifecycleManager();
    private final ChannelManager channelManager;
    private final DatagramChannelManager datagramChannelManager;
    private final ZeroProcessor zeroProcessor;
    private final Network network;
    private final ServerApi serverApi;
    private final AtomicBoolean stopping;
    private final CountDownLatch stopped;
    private ScheduledJobs scheduledJobs;
    private RecoveryManager recoveryManager;
    private PerformanceHistory performanceHistory;
    private volatile StateReplication stateReplication;
    private ServerInspection inspection;
    private volatile ConnectionFilter connectionFilter;
    private ClientCommandManager clientCommandManager;
    private SystemCommandManager systemCommandManager;
    private Configuration configuration;
    private ConfiguredStreamListener configuredPrimaryListener;
    private Map<String, ConfiguredStreamListener> namedStreamListeners = Map.of();
    private ConfiguredMessageListener configuredMessageListener;
    private AdminWindow adminWindow;
    private long startedTime;
    private String serverName;

    private ServerImpl() {
        eventManager = EventManager.newInstance();
        roomManager = RoomManagerImpl.newInstance(eventManager);
        playerManager = PlayerManagerImpl.newInstance(eventManager);
        channelManager = ChannelManagerImpl.newInstance(eventManager);
        datagramChannelManager = DatagramChannelManager.newInstance();
        network = NetworkImpl.newInstance(eventManager);
        serverApi = ServerApiImpl.newInstance(this);
        zeroProcessor = ZeroProcessorImpl.newInstance(eventManager, serverApi, datagramChannelManager);
        stopping = new AtomicBoolean(false);
        stopped = new CountDownLatch(1);
    } // prevent creation manually

    /**
     * Preventing Singleton object instantiation from outside and creates multiple instance if two
     * thread access this method simultaneously.
     *
     * @return a new instance
     */
    public static Server getInstance() {
        return InstanceHolder.INSTANCE;
    }

    static <T extends Comparable<? super T>> String commandListing(Collection<T> commands) {
        return commandListing(commands, String::valueOf);
    }

    private static <T extends Comparable<? super T>> String commandListing(Collection<T> commands, Function<T, String> format) {
        var entries = new StringBuilder("[\n");
        if (commands.isEmpty()) {
            entries.append("<empty>\n");
        } else {
            commands.stream()
                    .sorted(Comparator.nullsLast(Comparator.naturalOrder()))
                    .forEach(command -> entries.append("  - ").append(format.apply(command)).append('\n'));
        }
        return entries.append(']').toString();
    }

    @Override
    public void start(BootstrapHandler bootstrapHandler, String[] params) throws Exception {
        start(bootstrapHandler, params, null);
    }

    @Override
    public void start(BootstrapHandler bootstrapHandler, String[] params, ConfigurationSource source) throws Exception {
        // record the started time
        startedTime = TimeUtility.currentTimeMillis();

        // create a new configuration instance
        Configuration configuration = bootstrapHandler.getConfigurationHandler().getConfiguration();
        if (configuration == null) {
            if (isInfoEnabled()) {
                info("CONFIGURATION", "No custom configuration class found. Use default configuration (DefaultCoreConfiguration).");
            }

            configuration = new DefaultCoreConfiguration();
        }

        var file = params == null || params.length == 0 ? null : params[0];
        if (source == null && (params != null && params.length > 1 || file != null && file.startsWith("-"))) {
            source = ConfigurationSource.readArguments(params, configuration.getClass().getClassLoader());
        }

        if (source == null) {
            configuration.load(file);
        } else if (configuration instanceof CoreConfiguration core) {
            core.loadPrepared(source.path(), source);
        } else {
            if (source.hasOverrides() || source.hasNamedProviders()) {
                throw new IllegalArgumentException("TenIO overrides and named transport plans require CoreConfiguration");
            }
            configuration.load(source.path());
        }

        if (source != null && source.hasNamedProviders()
                && (!(configuration instanceof CoreConfiguration core)
                    || !core.hasNamedTransportPlan()
                    || !core.configuredStreams().equals(source.streamListeners()))) {
            throw new IllegalArgumentException("The prepared stream provider plan was not loaded");
        }

        if (source != null && source.datagramListener().isPresent()
                && (!(configuration instanceof CoreConfiguration core)
                    || !core.configuredDatagram().equals(source.datagramListener()))) {
            throw new IllegalArgumentException("The prepared datagram provider plan was not loaded");
        }
        if (source != null && source.messageListener().isPresent()
                && (!(configuration instanceof CoreConfiguration core)
                    || !core.configuredMessage().equals(source.messageListener()))) {
            throw new IllegalArgumentException("The prepared message provider plan was not loaded");
        }
        if (configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan()) {
            var message = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET);
            var messagePlan = core.configuredMessage().orElse(null);
            if ((message == null) != (messagePlan == null)
                    || (messagePlan != null && (message.port() != messagePlan.config().port()
                        || !configuration.getString(CoreConfigurationType.SERVER_ADDRESS)
                            .equals(messagePlan.config().bindAddress())))) {
                throw new IllegalArgumentException("Prepared message configuration changed before startup");
            }
            var datagram = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_UDP);
            var plan = core.configuredDatagram().orElse(null);
            if ((datagram == null) != (plan == null)
                    || (plan != null && (!plan.name().equals(datagram.name())
                        || datagram.port() != plan.settings().config().port()
                        || !configuration.getString(CoreConfigurationType.SERVER_ADDRESS)
                            .equals(plan.settings().config().bindAddress())))) {
                throw new IllegalArgumentException("Prepared datagram configuration changed before startup");
            }
        }

        // verify profile
        var selectedProfiles = bootstrapHandler.getActiveProfiles();
        if (selectedProfiles != null
                && !selectedProfiles.isEmpty()
                && !selectedProfiles.equals(ProfileSelection.parseRequired(configuration.getString(CoreConfigurationType.PROFILE)))) {
            throw new IllegalStateException("Configuration profiles changed after bootstrap selection");
        }

        var namedConfiguration = configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan()
                ? core : null;
        var transportSelection = namedConfiguration == null ? resolveTcpTransportSelection(configuration) : null;
        namedStreamListeners = namedConfiguration == null
                ? Map.of() : namedStreamSettings(namedConfiguration);
        configuredPrimaryListener = namedConfiguration == null
                && !transportSelection.replacesPrimaryTcp()
                && configuration.get(CoreConfigurationType.NETWORK_TCP) != null
                    ? configuredStreamSettings(configuration, transportSelection) : null;

        configuredMessageListener = configuredMessageSettings(configuration);

        // Put the current configurations to the logger
        if (isInfoEnabled()) {
            var rendered = configuration.toString();
            info("CONFIGURATION", source == null ? rendered : source.formatStartupLog(rendered));
        }

        this.configuration = configuration;

        serverName = configuration.getString(CoreConfigurationType.SERVER_NAME);

        if (isInfoEnabled()) {
            info(serverName, "STATE", "STARTING");
        }

        // subscribing for processes and handlers
        zeroProcessor.subscribe(!namedStreamListeners.isEmpty()
                || configuration.get(CoreConfigurationType.NETWORK_TCP) != null
                || configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET) != null,
                configuration.get(CoreConfigurationType.NETWORK_UDP) != null
        );

        bootstrapHandler.getEventHandler().initialize(eventManager);

        // collect all subscribers, listen all the events
        eventManager.subscribe();

        var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
        assessment.assess();
        if (((transportSelection != null && transportSelection.localStaged().isPresent())
                || configuredPrimaryListener != null || !namedStreamListeners.isEmpty())
                && (!eventManager.hasSubscriber(ServerEvent.SESSION_REQUEST_CONNECTION)
                || !eventManager.hasSubscriber(ServerEvent.SESSION_WILL_BE_CLOSED))) {
            throw new IllegalStateException("Stream listener requires Core login and close handlers");
        }

        setupCommands(bootstrapHandler.getClientCommandManager(), bootstrapHandler.getSystemCommandManager());
        setupEntitiesManagementService(configuration);
        setupNetworkService(configuration, bootstrapHandler, transportSelection);
        setupInternalProcessorService(configuration, bootstrapHandler);
        setupScheduledJobs(bootstrapHandler);
        var recoveryPolicy = bootstrapHandler.getBeanByClazz(RecoveryPolicy.class);
        if (recoveryPolicy != null) {
            recoveryManager = new DefaultRecoveryManager(recoveryPolicy, player -> serverApi.logout(player, ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.IDLE));
            zeroProcessor.configureRecovery(recoveryManager, recoveryPolicy);
            scheduledJobs.registerInterval("EXPIRE_RECOVERY_WINDOWS", recoveryManager::expire, 1);
        }

        new ServerExtensionPointLogger().log(configuration, bootstrapHandler, clientCommandManager);

        // admin monitoring tools
        var profiles = bootstrapHandler.getActiveProfiles();
        var sessionManager = network.getConnectionManager();
        if (clientCommandManager != null && clientCommandManager.hasLimits()) {
            sessionManager.onConnectionRemoved(clientCommandManager::releaseConnection);
        }
        boolean historyEnabled = profiles != null && profiles.contains(CoreConstant.HISTORY_PROFILE);
        boolean monitorEnabled = profiles != null && profiles.contains(CoreConstant.MONITOR_PROFILE);
        boolean windowEnabled = monitorEnabled && !GraphicsEnvironment.isHeadless();
        var performance = bootstrapHandler.getBeanByClazz(PerformanceJob.class);
        if (clientCommandManager != null && (monitorEnabled || performance != null)) {
            clientCommandManager.enableExecutionMonitoring();
        }
        if (performance != null) {
            performanceHistory = new PerformanceHistory(Path.of("logs", "performance"), windowEnabled);
            performance.configure(this, network, performanceHistory);
        }
        if (monitorEnabled || historyEnabled || performanceHistory != null) {
            inspection = new ServerInspection(this, network, monitorEnabled);
            if (monitorEnabled) {
                sessionManager.enableQueueMonitoring();
            }
            if (historyEnabled) {
                var history = windowEnabled ? new OperationalHistory(CoreConstant.DEFAULT_OPERATIONAL_HISTORY_CAPACITY)
                        : OperationalHistory.toFile(Path.of("logs", "history"));
                sessionManager.setOperationalHistory(history);
                if (history.file() != null && isInfoEnabled()) {
                    info("HISTORY", "Writing operational history to ", history.file().toAbsolutePath());
                }
            }
        }

        initializeServices();
        startServices();

        // now it can be able to accept connections
        network.activate();
        zeroProcessor.activate();

        // it should wait for a while to let everything settles down
        int servicesTakeTime = Math.max(network.getMaximumStartingTimeInMilliseconds(), zeroProcessor.getMaximumStartingTimeInMilliseconds());
        int totalWaitingTime = servicesTakeTime + CoreConstant.DELAY_BEFORE_SERVER_IS_READY_IN_MILLISECONDS;
        Thread.sleep(totalWaitingTime);

        if (namedConfiguration != null) {
            startNamedStreams();
        } else {
            startConfiguredTcpTransport(transportSelection);
        }

        if (isInfoEnabled()) {
            info(serverName, "STATE", "RUNNING");
        }

        // emit "server initialization" event
        eventManager.emit(ServerEvent.SERVER_INITIALIZATION, serverName);

        // show admin tool when enabled
        if (windowEnabled) {
            adminWindow = new AdminWindow("[TenIO] Monitoring | " + serverName, inspection::query, (command, output) -> {
                var manager = bootstrapHandler.getSystemCommandManager();
                if (manager == null || manager.getHandler(command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT)) == null) {
                    return false;
                }
                manager.invoke(command, output);
                return true;
            }, performanceHistory);
        }

        // keep the application alive
        startLifecycleThread();
    }

    /**
     * Resolves the historical unversioned fixture selector, never a named provider plan.
     * @param configuration raw fixture configuration
     * @return legacy selection
     */
    static TcpTransportSelection resolveTcpTransportSelection(Configuration configuration) {
        if (configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan()) {
            throw new IllegalArgumentException("Named configuration cannot use a raw TCP transport selector");
        }
        var selection = TcpTransportSelection.parse(
                configuration.getString(LegacyProviderConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
        if (selection.localStaged().isPresent()) {
            var tcp = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_TCP);
            var ws = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET);
            var udp = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_UDP);
            var http = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);
            if (selection.replacesPrimaryTcp()) {
                selection.validateReplacementListeners(
                        configuration.getString(CoreConfigurationType.SERVER_ADDRESS), portOf(tcp),
                        udp == null ? -1 : udp.port(), udp == null ? 0 : udp.cacheSize(),
                        udp == null ? 0 : configuration.getInt(LegacyProviderConfigurationType.WORKER_SOCKET_READER),
                        udp == null ? 0 : configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_SOCKET_READER_BUFFER_SIZE),
                        http == null ? -1 : http.port(), ws == null ? -1 : ws.port());
            } else {
                selection.validateListeners(tcp != null, portOf(tcp), portOf(ws), portOf(udp), portOf(http));
            }
        }
        if (selection.usesConfiguredNio() || (configuration.get(CoreConfigurationType.NETWORK_TCP) != null
                && !selection.replacesPrimaryTcp())) {
            if (!(configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan())) {
                configuredNioSettings(configuration, selection);
            }
        }
        return selection;
    }

    private static ConfiguredNioTcpSettings configuredNioSettings(Configuration configuration,
            TcpTransportSelection selection) {
        var tcp = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_TCP);
        var udp = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_UDP);
        var ws = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET);
        var http = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);
        int readBuffer = configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_SOCKET_READER_BUFFER_SIZE);
        if (tcp == null || (ws != null && ws.port() == tcp.port()) || (http != null && http.port() == tcp.port())) {
            throw new IllegalArgumentException("Configured NIO requires a distinct fixed TCP stream endpoint");
        }
        if (udp != null) {
            var provider = DatagramListenerProviders.discover(configuration.getClass().getClassLoader())
                    .get("nio-udp");
            if (provider == null) {
                throw new IllegalArgumentException("Default datagram provider not installed");
            }
            new ConfiguredDatagramListener(provider,
                    new TransportServerConfig(configuration.getString(CoreConfigurationType.SERVER_ADDRESS),
                            udp.port(), Map.of("reader-workers", Integer.toString(
                                configuration.getInt(LegacyProviderConfigurationType.WORKER_SOCKET_READER)),
                                "cache-size", Integer.toString(udp.cacheSize()))), readBuffer);
        }
        return new ConfiguredNioTcpSettings(configuration.getString(CoreConfigurationType.SERVER_ADDRESS),
                tcp.port(), selection.usesConfiguredNio() ? selection.primaryCapacity()
                        : ConfiguredNioTcpSettings.DEFAULT_CONNECTIONS,
                configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_SOCKET_ACCEPTOR_BUFFER_SIZE), readBuffer,
                configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_SOCKET_WRITER_BUFFER_SIZE));
    }

    private static ConfiguredStreamListener configuredStreamSettings(Configuration configuration,
            TcpTransportSelection selection) {
        // Old unversioned test configuration selects the explicit NIO default.
        var raw = configuredNioSettings(configuration, selection);
        var registry = TransportProviders.discover(configuration.getClass().getClassLoader());
        return new ConfiguredStreamListener(TransportProviders.requireDrainableStream(registry, "nio-tcp"),
                raw.transportConfig(), raw.maxConnections());
    }

    /**
     * Validates the prepared named Stream plans, without interpreting a historical socket slot.
     * @param configuration loaded named XML configuration
     * @return exact provider plans indexed by unique listener name
     * @since 2.0.0
     */
    static Map<String, ConfiguredStreamListener> namedStreamSettings(
            CoreConfiguration configuration) {
        if (!configuration.hasNamedTransportPlan()) {
            throw new IllegalArgumentException("Expected a named provider plan");
        }
        for (var key : LegacyProviderConfigurationType.values()) {
            if (configuration.get(key) != null) {
                throw new IllegalArgumentException("Named providers cannot use " + key.getValue() + ". "
                        + "See docs/configuration-overrides.md.");
            }
        }
        if (configuration.get(CoreConfigurationType.NETWORK_TCP) != null) {
            throw new IllegalArgumentException(
                    "Named Stream plans cannot use a historical socket slot");
        }
        var plans = configuration.configuredStreams();
        var message = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET);
        var http = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);
        var ports = new HashSet<Integer>();
        for (var entry : plans.entrySet()) {
            var listener = entry.getValue();
            int port = listener.config().port();
            if (!ports.add(port) || (message != null && message.port() == port)
                    || (http != null && http.port() == port)
                    || !configuration.getString(CoreConfigurationType.SERVER_ADDRESS)
                        .equals(listener.config().bindAddress())) {
                throw new IllegalArgumentException(
                        "Prepared Stream configuration changed: " + entry.getKey());
            }
        }
        if (configuration.configuredDatagram()
                .filter(plan -> !plans.containsKey(plan.streamName())).isPresent()) {
            throw new IllegalArgumentException(
                    "Prepared Datagram companion does not name an active Stream listener");
        }
        return plans;
    }

    /**
     * Resolves the selected Message provider before any network service is initialized.
     * Raw fixture configuration is translated into the same validated plan; it never
     * selects a second socket implementation.
     *
     * @param configuration prepared server configuration
     * @return the configured Message listener, or null when disabled
     */
    static ConfiguredMessageListener configuredMessageSettings(Configuration configuration) {
        if (configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan()) {
            return core.configuredMessage().orElse(null);
        }
        var socket = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET);
        if (socket == null) {
            return null;
        }
        var stream = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_TCP);
        var http = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);
        if (socket.port() == portOf(stream) || socket.port() == portOf(http)) {
            throw new IllegalArgumentException("Message fixture requires a distinct fixed endpoint");
        }
        var provider = MessageListenerProviders.discover(configuration.getClass().getClassLoader())
                .get("netty-websocket");
        if (provider == null) {
            throw new IllegalArgumentException("Default message provider not installed");
        }
        var options = Map.of(
                "producer-workers", Integer.toString(
                        configuration.getInt(LegacyProviderConfigurationType.WORKER_WEBSOCKET_PRODUCER)),
                "consumer-workers", Integer.toString(
                        configuration.getInt(LegacyProviderConfigurationType.WORKER_WEBSOCKET_CONSUMER)),
                "sender-buffer-size", Integer.toString(
                        configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_WEBSOCKET_SENDER_BUFFER_SIZE)),
                "receiver-buffer-size", Integer.toString(
                        configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_WEBSOCKET_RECEIVER_BUFFER_SIZE)),
                "ssl", Boolean.toString(configuration.getBoolean(LegacyProviderConfigurationType.NETWORK_PROP_WEBSOCKET_USING_SSL)));
        return new ConfiguredMessageListener(provider, new TransportServerConfig(
                configuration.getString(CoreConfigurationType.SERVER_ADDRESS), socket.port(), options));
    }

    private static int portOf(SocketConfiguration socket) {
        return socket == null ? 0 : socket.port();
    }

    /**
     * Starts the complete prepared Stream topology without the historical pilot.
     * The network publishes application admission only after all named binds succeed.
     */
    void startNamedStreams() {
        if (namedStreamListeners.isEmpty()) {
            return;
        }
        try {
            if (stopping.get()) {
                throw new IllegalStateException("Core is stopping");
            }
            network.openNamedStreams(namedStreamListeners);
            for (var entry : namedStreamListeners.entrySet()) {
                var plan = entry.getValue();
                if (isInfoEnabled()) {
                    info("STREAM TRANSPORT", plan.provider().id() + " "
                            + new InetSocketAddress(plan.config().bindAddress(),
                                plan.config().port()) + " maxConnections="
                            + plan.maxConnections() + " name=" + entry.getKey());
                }
            }
        } catch (RuntimeException | Error failure) {
            abortStreamStartup(failure);
            throw failure;
        }
    }

    private void startPrimaryStream() {
        if (stopping.get()) {
            throw new IllegalStateException("Core is stopping");
        }
        var primary = configuredPrimaryListener;
        var route = network.openConfiguredStream(primary);
        var bound = route.localAddress().orElseThrow();
        var expected = new InetSocketAddress(primary.config().bindAddress(), primary.config().port());
        if (!expected.equals(bound) || stopping.get()) {
            throw new IllegalStateException("Configured stream listener did not become ready");
        }
        if (isInfoEnabled()) {
            info("STREAM TRANSPORT", primary.provider().id() + " " + bound
                    + " maxConnections=" + primary.maxConnections());
        }
    }

    private void abortStreamStartup(Throwable failure) {
        // No RUNNING notification or fallback after an explicitly requested bind fails.
        if (stopping.compareAndSet(false, true)) {
            try {
                shutdownServices();
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            } finally {
                stopped.countDown();
            }
        }
    }

    void startConfiguredTcpTransport(TcpTransportSelection selection) {
        var settings = selection.localStaged().orElse(null);
        boolean primaryConfigured = configuredPrimaryListener != null && !selection.replacesPrimaryTcp();
        if (settings == null && !primaryConfigured) {
            return;
        }
        try {
            if (stopping.get()) {
                throw new IllegalStateException("Core is stopping");
            }
            if (primaryConfigured) {
                startPrimaryStream();
                if (settings == null) {
                    return;
                }
            }
            // The unversioned migration fixture owns this explicitly requested pilot.
            var route = network.openLocalStreamPilot(settings);
            var address = route.localAddress().orElseThrow();
            if (!address.getAddress().isLoopbackAddress()
                    || address.getPort() != settings.port()) {
                throw new IllegalStateException("Configured staged TCP bound an unexpected address");
            }
            if (stopping.get()) {
                throw new IllegalStateException("Core stopped during configured TCP startup");
            }
            if (isInfoEnabled()) {
                info("TCP TRANSPORT", selection.modeName() + " " + address
                        + " maxConnections=" + settings.maxConnections());
            }
        } catch (RuntimeException failure) {
            abortStreamStartup(failure);
            throw failure;
        }
    }

    private void initializeServices() {
        network.initialize();
        zeroProcessor.initialize();
    }

    private void startServices() {
        network.start();
        zeroProcessor.start();
        try {
            if (scheduledJobs != null) {
                scheduledJobs.start();
            }
        } catch (RuntimeException exception) {
            shutdownServices();
            throw exception;
        }
    }

    private void setupCommands(ClientCommandManager clientCommandManager, SystemCommandManager systemCommandManager) {
        this.clientCommandManager = clientCommandManager;
        this.systemCommandManager = systemCommandManager;

        if (isInfoEnabled()) {
            info("SERVER COMMANDS", commandListing(
                    systemCommandManager == null ? Set.of() : systemCommandManager.getHandlers().keySet()));
            String clientListing = clientCommandManager == null
                    ? commandListing(Set.<Short>of())
                    : commandListing(clientCommandManager.getHandlers().keySet(),
                    code -> clientCommandManager.describeCommand(code, true));
            info("CLIENT COMMANDS", clientListing);
        }
    }

    private void setupEntitiesManagementService(Configuration configuration) {
        playerManager.configureMaxIdleTimeInSeconds(configuration.getInt(CoreConfigurationType.PROP_MAX_PLAYER_IDLE_TIME));
        roomManager.configureMaxRooms(configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_ROOMS));
    }

    private void setupNetworkService(Configuration configuration, BootstrapHandler bootstrapHandler,
                                     TcpTransportSelection transportSelection)
            throws IllegalArgumentException, SecurityException {
        var serverAddress = configuration.getString(CoreConfigurationType.SERVER_ADDRESS);
        var tcpSocketConfiguration = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_TCP);
        var udpChannelConfiguration = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_UDP);
        var webSocketConfiguration = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_WEBSOCKET);
        var httpConfiguration = (SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);
        int socketReaderWorkers = transportSelection == null ? 0
                : configuration.getInt(LegacyProviderConfigurationType.WORKER_SOCKET_READER);
        int socketReaderBufferSize = transportSelection == null ? 0
                : configuration.getInt(LegacyProviderConfigurationType.NETWORK_PROP_SOCKET_READER_BUFFER_SIZE);
        if (transportSelection != null && transportSelection.replacesPrimaryTcp()) {
            // Validate the actual values consumed here, including host-provided configuration objects.
            transportSelection.validateReplacementListeners(serverAddress,
                    portOf(tcpSocketConfiguration),
                    udpChannelConfiguration == null ? -1 : udpChannelConfiguration.port(),
                    udpChannelConfiguration == null ? 0 : udpChannelConfiguration.cacheSize(),
                    socketReaderWorkers, socketReaderBufferSize,
                    httpConfiguration == null ? -1 : httpConfiguration.port(),
                    webSocketConfiguration == null ? -1 : webSocketConfiguration.port());
        }

        ConnectionFilter connectionFilter = bootstrapHandler.getBeanByClazz(ConnectionFilter.class);
        if (connectionFilter == null) {
            connectionFilter = new DefaultConnectionFilter();
        }
        network.setConnectionFilterClass(
                connectionFilter,
                configuration.getInt(CoreConfigurationType.NETWORK_PROP_MAX_CONNECTIONS_PER_IP)
        );
        this.connectionFilter = connectionFilter;

        var servletMap = bootstrapHandler.getServletMap();
        if (transportSelection != null && transportSelection.replacesPrimaryTcp() && httpConfiguration != null) {
            network.setLocalReplacementHttpConfiguration(
                    CoreConstant.DEFAULT_NUMBER_HTTP_WORKERS, httpConfiguration.port(), servletMap);
        } else {
            network.setHttpConfiguration(
                    CoreConstant.DEFAULT_NUMBER_HTTP_WORKERS,
                    httpConfiguration != null ? httpConfiguration.port() : 0,
                    httpConfiguration != null ? servletMap : null
            );
        }

        if (transportSelection != null && tcpSocketConfiguration != null && !transportSelection.replacesPrimaryTcp()) {
            network.configurePrimaryNio(true);
        }
        network.setSocketAcceptorServerAddress(serverAddress);

        // The named datagram endpoint is resolved before binding any listener.
        if (configuration instanceof CoreConfiguration core && core.configuredDatagram().isPresent()) {
            network.configureDatagramListener(core.configuredDatagram().orElseThrow());
        }
        if (configuredMessageListener != null) {
            network.configureMessageListener(configuredMessageListener);
        }
        network.setSocketConfigurations(null, udpChannelConfiguration, null);

        if (transportSelection != null && udpChannelConfiguration != null) {
            datagramChannelManager.configureUdpPort(udpChannelConfiguration.port());
        }

        if (transportSelection != null) {
            network.setSocketReaderBufferSize(socketReaderBufferSize);
            network.setSocketReaderWorkers(socketReaderWorkers);
        }

        OutboundQueuePolicy outboundQueuePolicy = bootstrapHandler.getBeanByClazz(OutboundQueuePolicy.class);
        if (outboundQueuePolicy == null) {
            outboundQueuePolicy = new DefaultOutboundQueuePolicy();
        }
        network.setConnectionOutboundQueuePolicy(outboundQueuePolicy);
        network.setConnectionInboundQueueSize(configuration.getInt(CoreConfigurationType.PROP_MAX_CONNECTION_REQUEST_QUEUE_SIZE));
        network.setConnectionOutboundQueueSize(configuration.getInt(CoreConfigurationType.PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE));
        network.setConnectionSlowConsumingInboundQueueWarningThreshold(configuration.getInt(CoreConfigurationType.PROP_SLOW_CONSUMING_WARNING_CONNECTION_REQUEST_THRESHOLD));
        network.setConnectionSlowConsumingOutboundQueueWarningThreshold(configuration.getInt(CoreConfigurationType.PROP_SLOW_CONSUMING_WARNING_CONNECTION_RESPONSE_THRESHOLD));

        DatagramPacketPolicy datagramPacketPolicy = bootstrapHandler.getBeanByClazz(DatagramPacketPolicy.class);
        if (datagramPacketPolicy == null) {
            datagramPacketPolicy = new DefaultDatagramPacketPolicy();
        }
        network.setDatagramPacketPolicy(datagramPacketPolicy);

        network.setSessionMaxIdleTimeInSeconds(configuration.getInt(CoreConfigurationType.PROP_MAX_PLAYER_IDLE_TIME));

        BinaryPacketCompressor binaryPacketCompressor = bootstrapHandler.getBeanByClazz(BinaryPacketCompressor.class);
        BinaryPacketEncryptor binaryPacketEncryptor = bootstrapHandler.getBeanByClazz(BinaryPacketEncryptor.class);
        BinaryPacketEncoder binaryPacketEncoder = new BinaryPacketEncoderImpl();
        BinaryPacketDecoder binaryPacketDecoder = new BinaryPacketDecoderImpl();

        binaryPacketEncoder.setCompressionThresholdBytes(configuration.getInt(CoreConfigurationType.NETWORK_PROP_PACKET_COMPRESSION_THRESHOLD_BYTES));
        binaryPacketEncoder.setCompressor(binaryPacketCompressor);
        binaryPacketEncoder.setEncryptor(binaryPacketEncryptor);

        binaryPacketDecoder.setCompressor(binaryPacketCompressor);
        binaryPacketDecoder.setEncryptor(binaryPacketEncryptor);

        network.setPacketDecoder(binaryPacketDecoder);
        network.setPacketEncoder(binaryPacketEncoder);
    }

    private void setupInternalProcessorService(Configuration configuration, BootstrapHandler bootstrapHandler) {
        RequestPolicy requestPolicy = bootstrapHandler.getBeanByClazz(RequestPolicy.class);
        zeroProcessor.setRequestPolicy(requestPolicy);
        var commandPolicy = bootstrapHandler.getBeanByClazz(ClientCommandPolicy.class);
        if (commandPolicy != null) {
            zeroProcessor.configureClientCommands(clientCommandManager, commandPolicy);
        }
        boolean registeredCommands = clientCommandManager != null && !clientCommandManager.getHandlers().isEmpty();
        boolean commandMode = commandPolicy != null && registeredCommands;
        if (isInfoEnabled()) {
            info("CLIENT MESSAGE ROUTING",
                    commandMode
                            ? "COMMAND: ClientCommandPolicy -> ClientCommandHandler; EventReceivedMessageFromPlayer is"
                            + " disabled"
                            : "EVENT: EventReceivedMessageFromPlayer; automatic command routing is disabled");
            if (commandMode && eventManager.hasSubscriber(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER)) {
                info("CLIENT MESSAGE ROUTING WARNING",
                        "Both handlers are registered. COMMAND mode takes precedence; "
                                + "EventReceivedMessageFromPlayer will not receive gameplay messages");
            } else if (commandPolicy != null && !registeredCommands) {
                info("CLIENT MESSAGE ROUTING WARNING",
                        "No client commands are registered. EVENT mode remains active; the policy is not invoked");
            }
        }
        zeroProcessor.setMaxNumberPlayers(configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS));
        zeroProcessor.setConnectionManager(network.getConnectionManager());
        zeroProcessor.setPlayerLifecycleManager(sessions);
        zeroProcessor.setPlayerManager(playerManager);
        zeroProcessor.setThreadPoolSize(configuration.getInt(CoreConfigurationType.WORKER_PROCESSOR));
        zeroProcessor.setKeepPlayerOnDisconnection(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION));

        zeroProcessor.setNetworkReaderStatistic(network.getNetworkReaderStatistic());
        zeroProcessor.setNetworkWriterStatistic(network.getNetworkWriterStatistic());
    }

    private void setupScheduledJobs(BootstrapHandler bootstrapHandler) {
        scheduledJobs = bootstrapHandler.getScheduledJobs();
        var maintenance = bootstrapHandler.getBeanByClazz(MaintenanceJob.class);
        if (maintenance != null) {
            maintenance.configure(network.getConnectionManager(), configuration, scheduledJobs);
        }
        var metrics = bootstrapHandler.getBeanByClazz(MetricReportJob.class);
        if (metrics != null) {
            metrics.configure(network.getNetworkReaderStatistic(), network.getNetworkWriterStatistic());
        }
    }

    @Override
    public void shutdown() {
        if (!stopping.compareAndSet(false, true)) {
            return;
        }

        if (isInfoEnabled()) {
            info(serverName, "STATE", "STOPPING");
        }

        try {
            stopServer();
        } finally {
            stopped.countDown();
        }
    }

    Thread startLifecycleThread() {
        return Thread.ofPlatform().daemon(false).name("tenio-server-lifecycle").start(this::awaitShutdown);
    }

    private void awaitShutdown() {
        try {
            stopped.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void stopServer() {
        if (clientCommandManager != null) {
            clientCommandManager.stopDispatching();
        }
        // emit "server shutdown" event
        try {
            eventManager.emit(ServerEvent.SERVER_TEARDOWN, serverName);
        } finally {
            shutdownServices();
        }
        if (isInfoEnabled()) {
            info(serverName, "STATE", "STOPPED");
        }
    }

    private void shutdownServices() {
        if (adminWindow != null) {
            adminWindow.close();
        }
        if (scheduledJobs != null) {
            scheduledJobs.shutdown();
        }
        if (recoveryManager != null) {
            recoveryManager.close();
            recoveryManager = null;
        }
        if (performanceHistory != null) {
            performanceHistory.close();
            performanceHistory = null;
        }
        var directory = roomManager.getDirectory();
        if (directory != null) {
            directory.close();
        }
        if (stateReplication != null) {
            stateReplication.close();
            stateReplication = null;
        }
        network.shutdown();
        var sessionManager = network.getConnectionManager();
        if (sessionManager != null && sessionManager.getOperationalHistory() != null) {
            sessionManager.getOperationalHistory().close();
        }
        zeroProcessor.shutdown();
        sessions.shutdown(playerManager.getSnapshotPlayersList());
        if (clientCommandManager != null) {
            clientCommandManager.clear();
        }
        if (systemCommandManager != null) {
            systemCommandManager.shutdown();
        }
    }

    @Override
    public ServerApi getApi() {
        return serverApi;
    }

    @Override
    public ClientCommandManager getClientCommandManager() {
        return clientCommandManager;
    }

    @Override
    public EventManager getEventManager() {
        return eventManager;
    }

    @Override
    public PlayerManager getPlayerManager() {
        return playerManager;
    }

    @Override
    public RoomManager getRoomManager() {
        return roomManager;
    }

    @Override
    public ChannelManager getChannelManager() {
        return channelManager;
    }

    @Override
    public DatagramChannelManager getDatagramChannelManager() {
        return datagramChannelManager;
    }

    @Override
    public Configuration getConfiguration() {
        return configuration;
    }

    @Override
    public long getStartedTime() {
        return startedTime;
    }

    @Override
    public long getUptime() {
        return TimeUtility.currentTimeMillis() - startedTime;
    }

    @Override
    public ConnectionFilter getConnectionFilter() {
        return connectionFilter;
    }

    @Override
    public ServerInspection getInspection() {
        return inspection;
    }

    @Override
    public void write(Response response, boolean markedAsLast) {
        if (!(response instanceof ResponseImpl implementation)) {
            throw new IllegalArgumentException("Outbound routing requires a runtime response builder");
        }
        implementation.prepareRecipients(this, markedAsLast);
        network.write(implementation, markedAsLast);
    }

    @Override
    public synchronized StateReplication enableStateReplication(int maximumEntities, int maximumBytes, int maximumSubscribers) {
        if (stateReplication != null) {
            throw new IllegalStateException("State replication already enabled");
        }
        stateReplication = new DefaultStateReplication(maximumEntities, maximumBytes, maximumSubscribers);
        return stateReplication;
    }

    @Override
    public StateReplication getStateReplication() {
        return stateReplication;
    }

    @Override
    public PerformanceHistory getPerformanceHistory() {
        return performanceHistory;
    }

    @Override
    public PlayerLifecycleManager getPlayerLifecycleManager() {
        return sessions;
    }

    @Override
    public ConnectionManager getConnectionManager() {
        return network.getConnectionManager();
    }

    @Override
    public RecoveryManager getRecoveryManager() {
        return recoveryManager;
    }

    /**
     * Initializes the server singleton lazily using class initialization.
     */
    private static final class InstanceHolder {
        private static final Server INSTANCE = new ServerImpl();
    }
}

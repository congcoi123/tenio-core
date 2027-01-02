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
import com.tenio.core.utility.Cleanup;
import com.tenio.core.admin.AdminWindow;
import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.admin.PerformanceHistory;
import com.tenio.core.admin.ServerInspection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.api.implement.RuntimeServerApi;
import com.tenio.core.entity.Player;
import com.tenio.core.bootstrap.BootstrapHandler;
import com.tenio.core.bootstrap.Bootstrapper;
import com.tenio.core.bootstrap.injector.ProfileSelection;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.CommandDispatcher;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.command.system.SystemCommandManager;
import com.tenio.core.configuration.ConfigurationSource;
import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.configuration.HttpServiceConfiguration;
import com.tenio.core.configuration.constant.CoreConstant;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.manager.ChannelManager;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.manager.RoomManager;
import com.tenio.core.entity.replication.StateReplication;
import com.tenio.core.entity.replication.implement.DefaultStateReplication;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.http.HttpConstants;
import com.tenio.core.network.Network;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.datagram.policy.DefaultDatagramPacketPolicy;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.implement.RuntimeResponse;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.recovery.DefaultRecoveryManager;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.scheduler.ScheduledJobs;
import com.tenio.core.scheduler.job.MaintenanceJob;
import com.tenio.core.scheduler.job.MetricReportJob;
import com.tenio.core.scheduler.job.PerformanceJob;
import com.tenio.core.server.core.ConnectionLifecycle;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.server.setting.ConfigurationAssessment;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import java.awt.GraphicsEnvironment;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * This class manages the workflow of the current server. The instruction's orders are important,
 * event subscribes must be set last and all configuration values should be confirmed.
 */
public final class Server extends SystemLogger {

    /**
     * Separate the command name from the rest of the input.
     */
    private static final int COMMAND_SPLIT_LIMIT = 2;

    /** Maximum combined wait for framework-managed shutdown drains. */
    private static final long SHUTDOWN_BUDGET_SECONDS = 10;

    private final EventManager eventManager;
    private ClusterActivation cluster;
    private final RoomManager roomManager;
    private final PlayerManager playerManager;
    private final PlayerLifecycleManager playerLifecycle;
    private final ChannelManager channelManager;
    private final DatagramChannelManager datagramChannelManager;
    private final ConnectionLifecycle connectionLifecycle;
    private final Network network;
    private final RuntimeServerApi serverApi;
    private final AtomicBoolean stopping;
    private final CountDownLatch stopped;
    private ScheduledJobs scheduledJobs;
    private DefaultRecoveryManager recoveryManager;
    private PerformanceHistory performanceHistory;
    private volatile StateReplication stateReplication;
    private ServerInspection inspection;
    private volatile ConnectionFilter connectionFilter;
    private ClientCommandManager clientCommandManager;
    private SystemCommandManager systemCommandManager;
    private Configuration configuration;
    private Map<String, ConfiguredStreamListener> namedStreamListeners;
    private Map<String, ConfiguredMessageListener> configuredMessageListeners;
    private AdminWindow adminWindow;
    private long startedTime;
    private String serverName;

    private Server() {
        this.playerLifecycle = new PlayerLifecycleManager();
        this.namedStreamListeners = Map.of();
        this.configuredMessageListeners = Map.of();
        eventManager = new EventManager();
        roomManager = new RoomManager(eventManager);
        playerManager = new PlayerManager(eventManager);
        channelManager = new ChannelManager(eventManager, playerManager);
        datagramChannelManager = new DatagramChannelManager();
        network = new Network(eventManager);
        serverApi = new RuntimeServerApi(this);
        connectionLifecycle = new ConnectionLifecycle(eventManager, serverApi, datagramChannelManager);
        stopping = new AtomicBoolean(false);
        stopped = new CountDownLatch(1);
    } // prevent creation manually

    /**
     * Returns the single runtime Server instance, initialized lazily by the holder class.
     *
     * @return the shared server instance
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

    /**
     * Starts the server bases on the configurations.
     *
     * @param bootstrapHandler a {@link BootstrapHandler} handles all processes concerning the DI
     *                         mechanism
     * @param params           a list of {@link String} arguments used by the boostrap
     * @throws Exception whenever any issue emerged
     * @see Bootstrapper
     */
    public void start(BootstrapHandler bootstrapHandler, String[] params) throws Exception {
        start(bootstrapHandler, params, null);
    }

    /**
     * Starts with XML already read by the application launcher.
     *
     * @param bootstrapHandler bootstrap handler holding this application's services
     * @param params application launch arguments
     * @param source configuration source and overrides
     * @throws Exception if the configuration cannot be loaded or startup fails
     */
    public void start(BootstrapHandler bootstrapHandler, String[] params, ConfigurationSource source) throws Exception {
        // record the started time
        startedTime = TimeUtility.currentTimeMillis();

        // create a new configuration instance
        Configuration configuration = bootstrapHandler.getConfigurationHandler().getConfiguration();
        if (configuration == null) {
            if (isInfoEnabled()) {
                info("CONFIGURATION", "No custom configuration class found. Use default configuration (CoreConfiguration).");
            }

            configuration = new CoreConfiguration();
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

        if (source != null && source.hasNamedProviders()
                && (!(configuration instanceof CoreConfiguration core)
                    || !core.configuredDatagrams().equals(source.datagramListeners()))) {
            throw new IllegalArgumentException("The prepared datagram provider plans were not loaded");
        }
        if (source != null && source.hasNamedProviders()
                && (!(configuration instanceof CoreConfiguration core)
                    || !core.configuredMessages().equals(source.messageListeners()))) {
            throw new IllegalArgumentException("The prepared message provider plans were not loaded");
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
        if (namedConfiguration != null) {
            namedStreamListeners = namedStreamSettings(namedConfiguration);
            configuredMessageListeners = namedConfiguration.configuredMessages();
        }

        // Put the current configurations to the logger
        if (isInfoEnabled()) {
            info("CONFIGURATION", ConfigurationSource.startupLog(configuration, source));
        }

        this.configuration = configuration;

        serverName = configuration.getString(CoreConfigurationType.SERVER_NAME);

        if (isInfoEnabled()) {
            info(serverName, "STATE", "STARTING");
        }

        // subscribing for processes and handlers
        connectionLifecycle.subscribe(!namedStreamListeners.isEmpty()
                || !configuredMessageListeners.isEmpty(),
                    namedConfiguration != null && !namedConfiguration.configuredDatagrams().isEmpty()
        );

        bootstrapHandler.getEventHandler().initialize(eventManager);

        // collect all subscribers, listen all the events
        eventManager.subscribe();

        var assessment = new ConfigurationAssessment(eventManager, configuration);
        assessment.assess();
                if (!namedStreamListeners.isEmpty()
                && (!eventManager.hasSubscriber(ServerEvent.CONNECTION_REQUESTED)
                || !eventManager.hasSubscriber(ServerEvent.CONNECTION_CLOSE_REQUESTED))) {
            throw new IllegalStateException("Stream listener requires Core login and close handlers");
        }

        setupCommands(bootstrapHandler.getClientCommandManager(), bootstrapHandler.getSystemCommandManager());
        if (systemCommandManager != null && configuration.get(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMIN_COMMANDS)
                != null) {
            systemCommandManager.setBackgroundCapacity(
                    configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMIN_COMMANDS));
        }
        setupEntitiesManagementService(configuration);
        setupNetworkService(configuration, bootstrapHandler);
        setupInternalProcessorService(configuration, bootstrapHandler);
        setupScheduledJobs(bootstrapHandler);
        var recoveryPolicy = bootstrapHandler.getBeanByClazz(RecoveryPolicy.class);
        if (recoveryPolicy != null) {
            recoveryManager = new DefaultRecoveryManager(recoveryPolicy, Clock.systemUTC(),
                    serverApi::expireRecoveryPlayer);
            connectionLifecycle.configureRecovery(recoveryManager, recoveryPolicy);
            scheduledJobs.registerMaintenance("EXPIRE_RECOVERY_WINDOWS", recoveryManager::expire, 1, 1);
        }

        new ServerExtensionPointLogger().log(configuration, bootstrapHandler, clientCommandManager);

        // admin monitoring tools
        var profiles = bootstrapHandler.getActiveProfiles();
        var connectionManager = network.getConnectionManager();
        if (clientCommandManager != null && clientCommandManager.hasLimits()) {
            connectionManager.onConnectionRemoved(clientCommandManager::releaseConnection);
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
                connectionManager.enableQueueMonitoring();
            }
            if (historyEnabled) {
                var history = windowEnabled ? new OperationalHistory(CoreConstant.DEFAULT_OPERATIONAL_HISTORY_CAPACITY)
                        : OperationalHistory.toFile(Path.of("logs", "history"));
                connectionManager.setOperationalHistory(history);
                if (history.file() != null && isInfoEnabled()) {
                    info("HISTORY", "Writing operational history to ", history.file().toAbsolutePath());
                }
            }
        }

        try {
            cluster = configuration instanceof CoreConfiguration settings
                    ? ClusterActivation.prepare(settings.clusterConfiguration(), bootstrapHandler) : null;
            if (cluster != null) {
                cluster.start();
            }
            initializeServices();
            startServices();

            // now it can be able to accept connections
            connectionLifecycle.activate();
            network.activate();

            // it should wait for a while to let everything settles down
            int servicesTakeTime = Math.max(network.getMaximumStartingTimeInMilliseconds(), connectionLifecycle.getMaximumStartingTimeInMilliseconds());
            int totalWaitingTime = servicesTakeTime + CoreConstant.DELAY_BEFORE_SERVER_IS_READY_IN_MILLISECONDS;
            Thread.sleep(totalWaitingTime);

            if (namedConfiguration != null) {
                startNamedStreams();
            }
            eventManager.emit(ServerEvent.SERVER_INITIALIZATION, serverName);
            if (cluster != null) {
                cluster.ready();
            }
        } catch (InterruptedException | RuntimeException | Error failure) {
            abortStartup(failure);
            throw failure;
        }

        if (isInfoEnabled()) {
            info(serverName, "STATE", "RUNNING");
        }

        // show admin tool when enabled
        if (windowEnabled) {
            adminWindow = new AdminWindow("[TenIO] Monitoring | " + serverName, inspection::query, (command, output) -> {
                var manager = bootstrapHandler.getSystemCommandManager();
                if (manager == null || manager.getHandler(command.split("\\s+", COMMAND_SPLIT_LIMIT)[0].toLowerCase(Locale.ROOT)) == null) {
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
        var plans = configuration.configuredStreams();
        var http = (HttpServiceConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);
        var ports = new HashSet<Integer>();
        for (var entry : plans.entrySet()) {
            var listener = entry.getValue();
            int port = listener.config().port();
            if (!ports.add(port) || (http != null && http.port() == port)
                    || !configuration.getString(CoreConfigurationType.SERVER_ADDRESS)
                        .equals(listener.config().bindAddress())) {
                throw new IllegalArgumentException(
                        "Prepared Stream configuration changed: " + entry.getKey());
            }
        }
        for (var entry : configuration.configuredMessages().entrySet()) {
            var message = entry.getValue().config();
            if (!ports.add(message.port()) || message.port() == portOf(http)
                    || !configuration.getString(CoreConfigurationType.SERVER_ADDRESS)
                        .equals(message.bindAddress())) {
                throw new IllegalArgumentException("Prepared Message configuration changed: " + entry.getKey());
            }
        }
        var datagramPorts = new HashSet<Integer>();
        var reliableNames = new HashSet<>(plans.keySet());
        reliableNames.addAll(configuration.configuredMessages().keySet());
        var dependencies = new HashSet<String>();
        for (var entry : configuration.configuredDatagrams().entrySet()) {
            var plan = entry.getValue();
            if (!entry.getKey().equals(plan.name()) || !reliableNames.containsAll(plan.reliableNames())
                    || !datagramPorts.add(plan.settings().config().port())
                    || !configuration.getString(CoreConfigurationType.SERVER_ADDRESS)
                        .equals(plan.settings().config().bindAddress())
                    || plan.reliableNames().stream().anyMatch(name -> !dependencies.add(name))) {
                throw new IllegalArgumentException("Prepared Datagram configuration changed: " + entry.getKey());
            }
        }
        return plans;
    }

    private static int portOf(HttpServiceConfiguration socket) {
        return socket == null ? 0 : socket.port();
    }

    /**
     * Starts the complete prepared Stream topology as one admission unit.
     * The network publishes application admission only after all named binds succeed.
     */
    void startNamedStreams() {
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
            abortStartup(failure);
            throw failure;
        }
    }

    private void abortStartup(Throwable failure) {
        // No RUNNING notification or fallback after an explicitly requested bind fails.
        if (stopping.compareAndSet(false, true)) {
            try {
                long deadline = shutdownDeadline();
                var cleanup = new Cleanup(failure);
                if (cluster != null) {
                    cleanup.attempt(() -> cluster.abort(failure));
                }
                shutdownServices(cleanup, deadline);
            } finally {
                stopped.countDown();
            }
        }
    }

    private void initializeServices() {
        network.initialize();
        connectionLifecycle.initialize();
    }

    private void startServices() {
        network.start();
        connectionLifecycle.start();
        try {
            if (scheduledJobs != null) {
                scheduledJobs.start();
            }
        } catch (RuntimeException exception) {
            abortStartup(exception);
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
        playerManager.configurePlayerCapacity(configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS));
        playerManager.configureMaxIdleTimeInSeconds(configuration.getInt(CoreConfigurationType.PROP_MAX_PLAYER_IDLE_TIME));
        roomManager.configureMaxRooms(configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_ROOMS));
    }

    private void setupNetworkService(Configuration configuration, BootstrapHandler bootstrapHandler)
            throws IllegalArgumentException, SecurityException {
        var httpConfiguration = (HttpServiceConfiguration) configuration.get(CoreConfigurationType.NETWORK_HTTP);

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
        network.setHttpConfiguration(
                httpConfiguration != null ? httpConfiguration.factory() : null,
                HttpConstants.DEFAULT_NUMBER_HTTP_WORKERS,
                configuration.getString(CoreConfigurationType.SERVER_ADDRESS),
                httpConfiguration != null ? httpConfiguration.port() : 0,
                httpConfiguration != null ? servletMap : null
        );

        // The named datagram endpoint is resolved before binding any listener.
        if (configuration instanceof CoreConfiguration core && core.hasNamedTransportPlan()) {
            core.configuredDatagrams().values().forEach(network::configureDatagramListener);
            configuredMessageListeners.forEach(network::configureMessageListener);
        }
        OutboundQueuePolicy outboundQueuePolicy = bootstrapHandler.getBeanByClazz(OutboundQueuePolicy.class);
        if (outboundQueuePolicy == null) {
            outboundQueuePolicy = new DefaultOutboundQueuePolicy();
        }
        network.setConnectionOutboundQueuePolicy(outboundQueuePolicy);
        network.setConnectionOutboundQueueSize(configuration.getInt(CoreConfigurationType.PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE));

        if (configuration.get(CoreConfigurationType.PROP_MAX_CONNECTION_RESPONSE_QUEUE_BYTES) != null) {
            network.setConnectionOutboundQueueBytes(
                    configuration.getInt(CoreConfigurationType.PROP_MAX_CONNECTION_RESPONSE_QUEUE_BYTES));
        }

        if (configuration.get(CoreConfigurationType.PROP_RELIABLE_WRITE_TIMEOUT_SECONDS) != null
                && configuration.get(CoreConfigurationType.PROP_FINAL_RESPONSE_TIMEOUT_SECONDS) != null) {
            network.configureOutboundWriteDeadlines(
                    configuration.getInt(CoreConfigurationType.PROP_RELIABLE_WRITE_TIMEOUT_SECONDS),
                    configuration.getInt(CoreConfigurationType.PROP_FINAL_RESPONSE_TIMEOUT_SECONDS));
        }

        DatagramPacketPolicy datagramPacketPolicy = bootstrapHandler.getBeanByClazz(DatagramPacketPolicy.class);
        if (datagramPacketPolicy == null) {
            datagramPacketPolicy = new DefaultDatagramPacketPolicy();
        }
        network.setDatagramPacketPolicy(datagramPacketPolicy);

        network.setConnectionIdleTimeoutSeconds(configuration.getInt(CoreConfigurationType.PROP_MAX_PLAYER_IDLE_TIME));

        BinaryPacketCompressor binaryPacketCompressor = bootstrapHandler.getBeanByClazz(BinaryPacketCompressor.class);
        BinaryPacketEncryptor binaryPacketEncryptor = bootstrapHandler.getBeanByClazz(BinaryPacketEncryptor.class);
        BinaryPacketEncoder binaryPacketEncoder = new BinaryPacketEncoder();
        BinaryPacketDecoder binaryPacketDecoder = new BinaryPacketDecoder();

        binaryPacketEncoder.setCompressionThresholdBytes(configuration.getInt(CoreConfigurationType.NETWORK_PROP_PACKET_COMPRESSION_THRESHOLD_BYTES));
        binaryPacketEncoder.setCompressor(binaryPacketCompressor);
        binaryPacketEncoder.setEncryptor(binaryPacketEncryptor);

        binaryPacketDecoder.setCompressor(binaryPacketCompressor);
        binaryPacketDecoder.setEncryptor(binaryPacketEncryptor);
        boolean requireBounded = configuration.get(CoreConfigurationType.NETWORK_PROP_REQUIRE_BOUNDED_TRANSFORMS)
                != null && configuration.getBoolean(CoreConfigurationType.NETWORK_PROP_REQUIRE_BOUNDED_TRANSFORMS);
        int maximumDecodedBytes = configuration.get(CoreConfigurationType.NETWORK_PROP_MAX_DECODED_PACKET_BYTES)
                == null ? BinaryPacketDecoder.DEFAULT_MAX_DECODED_BYTES
                : configuration.getInt(CoreConfigurationType.NETWORK_PROP_MAX_DECODED_PACKET_BYTES);
        binaryPacketDecoder.configureDecodedLimit(maximumDecodedBytes, requireBounded);
        if (!requireBounded && isWarnEnabled()
                && ((binaryPacketCompressor != null && !(binaryPacketCompressor instanceof BinaryPacketCompressor.Bounded))
                || (binaryPacketEncryptor != null && !(binaryPacketEncryptor instanceof BinaryPacketEncryptor.Bounded)))) {
            warn("A legacy inbound packet transform can allocate output before the runtime checks its size");
        }

        if (configuration.get(CoreConfigurationType.NETWORK_PROP_MAX_STREAM_FRAME_BYTES) != null) {
            network.setMaximumStreamFrameBytes(
                    configuration.getInt(CoreConfigurationType.NETWORK_PROP_MAX_STREAM_FRAME_BYTES));
        }
        network.setPacketDecoder(binaryPacketDecoder);
        network.setPacketEncoder(binaryPacketEncoder);
    }

    private void setupInternalProcessorService(Configuration configuration, BootstrapHandler bootstrapHandler) {
        var commandPolicy = bootstrapHandler.getBeanByClazz(ClientCommandPolicy.class);
        connectionLifecycle.configureClientCommands(clientCommandManager, commandPolicy);
        connectionLifecycle.configureMailboxCapacities(
                configuration.get(CoreConfigurationType.PROP_MAX_PENDING_PLAYER_COMMANDS) == null
                        ? ClientCommandManager.DEFAULT_PLAYER_MAILBOX_CAPACITY
                        : configuration.getInt(CoreConfigurationType.PROP_MAX_PENDING_PLAYER_COMMANDS),
                configuration.get(CoreConfigurationType.PROP_MAX_PENDING_ROOM_COMMANDS) == null
                        ? ClientCommandManager.DEFAULT_ROOM_MAILBOX_CAPACITY
                        : configuration.getInt(CoreConfigurationType.PROP_MAX_PENDING_ROOM_COMMANDS));
        if (clientCommandManager != null) {
            clientCommandManager.configureExecutionCapacity(
                    configuration.get(CoreConfigurationType.PROP_MAX_PENDING_COMMANDS) == null
                            ? CommandDispatcher.DEFAULT_MAX_COMMANDS
                            : configuration.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMANDS),
                    configuration.get(CoreConfigurationType.PROP_MAX_CONCURRENT_COMMAND_LANES) == null
                            ? CommandDispatcher.DEFAULT_MAX_LANES
                            : configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_COMMAND_LANES));
        }
        if (clientCommandManager != null && configuration.get(CoreConfigurationType.PROP_MAX_PENDING_COMMAND_BYTES)
                != null) {
            clientCommandManager.configureMailboxBytes(
                    configuration.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMAND_BYTES));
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
        connectionLifecycle.setMaxNumberPlayers(configuration.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS));
        connectionLifecycle.setConnectionManager(network.getConnectionManager());
        connectionLifecycle.setPlayerLifecycleManager(playerLifecycle);
        connectionLifecycle.setPlayerManager(playerManager);
        connectionLifecycle.setAdmissionCapacity(configuration.get(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS) == null
                ? ConnectionLifecycle.DEFAULT_ADMISSION_CAPACITY
                : configuration.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS));
        connectionLifecycle.setKeepPlayerOnDisconnection(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION));

        connectionLifecycle.setNetworkReaderStatistic(network.getNetworkReaderStatistic());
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

    /**
     * Shuts down the server and closes all services.
     */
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
        long deadline = shutdownDeadline();
        var cleanup = new Cleanup();
        if (clientCommandManager != null) {
            cleanup.attempt(() -> clientCommandManager.stopDispatching(Duration.ofNanos(remainingShutdown(deadline))));
        }
        cleanup.attempt(() -> eventManager.emit(ServerEvent.SERVER_TEARDOWN, serverName));
        shutdownServices(cleanup, deadline);
        cleanup.finishUnchecked();
        if (isInfoEnabled()) {
            info(serverName, "STATE", "STOPPED");
        }
    }

    private static long shutdownDeadline() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(SHUTDOWN_BUDGET_SECONDS);
    }

    private static long remainingShutdown(long deadline) {
        return Math.max(0, deadline - System.nanoTime());
    }

    private void shutdownServices(Cleanup cleanup, long deadline) {
        if (cluster != null) {
            cleanup.attempt(cluster::close);
            cluster = null;
        }
        cleanup.attempt(() -> connectionLifecycle.shutdown(deadline));
        if (adminWindow != null) {
            cleanup.attempt(adminWindow::close);
        }
        if (scheduledJobs != null) {
            cleanup.attempt(scheduledJobs::shutdown);
        }
        if (recoveryManager != null) {
            cleanup.attempt(recoveryManager::close);
            recoveryManager = null;
        }
        if (performanceHistory != null) {
            cleanup.attempt(() -> performanceHistory.close(remainingShutdown(deadline)));
            performanceHistory = null;
        }
        cleanup.attempt(() -> {
            var directory = roomManager.getDirectory();
            if (directory != null) {
                directory.close();
            }
        });
        if (stateReplication != null) {
            cleanup.attempt(stateReplication::close);
            stateReplication = null;
        }
        cleanup.attempt(() -> network.shutdown(deadline));
        cleanup.attempt(() -> {
            var connectionManager = network.getConnectionManager();
            if (connectionManager != null && connectionManager.getOperationalHistory() != null) {
                connectionManager.getOperationalHistory().close(remainingShutdown(deadline));
            }
        });
        cleanup.attempt(() -> playerLifecycle.shutdown(playerManager.getSnapshotPlayersList()));
        if (clientCommandManager != null) {
            cleanup.attempt(clientCommandManager::clear);
        }
        if (systemCommandManager != null) {
            cleanup.attempt(() -> systemCommandManager.shutdown(remainingShutdown(deadline)));
        }
    }

    /**
     * Retrieves a server APIs object which provides all supporting APIs on the server.
     *
     * @return an instance of {@link ServerApi}
     */
    public ServerApi getApi() {
        return serverApi;
    }

    /**
     * Retires an idle Player candidate only if its detached grace period still qualifies.
     *
     * @param player candidate from the maintenance scan
     */
    public void expireIdlePlayer(Player player) {
        serverApi.expireIdlePlayer(player);
    }

    /**
     * Revalidates a room selected by the idle scanner before retiring it.
     *
     * @param room candidate from the scanner snapshot
     */
    public void removeIdleRoom(Room room) {
        serverApi.removeIdleRoom(room);
    }

    /**
     * Retrieves a management object of self-defined user commands.
     *
     * @return an instance of {@link ClientCommandManager}
     * @since 0.5.0
     */
    public ClientCommandManager getClientCommandManager() {
        return clientCommandManager;
    }

    /**
     * Retrieves an event manager object which manages all events supporting on the server.
     *
     * @return an instance of {@link EventManager}
     */
    public EventManager getEventManager() {
        return eventManager;
    }

    /**
     * Retrieves a player manager object which manages all players on the server.
     *
     * @return an instance of {@link PlayerManager}
     */
    public PlayerManager getPlayerManager() {
        return playerManager;
    }

    /**
     * Retrieves a room manager object which manages all rooms on the server.
     *
     * @return an instance of {@link RoomManager}
     */
    public RoomManager getRoomManager() {
        return roomManager;
    }

    /**
     * Retrieves a channel manager object which manages channels.
     *
     * @return an instance of {@link ChannelManager}
     * @since 0.6.3
     */
    public ChannelManager getChannelManager() {
        return channelManager;
    }

    /**
     * Returns the manager that issues Datagram routing identifiers.
     *
     * @return an instance of {@link DatagramChannelManager}
     */
    public DatagramChannelManager getDatagramChannelManager() {
        return datagramChannelManager;
    }

    /**
     * Retrieves the current server's configuration.
     *
     * @return the current {@link Configuration} of server
     * @since 0.4.0
     */
    public Configuration getConfiguration() {
        return configuration;
    }

    /**
     * Retrieves the time when server starts in milliseconds.
     *
     * @return started time in milliseconds
     */
    public long getStartedTime() {
        return startedTime;
    }

    /**
     * Retrieves the current uptime of server in milliseconds.
     *
     * @return the current server's uptime in milliseconds
     */
    public long getUptime() {
        return TimeUtility.currentTimeMillis() - startedTime;
    }

    /**
     * Returns the active reliable connection filter.
     *
     * @return the configured incoming connection filter, or null if unavailable
     */
    public ConnectionFilter getConnectionFilter() {
        return connectionFilter;
    }

    /**
     * Available when the local admin window or operational history is enabled.
     *
     * @return the local server inspector, or null if inspection is unavailable
     */
    public ServerInspection getInspection() {
        return inspection;
    }

    /**
     * Resolves a runtime-owned response and passes its internal dispatch view to the network.
     * Application handlers normally call their logical or connection response builder directly.
     *
     * @param response runtime-created response builder
     * @param markedAsLast whether only explicitly addressed reliable connections are allowed
     * @throws IllegalArgumentException if the response is not a runtime-owned builder
     * @throws IllegalStateException if a final write has logical or Datagram-only targets
     * @since 2.0.0
     */
    public void write(Response response, boolean markedAsLast) {
        if (!(response instanceof RuntimeResponse implementation)) {
            throw new IllegalArgumentException("Outbound routing requires a runtime response builder");
        }
        implementation.prepareRecipients(this, markedAsLast);
        network.write(implementation, markedAsLast);
    }

    /**
     * Enables explicitly replicated state during startup; never copies existing property maps.
     *
     * @param maximumEntities maximum number of replicated entities
     * @param maximumBytes maximum size of a stored state in bytes
     * @param maximumSubscribers maximum number of subscriptions
     * @return the configured replication service
     */
    public synchronized StateReplication enableStateReplication(int maximumEntities, int maximumBytes, int maximumSubscribers) {
        if (stateReplication != null) {
            throw new IllegalStateException("State replication already enabled");
        }
        stateReplication = new DefaultStateReplication(maximumEntities, maximumBytes, maximumSubscribers);
        return stateReplication;
    }

    /**
     * Gets the configured state replication service.
     *
     * @return enabled replication service, or null
     */
    public StateReplication getStateReplication() {
        return stateReplication;
    }

    /**
     * Gets the configured performance recorder.
     *
     * @return optional persistent performance recorder, or null when disabled
     */
    public PerformanceHistory getPerformanceHistory() {
        return performanceHistory;
    }

    /**
     * Returns the internal runtime authority for authenticated player incarnations.
     *
     * @return the player lifecycle manager
     * @since 2.0.0
     */
    public PlayerLifecycleManager getPlayerLifecycleManager() {
        return playerLifecycle;
    }

    /**
     * Returns the physical connection manager used by the active network runtime.
     *
     * @return physical connection manager, or null before network initialization
     */
    public ConnectionManager getConnectionManager() {
        return network.getConnectionManager();
    }

    /**
     * Returns the optional recovery authority configured through a RecoveryPolicy bean.
     *
     * @return authority, or null when recovery is not enabled
     */
    public RecoveryManager getRecoveryManager() {
        return recoveryManager;
    }

    /**
     * Initializes the server singleton lazily using class initialization.
     */
    private static final class InstanceHolder {
        private static final Server INSTANCE = new Server();
    }
}

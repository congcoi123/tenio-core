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

package com.tenio.core.network;

import com.tenio.core.configuration.NamedDatagramPlan;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ServiceRuntimeException;
import com.tenio.core.http.HttpService;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.connection.manager.ConnectionManagerImpl;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.ingress.implement.DatagramIoHandlerImpl;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.api.BoundDatagramListener;
import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import jakarta.servlet.http.HttpServlet;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The implementation for network service.
 *
 * @see Network
 */
public final class NetworkImpl extends AbstractManager implements Network {

    /**
     * Maximum wait for a candidate listener to start or roll back.
     */
    private static final long START_STOP_TIMEOUT_SECONDS = 6;

    /**
     * Maximum wait for normal listener shutdown.
     */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 8;

    /**
     * Highest valid listener port.
     */
    private static final int MAX_LISTENER_PORT = 65_535;

    private final ConnectionManager connectionManager;
    private final NetworkReaderStatistic networkReaderStatistic;
    private final NetworkWriterStatistic networkWriterStatistic;
    private final Map<String, BoundDatagramListener> datagramServers;
    private final Map<String, NamedDatagramPlan> configuredDatagrams;
    private final Map<String, DatagramAssociationScope> datagramScopes;
    private final Map<String, DatagramAssociationScope> reliableScopes;
    private final Map<String, ConfiguredMessageListener> configuredMessages;
    private final Map<String, BoundMessageListener> messageServers;
    private final AtomicBoolean namedStreamAdmission;
    private HttpService httpService;
    private boolean initialized;
    private DatagramPacketPolicy datagramPolicy;
    private volatile Map<String, MessageEndpoint> messageEndpoints = Map.of();
    private BinaryPacketEncoder stagedEncoder;
    private BinaryPacketDecoder stagedDecoder;
    private boolean stagingReady;
    private boolean stagingShutdown;
    private volatile Map<String, StreamEndpoint> namedStreams = Map.of();
    private volatile List<OutboundEndpoint> outboundEndpoints = List.of();

    private NetworkImpl(EventManager eventManager) {
        super(eventManager);
        initialized = false;
        connectionManager = ConnectionManagerImpl.newInstance(eventManager);
        networkReaderStatistic = NetworkReaderStatistic.newInstance();
        networkWriterStatistic = NetworkWriterStatistic.newInstance();
        datagramServers = new LinkedHashMap<>();
        configuredDatagrams = new LinkedHashMap<>();
        datagramScopes = new LinkedHashMap<>();
        reliableScopes = new LinkedHashMap<>();
        configuredMessages = new LinkedHashMap<>();
        messageServers = new LinkedHashMap<>();
        namedStreamAdmission = new AtomicBoolean();
    }

    /**
     * Creates a new instance of the network service.
     *
     * @param eventManager the instance of {@link EventManager}
     * @return a new instance of {@link Network}
     */
    public static Network newInstance(EventManager eventManager) {
        return new NetworkImpl(eventManager);
    }

    @Override
    public void initialize() {
        if (httpService != null) {
            try {
                httpService.initialize();
            } catch (RuntimeException | Error failure) {
                try {
                    httpService.shutdown();
                } catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) {
                        failure.addSuppressed(cleanup);
                    }
                }
                throw failure;
            }
        }
        initialized = true;
    }

    @Override
    public void start() {
        try {
            startDatagramListeners();
            startConfiguredMessage();
            if (httpService != null) {
                httpService.start();
            }
        } catch (RuntimeException | Error failure) {
            stopConfiguredMessage();
            stopDatagramListeners();
            throw failure;
        }
    }

    @Override
    public void shutdown() {
        if (!initialized) {
            return;
        }
        attemptToShutdown();
    }

    @Override
    public synchronized void activate() {
        if (httpService != null) {
            httpService.activate();
        }
        for (var entry : messageServers.entrySet()) {
            entry.getValue().activate();
            var plan = configuredMessages.get(entry.getKey());
            if (isInfoEnabled()) {
                info("MESSAGE", buildgen(plan.provider().id(), " at ",
                    plan.config().bindAddress(), ":", plan.config().port(), " name=", entry.getKey()));
            }
        }
        for (var entry : datagramServers.entrySet()) {
            entry.getValue().activate();
            var scope = datagramScopes.get(entry.getKey());
            if (scope != null) {
                scope.activate();
            }
        }
        stagingReady = initialized && !stagingShutdown;
    }

    @Override
    public synchronized void openNamedStreams(Map<String, ConfiguredStreamListener> listeners) {
        if (!stagingReady || stagingShutdown || stagedEncoder == null || stagedDecoder == null
            || namedStreamAdmission.get() || !namedStreams.isEmpty()) {
            throw new IllegalStateException(
                "Named Stream topology cannot start in the current network lifecycle");
        }
        if (!listeners.isEmpty() && (!eventManager.hasSubscriber(ServerEvent.CONNECTION_REQUESTED)
            || !eventManager.hasSubscriber(ServerEvent.CONNECTION_CLOSE_REQUESTED))) {
            throw new IllegalStateException("Configured stream requires Core login and close handlers");
        }
        var opened = new LinkedHashMap<String, StreamEndpoint>();
        try {
            var available = new HashSet<>(listeners.keySet());
            available.addAll(messageServers.keySet());
            if (!available.containsAll(reliableScopes.keySet())) {
                throw new IllegalStateException("Named Datagram dependency is not an active reliable listener");
            }
            for (var entry : listeners.entrySet()) {
                var settings = entry.getValue();
                var scope = reliableScopes.get(entry.getKey());
                if (scope == null) {
                    scope = new DatagramAssociationScope(entry.getKey(), 0);
                }
                var candidate = new StreamEndpoint(settings, eventManager, connectionManager, stagedDecoder,
                    stagedEncoder, networkReaderStatistic, networkWriterStatistic,
                    namedStreamAdmission::get, scope);
                opened.put(entry.getKey(), candidate);
                awaitStreamStart(candidate, "configured stream " + settings.provider().id()
                    + " (" + entry.getKey() + ")");
                var expected = new InetSocketAddress(
                    settings.config().bindAddress(), settings.config().port());
                if (!expected.equals(candidate.localAddress().orElseThrow())) {
                    throw new IllegalStateException(
                        "Configured Stream bound an unexpected address: " + entry.getKey());
                }
            }
            publishStreamEndpoints(Collections.unmodifiableMap(new LinkedHashMap<>(opened)));
            namedStreamAdmission.set(true);
        } catch (RuntimeException | Error failure) {
            namedStreamAdmission.set(false);
            datagramScopes.values().forEach(DatagramAssociationScope::deactivate);
            // Retain partial owners for shutdown to observe their terminal cleanup again.
            // The admission gate has never opened, so there are no application routes.
            publishStreamEndpoints(Collections.unmodifiableMap(new LinkedHashMap<>(opened)));
            for (var candidate : opened.values()) {
                stopStreamEndpoint(candidate);
            }
            throw failure;
        }
    }

    private StreamEndpoint awaitStreamStart(StreamEndpoint candidate, String description) {
        try {
            candidate.start().toCompletableFuture().get(START_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return candidate;
        } catch (InterruptedException interrupted) {
            candidate.stop();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Stream startup was interrupted", interrupted);
        } catch (ExecutionException failure) {
            // A failed bind is already terminal; let the dedicated executor finish before
            // returning the startup error. The caller must explicitly choose any retry.
            try {
                candidate.stop().toCompletableFuture().get(START_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                failure.addSuppressed(interrupted);
            } catch (ExecutionException | TimeoutException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw new IllegalStateException("Could not start " + description, failure);
        } catch (TimeoutException failure) {
            candidate.stop();
            throw new IllegalStateException("Could not start " + description, failure);
        }
    }

    private void stopStreamEndpoints() {
        Map<String, StreamEndpoint> streams;
        synchronized (this) {
            stagingReady = false;
            stagingShutdown = true;
            namedStreamAdmission.set(false);
            streams = namedStreams;
        }
        for (var endpoint : streams.values()) {
            stopStreamEndpoint(endpoint);
        }
        publishStreamEndpoints(Map.of());
    }

    private void stopStreamEndpoint(StreamEndpoint candidate) {
        if (candidate == null) {
            return;
        }
        try {
            candidate.stop().toCompletableFuture().get(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException failure) {
            if (isWarnEnabled()) {
                warn("Stream cleanup did not complete successfully before network shutdown");
            }
        }
    }

    private void attemptToShutdown() {
        datagramScopes.values().forEach(DatagramAssociationScope::deactivate);
        stopStreamEndpoints();
        if (httpService != null) {
            try {
                httpService.shutdown();
            } catch (RuntimeException failure) {
                if (isErrorEnabled()) {
                    error(failure, "HTTP service retirement failed");
                }
            }
        }
        stopConfiguredMessage();
        stopDatagramListeners();
    }

    @Override
    public void configureMessageListener(String name, ConfiguredMessageListener settings) {
        if (initialized || configuredMessages.putIfAbsent(name,
            Objects.requireNonNull(settings, "settings")) != null) {
            throw new IllegalStateException("Select distinct message listeners before initialization");
        }
    }

    private void startConfiguredMessage() {
        if (!messageServers.isEmpty()) {
            throw new IllegalStateException("Message listeners already bound");
        }
        var opened = new LinkedHashMap<String, MessageEndpoint>();
        try {
            for (var entry : configuredMessages.entrySet()) {
                var plan = entry.getValue();
                var bridge = new MessageEndpoint(connectionManager,
                    new MessageIngress(eventManager, stagedDecoder, networkReaderStatistic),
                    stagedEncoder, networkWriterStatistic,
                    namedStreamAdmission::get, reliableScopes.getOrDefault(entry.getKey(),
                        new DatagramAssociationScope(entry.getKey(), 0)));
                opened.put(entry.getKey(), bridge);
                var server = plan.provider().bind(plan.config(), bridge);
                messageServers.put(entry.getKey(), server);
                var expected = new InetSocketAddress(plan.config().bindAddress(), plan.config().port());
                if (!expected.equals(server.localAddress())) {
                    throw new IOException("Message provider bound an unexpected endpoint: " + entry.getKey());
                }
            }
            publishMessageEndpoints(Collections.unmodifiableMap(new LinkedHashMap<>(opened)));
        } catch (IOException | RuntimeException failure) {
            stopConfiguredMessage();
            throw new IllegalStateException("Could not bind configured message endpoint", failure);
        }
    }

    private void stopConfiguredMessage() {
        for (var server : messageServers.values()) {
            try {
                server.close();
            } catch (IOException | RuntimeException failure) {
                if (isErrorEnabled()) {
                    error(failure, "Message listener retirement failed");
                }
            }
        }
        messageServers.clear();
        publishMessageEndpoints(Map.of());
    }

    @Override
    public void configureDatagramListener(NamedDatagramPlan settings) {
        Objects.requireNonNull(settings, "settings");
        if (initialized || configuredDatagrams.containsKey(settings.name())
            || settings.reliableNames().stream().anyMatch(reliableScopes::containsKey)) {
            throw new IllegalStateException("Select distinct Datagram companions before initialization");
        }
        configuredDatagrams.put(settings.name(), settings);
        var scope = new DatagramAssociationScope(settings.reliableNames(),
            settings.settings().config().port());
        datagramScopes.put(settings.name(), scope);
        settings.reliableNames().forEach(name -> reliableScopes.put(name, scope));
    }

    private void startDatagramListeners() {
        if (!datagramServers.isEmpty()) {
            throw new IllegalStateException("Independent Datagram listener already bound");
        }
        for (var entry : configuredDatagrams.entrySet()) {
            bindDatagram(entry.getKey(), entry.getValue().settings(), datagramScopes.get(entry.getKey()));
        }
    }

    private void bindDatagram(String name, ConfiguredDatagramListener plan,
                              DatagramAssociationScope scope) {
        try {
            var handler = DatagramIoHandlerImpl.newInstance(eventManager);
            handler.setConnectionManager(connectionManager);
            handler.setNetworkReaderStatistic(networkReaderStatistic);
            var ingress = new DatagramIngress(connectionManager, stagedDecoder, datagramPolicy,
                networkReaderStatistic, handler, scope);
            var endpoint = plan.provider().bind(plan.config(), plan.maxPayloadBytes(), ingress);
            datagramServers.put(name, endpoint);
            var requested = new InetSocketAddress(plan.config().bindAddress(), plan.config().port());
            if (!requested.equals(endpoint.localAddress())) {
                throw new IllegalStateException("Datagram provider bound an unexpected address");
            }
            if (isInfoEnabled()) {
                info("DATAGRAM", buildgen("Opened ", plan.provider().id(), " at address: ",
                    plan.config().bindAddress(), ", port: ", plan.config().port(),
                    ", channels: ", endpoint.channelCount(), " name=", name));
            }
        } catch (IOException | RuntimeException failure) {
            throw new ServiceRuntimeException("Could not bind configured datagram endpoint", failure);
        }
    }

    private void stopDatagramListeners() {
        datagramScopes.values().forEach(DatagramAssociationScope::deactivate);
        for (var server : datagramServers.values()) {
            try {
                server.close();
            } catch (IOException | RuntimeException failure) {
                if (isErrorEnabled()) {
                    error(failure, "Datagram shutdown did not complete successfully");
                }
            }
        }
        datagramServers.clear();
    }

    @Override
    public boolean isActivated() {
        throw new UnsupportedOperationException();
    }

    @Override
    public String getName() {
        return "network";
    }

    @Override
    public void setName(String name) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int getMaximumStartingTimeInMilliseconds() {
        return httpService == null ? 0 : httpService.getMaximumStartingTimeInMilliseconds();
    }

    @Override
    public void setHttpConfiguration(HttpServiceProvider provider, int threadPoolSize,
                                     String bindAddress, int port, Map<String, HttpServlet> servletMap) {
        if (initialized || httpService != null || port < 0 || port > MAX_LISTENER_PORT
            || (port == 0) != (servletMap == null) || (port == 0) != (provider == null)) {
            throw new IllegalArgumentException("Invalid HTTP service configuration");
        }
        if (provider == null) {
            return;
        }
        var selected = Objects.requireNonNull(provider.create(), "HTTP service");
        selected.setBindAddress(bindAddress);
        selected.setThreadPoolSize(threadPoolSize);
        selected.setPort(port);
        selected.setServletMap(servletMap);
        httpService = selected;
    }

    @Override
    public void setConnectionFilterClass(ConnectionFilter connectionFilter, int maxConnectionsPerIp) {
        connectionFilter.configureMaxConnectionsPerIp(maxConnectionsPerIp);

        connectionManager.configureConnectionFilter(connectionFilter);
    }

    @Override
    public void setConnectionIdleTimeoutSeconds(int seconds) {
        connectionManager.configureMaxIdleTimeInSeconds(seconds);
    }

    @Override
    public void setConnectionOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
        connectionManager.configureOutboundQueuePolicy(outboundQueuePolicy);
    }

    @Override
    public void setConnectionOutboundQueueSize(int queueSize) {
        connectionManager.configureOutboundQueueSize(queueSize);
    }

    @Override
    public void setPacketEncoder(BinaryPacketEncoder packetEncoder) {
        stagedEncoder = packetEncoder;
    }

    @Override
    public void setPacketDecoder(BinaryPacketDecoder packetDecoder) {
        stagedDecoder = packetDecoder;
    }

    @Override
    public void setDatagramPacketPolicy(DatagramPacketPolicy datagramPacketPolicy) {
        datagramPolicy = datagramPacketPolicy;
    }

    @Override
    public ConnectionManager getConnectionManager() {
        return connectionManager;
    }

    @Override
    public NetworkReaderStatistic getNetworkReaderStatistic() {
        return networkReaderStatistic;
    }

    @Override
    public NetworkWriterStatistic getNetworkWriterStatistic() {
        return networkWriterStatistic;
    }

    // Only lifecycle publication changes the endpoint catalogue. Physical ownership and
    // activation are still checked by OutboundRouter for each recipient.
    private synchronized void publishStreamEndpoints(Map<String, StreamEndpoint> endpoints) {
        namedStreams = endpoints;
        publishOutboundEndpoints();
    }

    private synchronized void publishMessageEndpoints(Map<String, MessageEndpoint> endpoints) {
        messageEndpoints = endpoints;
        publishOutboundEndpoints();
    }

    private void publishOutboundEndpoints() {
        List<OutboundEndpoint> endpoints = new ArrayList<>(namedStreams.values());
        endpoints.addAll(messageEndpoints.values());
        outboundEndpoints = List.copyOf(endpoints);
    }

    @Override
    public void write(OutboundDispatch response, boolean markedAsLast) {
        var message = response.getContent();

        var recipientPlayers = response.getRecipientPlayers();
        var nonConnectionPlayers = response.getNonConnectionRecipientPlayers();
        if ((recipientPlayers != null && !recipientPlayers.isEmpty())
            || (nonConnectionPlayers != null && !nonConnectionPlayers.isEmpty())) {
            Set<Player> notified = Collections.newSetFromMap(new IdentityHashMap<>());
            if (recipientPlayers != null) {
                for (Player player : recipientPlayers) {
                    if (notified.add(player)) {
                        eventManager.emit(ServerEvent.SEND_MESSAGE_TO_PLAYER, player, message);
                    }
                }
            }
            if (nonConnectionPlayers != null) {
                for (Player player : nonConnectionPlayers) {
                    if (notified.add(player)) {
                        eventManager.emit(ServerEvent.SEND_MESSAGE_TO_PLAYER, player, message);
                    }
                }
            }
        }

        // Each exact reliable owner handles its own associated Datagram path as well.
        var endpoints = outboundEndpoints;
        OutboundRouter.dispatch(response, response.getRecipientReliableConnections(), DeliveryRoute.RELIABLE,
            markedAsLast, endpoints, eventManager);
        OutboundRouter.dispatch(response, response.getRecipientDatagramConnections(), DeliveryRoute.DATAGRAM_ONLY,
            false, endpoints, eventManager);
    }
}

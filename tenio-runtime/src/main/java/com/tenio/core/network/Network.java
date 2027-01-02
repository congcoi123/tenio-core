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
import com.tenio.core.network.ingress.frame.BinaryPacketFramer;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.ingress.DatagramIoHandler;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.service.Service;
import com.tenio.core.transport.api.BoundDatagramListener;
import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.channel.ReliableStream;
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
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates the network lifecycle, admission, packet dispatch, response delivery,
 * connection ownership and traffic accounting for the runtime.
 *
 * <h2>Transport delivery semantics</h2>
 *
 * <p>Stream, message and datagram describe how data is delivered, not protocol names.
 * Select a delivery path from the capabilities and channels exposed by the provider,
 * not by inspecting the provider's implementation class.
 *
 * <h3>Stream</h3>
 * <p>A reliable ordered sequence of bytes without application packet boundaries.
 * Providers may expose independent streams. A read may contain a partial packet, several
 * packets, or a mixture of both. The runtime therefore applies packet framing,
 * incrementally decodes complete packets, bounds unfinished ingress, and serializes
 * writes that share a stream. The stream provider owns the physical I/O and
 * its ordered delivery; a completed local write does not prove that the remote
 * application processed the packet. Ordering is per stream, not across independent
 * streams or other delivery paths.
 *
 * <h3>Message</h3>
 * <p>A discrete payload whose boundaries are preserved by the transport.
 * Fragmentation of a message is reassembled before delivery to the application
 * boundary. For a reliable ordered message channel, messages arrive in send order
 * while the channel remains usable. The provider delivers a complete message and
 * the runtime validates its size, decodes its contents and dispatches the request.
 * Do not apply a byte-stream length prefix merely to recover boundaries that the
 * message provider already supplies. Preserve message order, bound pending
 * delivery, and treat local write completion separately from remote processing.
 *
 * <h3>Datagram</h3>
 * <p>A discrete, unreliable packet that preserves its boundary but may be lost,
 * duplicated or reordered.
 * The provider reports a complete datagram or a drop; the runtime must never
 * decode a truncated payload as a complete packet. Validate size, peer and current
 * connection ownership before dispatch. A datagram send is a bounded local
 * attempt, not an acknowledgement, reliability guarantee or promise of delivery.
 * Datagrams are useful for time-sensitive state updates that tolerate loss and
 * reordering. Commands requiring reliable delivery should use a suitable reliable
 * channel, unless the application explicitly implements its own recovery policy.
 * Do not silently retry or reroute datagrams through a reliable transport.
 *
 * <h2>Ownership and routing</h2>
 * <p>A ReliableConnection owns its available physical channels; a Player carries the
 * authenticated incarnation and application state. A Stream, Message or Datagram
 * does not by itself create a Player. A transport may support multiple
 * delivery semantics on one connection. Cross-channel order is not guaranteed,
 * and application acknowledgement, authentication, connection recovery and queue
 * policy remain runtime responsibilities. HTTP servlet services have a separate
 * request/response lifecycle and are not an ordinary player delivery channel.
 *
 * <p>Providers own bind addresses, protocol negotiation, physical reads and writes,
 * encryption and transport cleanup. The runtime owns configuration selection,
 * admission, connection association, application packet handling, bounded queues,
 * delivery policy, statistics, and orderly shutdown coordination. The current
 * runtime supports multiple named reliable Stream and Message listeners, and multiple
 * connectionless Datagram companions. Each Datagram listener may depend on one or
 * more eligible named Stream or Message listeners; a connection must use one of those reliable
 * listeners and authenticate the exact companion association. Configuration dependency, advertised
 * companion port, authenticated association and currently available send route
 * are separate states.
 * Multiplexed channels and native datagrams on a single connection must
 * be selected and verified explicitly; they are not implied by these definitions.
 *
 * @see Network
 * @see ConnectionManager
 * @see ReliableStream
 * @see ReliableMessageChannel
 * @see DatagramChannel
 * @see DatagramSender
 * @see OutboundQueue
 * @since 0.3.0
 */
public final class Network extends AbstractManager implements Service {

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
    private volatile Map<String, MessageEndpoint> messageEndpoints;
    private BinaryPacketEncoder stagedEncoder;
    private BinaryPacketDecoder stagedDecoder;
    private int maximumStreamFrameBytes;
    private OutboundWriteDeadlines outboundWriteDeadlines;
    private boolean stagingReady;
    private boolean stagingShutdown;
    private volatile Map<String, StreamEndpoint> namedStreams;
    private volatile List<OutboundEndpoint> outboundEndpoints;

    /**
     * Creates the network service.
     *
     * @param eventManager the instance of {@link EventManager}
     */
    public Network(EventManager eventManager) {
        super(eventManager);
        this.messageEndpoints = Map.of();
        this.namedStreams = Map.of();
        this.outboundEndpoints = List.of();
        initialized = false;
        connectionManager = new ConnectionManager(eventManager);
        networkReaderStatistic = new NetworkReaderStatistic();
        networkWriterStatistic = new NetworkWriterStatistic();
        datagramServers = new LinkedHashMap<>();
        configuredDatagrams = new LinkedHashMap<>();
        datagramScopes = new LinkedHashMap<>();
        reliableScopes = new LinkedHashMap<>();
        configuredMessages = new LinkedHashMap<>();
        messageServers = new LinkedHashMap<>();
        namedStreamAdmission = new AtomicBoolean();
        maximumStreamFrameBytes = BinaryPacketFramer.DEFAULT_MAX_FRAME_BYTES;
        outboundWriteDeadlines = new OutboundWriteDeadlines(OutboundWriteDeadlines.DEFAULT_WRITE_SECONDS,
                OutboundWriteDeadlines.DEFAULT_FINAL_SECONDS);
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
        shutdown(shutdownDeadline());
    }

    /**
     * Retires the network using the remaining shared budget for application drains.
     *
     * @param deadline monotonic server shutdown deadline
     */
    public void shutdown(long deadline) {
        if (!initialized) {
            return;
        }
        try {
            long networkDeadline = shutdownDeadline();
            attemptToShutdown(deadline - networkDeadline < 0 ? deadline : networkDeadline);
        } finally {
            outboundWriteDeadlines.close();
        }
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

    /**
     * Binds each named Stream listener and enables application admission only when all bind.
     * Any failure is terminal for this startup attempt; the server must unwind its services.
     *
     * @param listeners the prepared provider plans indexed by unique listener name
     * @since 2.0.0
     */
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
                    namedStreamAdmission::get, scope, maximumStreamFrameBytes, outboundWriteDeadlines);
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

    private void stopStreamEndpoints(long deadline) {
        Map<String, StreamEndpoint> streams;
        synchronized (this) {
            stagingReady = false;
            stagingShutdown = true;
            namedStreamAdmission.set(false);
            streams = namedStreams;
        }
        var retirements = new ArrayList<CompletionStage<Void>>();
        for (var endpoint : streams.values()) {
            retirements.add(endpoint.stop());
        }
        publishStreamEndpoints(Map.of());
        for (var retirement : retirements) {
            awaitStreamRetirement(retirement, deadline);
        }
    }

    private void stopStreamEndpoint(StreamEndpoint candidate) {
        if (candidate == null) {
            return;
        }
        awaitStreamRetirement(candidate.stop(), shutdownDeadline());
    }

    private void awaitStreamRetirement(CompletionStage<Void> retirement, long deadline) {
        try {
            retirement.toCompletableFuture().get(remainingShutdownNanos(deadline), TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException failure) {
            if (isWarnEnabled()) {
                warn("Stream cleanup did not complete successfully before network shutdown");
            }
        }
    }

    private static long shutdownDeadline() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(SHUTDOWN_TIMEOUT_SECONDS);
    }

    private static long remainingShutdownNanos(long deadline) {
        return Math.max(0, deadline - System.nanoTime());
    }

    private void attemptToShutdown(long deadline) {
        datagramScopes.values().forEach(DatagramAssociationScope::deactivate);
        stopStreamEndpoints(deadline);
        if (httpService != null) {
            try {
                httpService.shutdown();
            } catch (RuntimeException failure) {
                if (isErrorEnabled()) {
                    error(failure, "HTTP service retirement failed");
                }
            }
        }
        stopConfiguredMessage(deadline);
        stopDatagramListeners();
    }

    /**
     * Registers an independent Message listener by its exact configuration name.
     *
     * @param name     unique listener name
     * @param settings validated listener settings
     * @since 2.0.0
     */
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
                bridge.configureWriteDeadlines(outboundWriteDeadlines);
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
            opened.values().forEach(this::stopMessageEndpoint);
            throw new IllegalStateException("Could not bind configured message endpoint", failure);
        } catch (Error failure) {
            stopConfiguredMessage();
            opened.values().forEach(this::stopMessageEndpoint);
            throw failure;
        }
    }

    private void stopConfiguredMessage() {
        stopConfiguredMessage(shutdownDeadline());
    }

    private void stopConfiguredMessage(long deadline) {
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
        var endpoints = messageEndpoints.values();
        endpoints.forEach(MessageEndpoint::stop);
        endpoints.forEach(endpoint -> awaitMessageRetirement(endpoint, deadline));
        publishMessageEndpoints(Map.of());
    }

    private void stopMessageEndpoint(MessageEndpoint endpoint) {
        endpoint.stop();
        awaitMessageRetirement(endpoint, shutdownDeadline());
    }

    private void awaitMessageRetirement(MessageEndpoint endpoint, long deadline) {
        try {
            if (!endpoint.awaitStopped(remainingShutdownNanos(deadline), TimeUnit.NANOSECONDS) && isWarnEnabled()) {
                warn("Message cleanup did not complete successfully before network shutdown");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Selects the validated named Datagram listener and exact reliable dependencies before initialization.
     *
     * @param settings resolved named companion and provider settings
     * @since 2.0.0
     */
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
            var handler = new DatagramIoHandler(eventManager, networkReaderStatistic);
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

    /**
     * Declares a collection of path configurations for the HTTP service.
     *
     * @param provider       selected HTTP service factory, or null when disabled
     * @param threadPoolSize the number of workers in HTTP service
     * @param bindAddress    server bind address
     * @param port           the port number for the HTTP service
     * @param servletMap     a collection of {@link HttpServlet}
     * @see Map
     * @since 2.0.0
     */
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

    /**
     * Sets a connection filter.
     *
     * @param connectionFilter    instance of {@link ConnectionFilter}
     * @param maxConnectionsPerIp maximum number of connections per ip address
     * @see DefaultConnectionFilter
     */
    public void setConnectionFilterClass(ConnectionFilter connectionFilter, int maxConnectionsPerIp) {
        connectionFilter.configureMaxConnectionsPerIp(maxConnectionsPerIp);

        connectionManager.configureConnectionFilter(connectionFilter);
    }

    /**
     * Sets the maximum time in seconds which allows the connection to get in IDLE state (Do not
     * perform any action, such as reading or writing data).
     *
     * @param seconds the maximum time in seconds ({@code integer} value) which allows the
     *                connection to get in IDLE state
     */
    public void setConnectionIdleTimeoutSeconds(int seconds) {
        connectionManager.configureMaxIdleTimeInSeconds(seconds);
    }

    /**
     * Sets the policy for connection-owned outbound queues before initialization.
     *
     * @param outboundQueuePolicy instance of {@link OutboundQueuePolicy}
     * @see OutboundQueue
     * @see DefaultOutboundQueuePolicy
     * @since 2.0.0
     */
    public void setConnectionOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
        connectionManager.configureOutboundQueuePolicy(outboundQueuePolicy);
    }

    /**
     * Sets the {@link ReliableConnection} outbound queue size.
     *
     * @param queueSize the new size ({@code integer} value) for the outbound queue
     * @see OutboundQueue
     * @see OutboundQueuePolicy
     * @since 2.0.0
     */
    public void setConnectionOutboundQueueSize(int queueSize) {
        connectionManager.configureOutboundQueueSize(queueSize);
    }

    /**
     * Sets the mandatory serialized payload budget for new reliable outbound queues.
     *
     * @param maximumBytes positive serialized payload capacity
     */
    public void setConnectionOutboundQueueBytes(int maximumBytes) {
        connectionManager.configureOutboundQueueBytes(maximumBytes);
    }

    /**
     * Sets an instance of packet encoder to encode packets for sending to clients.
     *
     * @param packetEncoder an instance of {@link BinaryPacketEncoder}
     */
    public void setPacketEncoder(BinaryPacketEncoder packetEncoder) {
        stagedEncoder = packetEncoder;
    }

    /**
     * Sets an instance of packet decoder to decode packets sent from clients.
     *
     * @param packetDecoder an instance of {@link BinaryPacketDecoder}
     */
    public void setPacketDecoder(BinaryPacketDecoder packetDecoder) {
        stagedDecoder = packetDecoder;
    }

    /**
     * Sets the encoded frame body limit for Stream endpoints created during setup.
     *
     * @param maximumStreamFrameBytes validated maximum body size in bytes
     */
    public void setMaximumStreamFrameBytes(int maximumStreamFrameBytes) {
        this.maximumStreamFrameBytes = maximumStreamFrameBytes;
    }

    /**
     * Configures local-write and terminal-response deadlines before starting listeners.
     *
     * @param writeSeconds validated maximum duration of a reliable write
     * @param finalSeconds validated maximum duration from final response admission
     */
    public void configureOutboundWriteDeadlines(int writeSeconds, int finalSeconds) {
        if (initialized) {
            throw new IllegalStateException("Select write deadlines before network initialization");
        }
        outboundWriteDeadlines.close();
        outboundWriteDeadlines = new OutboundWriteDeadlines(writeSeconds, finalSeconds);
    }

    /**
     * Sets a datagram packet policy.
     *
     * @param datagramPacketPolicy instance of {@link DatagramPacketPolicy}
     * @since 0.6.7
     */
    public void setDatagramPacketPolicy(DatagramPacketPolicy datagramPacketPolicy) {
        datagramPolicy = datagramPacketPolicy;
    }

    /**
     * Retrieves the connection manager instance.
     *
     * @return an instance of {@link ConnectionManager}
     */
    public ConnectionManager getConnectionManager() {
        return connectionManager;
    }

    /**
     * Retrieves a network reader statistic instance which takes responsibility recording the
     * receiving data from clients.
     *
     * @return a {@link NetworkReaderStatistic} instance
     */
    public NetworkReaderStatistic getNetworkReaderStatistic() {
        return networkReaderStatistic;
    }

    /**
     * Retrieves a network writer statistic instance which takes responsibility recording the
     * sending data from the network.
     *
     * @return a {@link NetworkWriterStatistic} instance
     */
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

    /**
     * Encodes and dispatches a resolved outbound view into its physical recipient groups.
     * The runtime must prepare logical routing before invoking this internal network operation.
     *
     * @param response     the resolved {@link OutboundDispatch} view
     * @param markedAsLast whether this is the final reliable write
     * @since 2.0.0
     */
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

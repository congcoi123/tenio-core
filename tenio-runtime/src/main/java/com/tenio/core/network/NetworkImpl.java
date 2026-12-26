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

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.configuration.NamedDatagramPlan;
import com.tenio.core.configuration.legacy.LocalStreamPilotSettings;
import com.tenio.core.entity.Player;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ServiceRuntimeException;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.connection.manager.ConnectionManagerImpl;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.jetty.JettyHttp;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.reader.policy.DatagramPacketPolicy;
import com.tenio.core.network.zero.handler.implement.DatagramIoHandlerImpl;
import com.tenio.core.transport.api.BoundDatagramListener;
import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.api.DatagramListenerProviders;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import jakarta.servlet.http.HttpServlet;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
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

  private final ConnectionManager sessionManager;
  private final JettyHttp httpService;
  private final NetworkReaderStatistic networkReaderStatistic;
  private final NetworkWriterStatistic networkWriterStatistic;
  private boolean initialized;

  private boolean httpServiceInitialized;
  private boolean primaryNio;
  private String datagramAddress;
  private int datagramReaders = 1;
  private int datagramBufferSize = 1024;
  private SocketConfiguration independentUdp;
  private DatagramPacketPolicy datagramPolicy;
  private BoundDatagramListener datagramServer;
  private NamedDatagramPlan configuredDatagram;
  private DatagramAssociationScope namedDatagramScope;
  private ConfiguredMessageListener configuredMessage;
  private BoundMessageListener messageServer;
  private volatile MessageEndpoint messageEndpoint;
  private BinaryPacketEncoder stagedEncoder;
  private BinaryPacketDecoder stagedDecoder;
  private boolean stagingReady;
  private boolean stagingShutdown;
  private volatile StreamEndpoint pilotStream;
  private volatile StreamEndpoint configuredStream;
  private volatile Map<String, StreamEndpoint> namedStreams = Map.of();
  private final AtomicBoolean namedStreamAdmission = new AtomicBoolean();

  private NetworkImpl(EventManager eventManager) {
    super(eventManager);

    initialized = false;

    httpServiceInitialized = false;

    sessionManager = ConnectionManagerImpl.newInstance(eventManager);
    networkReaderStatistic = NetworkReaderStatistic.newInstance();
    networkWriterStatistic = NetworkWriterStatistic.newInstance();

    httpService = JettyHttp.newInstance(eventManager);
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
    initializeServices();
    initialized = true;
  }

  private void initializeServices() {

    if (httpServiceInitialized) {
      httpService.initialize();
    }
  }

  @Override
  public void start() {
    startIndependentUdp();
    try {
      startConfiguredMessage();
      httpService.start();
    } catch (RuntimeException | Error failure) {
      stopConfiguredMessage();
      stopIndependentUdp();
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
    httpService.activate();
    if (messageServer != null) {
      messageServer.activate();
      if (isInfoEnabled()) {
        info("MESSAGE", buildgen(configuredMessage.provider().id(), " at ",
            configuredMessage.config().bindAddress(), ":", configuredMessage.config().port()));
      }
    }
    if (datagramServer != null) {
      datagramServer.activate();
      if (namedDatagramScope != null) {
        namedDatagramScope.activate();
      }
    }
    stagingReady = initialized && !stagingShutdown;
  }

  @Override
  public StreamEndpoint openLocalStreamPilot(int port) {
    return openLocalStreamPilot(LocalStreamPilotSettings.defaults(port));
  }

  @Override
  public synchronized StreamEndpoint openLocalStreamPilot(LocalStreamPilotSettings settings) {
    if (!stagingReady || stagingShutdown || stagedEncoder == null || stagedDecoder == null
        || !namedStreams.isEmpty()) {
      throw new IllegalStateException("Start Core before opening a local stream pilot");
    }
    if (pilotStream != null && !pilotStream.isSuccessfullyRetired()) {
      throw new IllegalStateException("Previous stream pilot has not retired successfully");
    }
    if (!eventManager.hasSubscriber(ServerEvent.SESSION_REQUEST_CONNECTION)
        || !eventManager.hasSubscriber(ServerEvent.SESSION_WILL_BE_CLOSED)) {
      throw new IllegalStateException("Stream pilot requires Core login and close handlers");
    }
    Objects.requireNonNull(settings, "settings");
    var candidate = new StreamEndpoint(settings, eventManager, sessionManager, stagedDecoder,
        stagedEncoder, networkReaderStatistic, networkWriterStatistic);
    pilotStream = candidate;
    return awaitStreamStart(candidate, "local stream pilot");
  }

  @Override
  public void configurePrimaryNio(boolean configured) {
    if (initialized) {
      throw new IllegalStateException("Select primary NIO before initialization");
    }
    if (!configured && primaryNio) {
      throw new IllegalStateException("Primary NIO selection cannot be switched back");
    }
    primaryNio = configured;
  }

  @Override
  public synchronized StreamEndpoint openConfiguredStream(ConfiguredStreamListener settings) {
    if (!stagingReady || stagingShutdown || stagedEncoder == null || stagedDecoder == null
        || configuredStream != null || !namedStreams.isEmpty()) {
      throw new IllegalStateException("Configured stream cannot start in the current network lifecycle");
    }
    if (!eventManager.hasSubscriber(ServerEvent.SESSION_REQUEST_CONNECTION)
        || !eventManager.hasSubscriber(ServerEvent.SESSION_WILL_BE_CLOSED)) {
      throw new IllegalStateException("Configured stream requires Core login and close handlers");
    }
    Objects.requireNonNull(settings, "settings");
    var candidate = new StreamEndpoint(settings, eventManager, sessionManager, stagedDecoder,
        stagedEncoder, networkReaderStatistic, networkWriterStatistic);
    configuredStream = candidate;
    return awaitStreamStart(candidate, "configured stream " + settings.provider().id());
  }

  @Override
  public synchronized void openNamedStreams(Map<String, ConfiguredStreamListener> listeners) {
    if (!stagingReady || stagingShutdown || stagedEncoder == null || stagedDecoder == null
        || configuredStream != null || pilotStream != null || !namedStreams.isEmpty()) {
      throw new IllegalStateException(
          "Named Stream topology cannot start in the current network lifecycle");
    }
    if (!eventManager.hasSubscriber(ServerEvent.SESSION_REQUEST_CONNECTION)
        || !eventManager.hasSubscriber(ServerEvent.SESSION_WILL_BE_CLOSED)) {
      throw new IllegalStateException("Configured stream requires Core login and close handlers");
    }
    var opened = new LinkedHashMap<String, StreamEndpoint>();
    try {
      if (namedDatagramScope != null && !listeners.containsKey(namedDatagramScope.streamName())) {
        throw new IllegalStateException("Named Datagram dependency is not an active Stream");
      }
      for (var entry : listeners.entrySet()) {
        var settings = entry.getValue();
        var scope = namedDatagramScope != null
            && namedDatagramScope.streamName().equals(entry.getKey())
                ? namedDatagramScope : new DatagramAssociationScope(entry.getKey(), 0);
        var candidate = new StreamEndpoint(settings, eventManager, sessionManager, stagedDecoder,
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
      namedStreams = Collections.unmodifiableMap(new LinkedHashMap<>(opened));
      namedStreamAdmission.set(true);
    } catch (RuntimeException | Error failure) {
      namedStreamAdmission.set(false);
      if (namedDatagramScope != null) {
        namedDatagramScope.deactivate();
      }
      // Retain partial owners for shutdown to observe their terminal cleanup again.
      // The admission gate has never opened, so there are no application routes.
      namedStreams = Collections.unmodifiableMap(new LinkedHashMap<>(opened));
      for (var candidate : opened.values()) {
        stopStreamEndpoint(candidate);
      }
      throw failure;
    }
  }

  private StreamEndpoint awaitStreamStart(StreamEndpoint candidate, String description) {
    try {
      candidate.start().toCompletableFuture().get(6, TimeUnit.SECONDS);
      return candidate;
    } catch (InterruptedException interrupted) {
      candidate.stop();
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Stream startup was interrupted", interrupted);
    } catch (ExecutionException failure) {
      // A failed bind is already terminal; let the dedicated executor finish before
      // returning the startup error. The caller must explicitly choose any retry.
      try {
        candidate.stop().toCompletableFuture().get(6, TimeUnit.SECONDS);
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
    StreamEndpoint primary;
    StreamEndpoint pilot;
    Map<String, StreamEndpoint> streams;
    synchronized (this) {
      stagingReady = false;
      stagingShutdown = true;
      primary = configuredStream;
      pilot = pilotStream;
      namedStreamAdmission.set(false);
      streams = namedStreams;
    }
    for (var endpoint : streams.values()) {
      stopStreamEndpoint(endpoint);
    }
    namedStreams = Map.of();
    stopStreamEndpoint(primary);
    stopStreamEndpoint(pilot);
  }

  private void stopStreamEndpoint(StreamEndpoint candidate) {
    if (candidate == null) {
      return;
    }
    try {
      candidate.stop().toCompletableFuture().get(8, TimeUnit.SECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException | TimeoutException failure) {
      if (isWarnEnabled()) {
        warn("Stream cleanup did not complete successfully before network shutdown");
      }
    }
  }

  private void attemptToShutdown() {
    if (namedDatagramScope != null) {
      namedDatagramScope.deactivate();
    }
    stopStreamEndpoints();
    httpService.shutdown();
    stopConfiguredMessage();
    stopIndependentUdp();
  }

  @Override
  public void configureMessageListener(ConfiguredMessageListener settings) {
    if (initialized) {
      throw new IllegalStateException("Select message listener before initialization");
    }
    configuredMessage = Objects.requireNonNull(settings, "settings");
  }

  private void startConfiguredMessage() {
    if (configuredMessage == null) {
      return;
    }
    if (messageServer != null) {
      throw new IllegalStateException("Message listener already bound");
    }
    messageEndpoint = new MessageEndpoint(sessionManager,
        new MessageIngress(eventManager, stagedDecoder, networkReaderStatistic),
        stagedEncoder, networkWriterStatistic);
    try {
      var plan = configuredMessage;
      messageServer = plan.provider().bind(plan.config(), messageEndpoint);
      var expected = new InetSocketAddress(plan.config().bindAddress(), plan.config().port());
      if (!expected.equals(messageServer.localAddress())) {
        throw new IOException("Message provider bound an unexpected endpoint");
      }
    } catch (IOException | RuntimeException failure) {
      stopConfiguredMessage();
      throw new IllegalStateException("Could not bind configured message endpoint", failure);
    }
  }

  private void stopConfiguredMessage() {
    if (messageServer == null) {
      messageEndpoint = null;
      return;
    }
    try {
      messageServer.close();
    } catch (IOException failure) {
      if (isErrorEnabled()) {
        error(failure, "Message listener retirement failed");
      }
    } finally {
      messageServer = null;
      messageEndpoint = null;
    }
  }

  @Override
  public void configureDatagramListener(NamedDatagramPlan settings) {
    if (initialized || configuredDatagram != null) {
      throw new IllegalStateException("Select datagram listener once before initialization");
    }
    configuredDatagram = Objects.requireNonNull(settings, "settings");
    namedDatagramScope = new DatagramAssociationScope(settings.streamName(),
        settings.settings().config().port());
  }

  private void startIndependentUdp() {
    if (independentUdp == null) {
      return;
    }
    if (datagramServer != null) {
      throw new IllegalStateException("Independent UDP listener already bound");
    }
    if (configuredDatagram == null && !primaryNio && (!"127.0.0.1".equals(datagramAddress)
        || datagramReaders != 1 || independentUdp.cacheSize() != 1)) {
      throw new IllegalArgumentException("UDP-only reader requires one local UDP channel and worker");
    }
    try {
      var handler = DatagramIoHandlerImpl.newInstance(eventManager);
      handler.setConnectionManager(sessionManager);
      handler.setNetworkReaderStatistic(networkReaderStatistic);
      var ingress = new DatagramIngress(sessionManager, stagedDecoder, datagramPolicy,
          networkReaderStatistic, handler, namedDatagramScope);
      var plan = configuredDatagram == null ? null : configuredDatagram.settings();
      if (plan == null) {
        // Raw unversioned fixtures retain the explicit default until pilot retirement.
        var provider = DatagramListenerProviders.discover(getClass().getClassLoader()).get("nio-udp");
        if (provider == null) {
          throw new IllegalArgumentException("Default datagram provider not installed");
        }
        plan = new ConfiguredDatagramListener(provider,
            new TransportServerConfig(datagramAddress, independentUdp.port(),
                Map.of("reader-workers", Integer.toString(datagramReaders),
                    "cache-size", Integer.toString(independentUdp.cacheSize()))), datagramBufferSize);
      }
      var endpoint = plan.provider().bind(plan.config(), plan.maxPayloadBytes(), ingress);
      try {
        var requested = new InetSocketAddress(plan.config().bindAddress(), plan.config().port());
        if (!requested.equals(endpoint.localAddress())) {
          throw new IllegalStateException("Datagram provider bound an unexpected address");
        }
      } catch (IOException | RuntimeException failure) {
        try {
          endpoint.close();
        } catch (IOException | RuntimeException cleanup) {
          failure.addSuppressed(cleanup);
        }
        throw failure;
      }
      datagramServer = endpoint;
      if (isInfoEnabled()) {
        info("DATAGRAM", buildgen("Opened ", plan.provider().id(), " at address: ",
            plan.config().bindAddress(), ", port: ", plan.config().port(),
            ", channels: ", datagramServer.channelCount()));
      }
    } catch (IOException | RuntimeException failure) {
      String message = configuredDatagram != null || primaryNio
          ? "Could not bind configured datagram endpoint" : "Could not bind exclusive local UDP";
      throw new ServiceRuntimeException(message, failure);
    }
  }

  private void stopIndependentUdp() {
    if (namedDatagramScope != null) {
      namedDatagramScope.deactivate();
    }
    if (datagramServer != null) {
      try {
        datagramServer.close();
      } catch (IOException failure) {
        if (isErrorEnabled()) {
          error(failure, "Datagram shutdown did not complete successfully");
        }
      }
    }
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
    return httpService.getMaximumStartingTimeInMilliseconds();
  }

  @Override
  public void setHttpConfiguration(int threadPoolSize, int port,
                                   Map<String, HttpServlet> servletMap) {
    httpService.setThreadPoolSize(threadPoolSize);
    httpService.setPort(port);
    httpService.setServletMap(servletMap);
    httpServiceInitialized = (port != 0 && servletMap != null);
  }

  @Override
  public void setLocalReplacementHttpConfiguration(int threadPoolSize, int port,
      Map<String, HttpServlet> servletMap) {
    if (initialized || port < 1 || port > 65_535 || servletMap == null) {
      throw new IllegalArgumentException("Invalid private replacement HTTP configuration");
    }
    httpService.requireLocalReplacement();
    setHttpConfiguration(threadPoolSize, port, servletMap);
  }

  @Override
  public void setConnectionFilterClass(ConnectionFilter connectionFilter, int maxConnectionsPerIp) {
    connectionFilter.configureMaxConnectionsPerIp(maxConnectionsPerIp);

    sessionManager.configureConnectionFilter(connectionFilter);
  }

  @Override
  public void setSocketAcceptorServerAddress(String serverAddress) {
    datagramAddress = serverAddress;
  }

  @Override
  public void setSocketReaderWorkers(int workerSize) {
    datagramReaders = workerSize;
  }

  @Override
  public void setSocketReaderBufferSize(int bufferSize) {
    datagramBufferSize = bufferSize;
  }

  @Override
  public void setSocketConfigurations(SocketConfiguration tcpSocketConfiguration,
                                      SocketConfiguration udpChannelConfiguration,
                                      SocketConfiguration webSocketConfiguration) {
    if (tcpSocketConfiguration != null) {
      throw new IllegalArgumentException("Reliable stream listeners must be opened through a registered provider");
    }
    if (webSocketConfiguration != null) {
      throw new IllegalArgumentException("Message listeners require a resolved provider plan");
    }
    if (udpChannelConfiguration != null) {
      independentUdp = udpChannelConfiguration;
    }
  }

  @Override
  public void setSessionMaxIdleTimeInSeconds(int seconds) {
    sessionManager.configureMaxIdleTimeInSeconds(seconds);
  }

  @Override
  public void setConnectionSlowConsumingInboundQueueWarningThreshold(int threshold) {
    sessionManager.configureSlowConsumingInboundQueueWarningThreshold(threshold);
  }

  @Override
  public void setConnectionSlowConsumingOutboundQueueWarningThreshold(int threshold) {
    sessionManager.configureSlowConsumingOutboundQueueWarningThreshold(threshold);
  }

  @Override
  public void setConnectionOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
    sessionManager.configureOutboundQueuePolicy(outboundQueuePolicy);
  }

  @Override
  public void setConnectionInboundQueueSize(int queueSize) {
    sessionManager.configureInboundQueueSize(queueSize);
  }

  @Override
  public void setConnectionOutboundQueueSize(int queueSize) {
    sessionManager.configureOutboundQueueSize(queueSize);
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
    return sessionManager;
  }

  @Override
  public NetworkReaderStatistic getNetworkReaderStatistic() {
    return networkReaderStatistic;
  }

  @Override
  public NetworkWriterStatistic getNetworkWriterStatistic() {
    return networkWriterStatistic;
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

    List<OutboundEndpoint> endpoints = new ArrayList<>(namedStreams.values());
    var primary = configuredStream;
    var pilot = pilotStream;
    var messages = messageEndpoint;
    if (primary != null) {
      endpoints.add(primary);
    }
    if (pilot != null) {
      endpoints.add(pilot);
    }
    if (messages != null) {
      endpoints.add(messages);
    }
    OutboundRouter.dispatch(response, response.getRecipientReliableConnections(), DeliveryRoute.RELIABLE,
        markedAsLast, endpoints, eventManager);
    OutboundRouter.dispatch(response, response.getRecipientDatagramConnections(), DeliveryRoute.DATAGRAM_ONLY,
        false, endpoints, eventManager);
  }

}

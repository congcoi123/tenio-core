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
import com.tenio.core.entity.Player;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ServiceRuntimeException;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.define.TransportType;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.connection.manager.ConnectionManagerImpl;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.jetty.JettyHttp;
import com.tenio.core.network.netty.NettyWebSocket;
import com.tenio.core.network.netty.NettyWebSocketImpl;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.ZeroSocket;
import com.tenio.core.network.zero.ZeroSocketImpl;
import com.tenio.core.network.zero.engine.reader.policy.DatagramPacketPolicy;
import com.tenio.core.network.zero.handler.implement.DatagramIoHandlerImpl;
import com.tenio.core.transport.configuration.ConfiguredNioTcpSettings;
import com.tenio.core.transport.configuration.LocalStagedTcpSettings;
import com.tenio.core.transport.legacy.LegacyTransportAdapter;
import com.tenio.core.transport.legacy.ServiceLegacyTransportAdapter;
import com.tenio.core.transport.nio.NioDatagramServer;
import jakarta.servlet.http.HttpServlet;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The implementation for network service.
 *
 * @see Network
 */
public final class NetworkImpl extends AbstractManager implements Network {

  private final ConnectionManager sessionManager;
  private final JettyHttp httpService;
  private final NettyWebSocket webSocketService;
  private final ZeroSocket socketService;
  private final LegacyTransportAdapter webSocketTransport;
  private final LegacyTransportAdapter socketTransport;
  private final NetworkReaderStatistic networkReaderStatistic;
  private final NetworkWriterStatistic networkWriterStatistic;
  private boolean initialized;

  private boolean httpServiceInitialized;
  private boolean webSocketServiceInitialized;
  private boolean socketServiceInitialized;
  private boolean primaryNio;
  private String datagramAddress;
  private int datagramReaders = 1;
  private int datagramBufferSize = 1024;
  private SocketConfiguration independentUdp;
  private DatagramPacketPolicy datagramPolicy;
  private NioDatagramServer datagramServer;
  private BinaryPacketEncoder stagedEncoder;
  private BinaryPacketDecoder stagedDecoder;
  private boolean stagingReady;
  private boolean stagingShutdown;
  private volatile LocalStagedTcp stagedTcp;
  private volatile LocalStagedTcp configuredTcp;

  private NetworkImpl(EventManager eventManager) {
    super(eventManager);

    initialized = false;

    httpServiceInitialized = false;
    webSocketServiceInitialized = false;
    socketServiceInitialized = false;

    sessionManager = ConnectionManagerImpl.newInstance(eventManager);
    networkReaderStatistic = NetworkReaderStatistic.newInstance();
    networkWriterStatistic = NetworkWriterStatistic.newInstance();

    httpService = JettyHttp.newInstance(eventManager);
    webSocketService = NettyWebSocketImpl.newInstance(eventManager);
    socketService = ZeroSocketImpl.newInstance(eventManager);
    webSocketTransport = new ServiceLegacyTransportAdapter("legacy-websocket", webSocketService);
    socketTransport = new ServiceLegacyTransportAdapter("legacy-nio", socketService);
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
    webSocketService.setConnectionManager(sessionManager);
    webSocketService.setNetworkReaderStatistic(networkReaderStatistic);
    webSocketService.setNetworkWriterStatistic(networkWriterStatistic);

    socketService.setConnectionManager(sessionManager);
    socketService.setNetworkReaderStatistic(networkReaderStatistic);
    socketService.setNetworkWriterStatistic(networkWriterStatistic);

    if (httpServiceInitialized) {
      httpService.initialize();
    }
    if (webSocketServiceInitialized) {
      webSocketTransport.initialize();
    }
    if (socketServiceInitialized) {
      socketTransport.initialize();
    }
  }

  @Override
  public void start() {
    startIndependentUdp();
    try {
      httpService.start();
      webSocketTransport.start();
      if (socketServiceInitialized) {
        socketTransport.start();
      }
    } catch (RuntimeException | Error failure) {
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
    webSocketTransport.activate();
    if (socketServiceInitialized) {
      socketTransport.activate();
    }
    if (datagramServer != null) {
      datagramServer.activate();
    }
    stagingReady = initialized && !stagingShutdown;
  }

  @Override
  public LocalStagedTcp openLocalStagedTcp(int port) {
    return openLocalStagedTcp(LocalStagedTcpSettings.defaults(port));
  }

  @Override
  public synchronized LocalStagedTcp openLocalStagedTcp(LocalStagedTcpSettings settings) {
    if (!stagingReady || stagingShutdown || stagedEncoder == null || stagedDecoder == null) {
      throw new IllegalStateException("Start Core before opening a local staging TCP listener");
    }
    if (stagedTcp != null && !stagedTcp.isSuccessfullyRetired()) {
      throw new IllegalStateException("Previous staged TCP listener has not retired successfully");
    }
    if (!eventManager.hasSubscriber(ServerEvent.SESSION_REQUEST_CONNECTION)
        || !eventManager.hasSubscriber(ServerEvent.SESSION_WILL_BE_CLOSED)) {
      throw new IllegalStateException("Staged TCP requires Core login and close handlers");
    }
    Objects.requireNonNull(settings, "settings");
    var candidate = new LocalStagedTcp(settings, eventManager, sessionManager, stagedDecoder,
        stagedEncoder, networkReaderStatistic, networkWriterStatistic);
    stagedTcp = candidate;
    return awaitTcpStart(candidate, "staged loopback TCP");
  }

  @Override
  public void configurePrimaryNio(boolean configured) {
    if (initialized) {
      throw new IllegalStateException("Select primary NIO before initialization");
    }
    primaryNio = configured;
  }

  @Override
  public synchronized LocalStagedTcp openConfiguredNioTcp(ConfiguredNioTcpSettings settings) {
    if (!stagingReady || stagingShutdown || stagedEncoder == null || stagedDecoder == null
        || configuredTcp != null) {
      throw new IllegalStateException("Configured NIO TCP cannot start in the current network lifecycle");
    }
    if (!eventManager.hasSubscriber(ServerEvent.SESSION_REQUEST_CONNECTION)
        || !eventManager.hasSubscriber(ServerEvent.SESSION_WILL_BE_CLOSED)) {
      throw new IllegalStateException("Configured TCP requires Core login and close handlers");
    }
    Objects.requireNonNull(settings, "settings");
    var candidate = new LocalStagedTcp(settings, eventManager, sessionManager, stagedDecoder,
        stagedEncoder, networkReaderStatistic, networkWriterStatistic);
    configuredTcp = candidate;
    return awaitTcpStart(candidate, "configured NIO TCP");
  }

  private LocalStagedTcp awaitTcpStart(LocalStagedTcp candidate, String description) {
    try {
      candidate.start().toCompletableFuture().get(6, TimeUnit.SECONDS);
      return candidate;
    } catch (InterruptedException interrupted) {
      candidate.stop();
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Staged TCP startup was interrupted", interrupted);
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

  private void stopStagedTcp() {
    LocalStagedTcp primary;
    LocalStagedTcp pilot;
    synchronized (this) {
      stagingReady = false;
      stagingShutdown = true;
      primary = configuredTcp;
      pilot = stagedTcp;
    }
    stopTcp(primary);
    stopTcp(pilot);
  }

  private void stopTcp(LocalStagedTcp candidate) {
    if (candidate == null) {
      return;
    }
    try {
      candidate.stop().toCompletableFuture().get(8, TimeUnit.SECONDS);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (ExecutionException | TimeoutException failure) {
      if (isWarnEnabled()) {
        warn("Staged TCP cleanup did not complete successfully before network shutdown");
      }
    }
  }

  private void attemptToShutdown() {
    stopStagedTcp();
    httpService.shutdown();
    webSocketTransport.stop();
    stopIndependentUdp();
    if (socketServiceInitialized) {
      socketTransport.stop();
    }
  }

  private void startIndependentUdp() {
    if (independentUdp == null) {
      return;
    }
    if (datagramServer != null) {
      throw new IllegalStateException("Independent UDP listener already bound");
    }
    if (!primaryNio && (!"127.0.0.1".equals(datagramAddress)
        || datagramReaders != 1 || independentUdp.cacheSize() != 1)) {
      throw new IllegalArgumentException("UDP-only reader requires one local UDP channel and worker");
    }
    try {
      var handler = DatagramIoHandlerImpl.newInstance(eventManager);
      handler.setConnectionManager(sessionManager);
      handler.setNetworkReaderStatistic(networkReaderStatistic);
      var ingress = new NioDatagramIngress(sessionManager, stagedDecoder, datagramPolicy,
          networkReaderStatistic, handler);
      datagramServer = NioDatagramServer.bind(datagramAddress, independentUdp.port(),
          datagramReaders, independentUdp.cacheSize(), datagramBufferSize, ingress);
      if (isInfoEnabled()) {
        info("NIO UDP", buildgen("Opened at address: ", datagramAddress, ", port: ",
            independentUdp.port(), ", readers: ", datagramReaders,
            ", channels: ", datagramServer.channelCount()));
      }
    } catch (IOException | RuntimeException failure) {
      String message = primaryNio ? "Could not bind configured NIO UDP"
          : "Could not bind exclusive local UDP";
      throw new ServiceRuntimeException(message, failure);
    }
  }

  private void stopIndependentUdp() {
    if (datagramServer != null) {
      try {
        datagramServer.close();
      } catch (IOException failure) {
        if (isErrorEnabled()) {
          error(failure, "NIO UDP shutdown did not complete successfully");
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
    int httpServiceStartingTime = httpService.getMaximumStartingTimeInMilliseconds();
    int webSocketServiceStartingTime = webSocketTransport.maximumStartingTimeInMilliseconds();
    int socketServiceStartingTime = socketTransport.maximumStartingTimeInMilliseconds();

    return Math.max(Math.max(httpServiceStartingTime, webSocketServiceStartingTime), socketServiceStartingTime);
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

    webSocketService.setConnectionFilter(connectionFilter);
    socketService.setConnectionFilter(connectionFilter);
    sessionManager.configureConnectionFilter(connectionFilter);
  }

  @Override
  public void setWebSocketConsumerWorkers(int workerSize) {
    webSocketService.setConsumerWorkerSize(workerSize);
  }

  @Override
  public void setWebSocketProducerWorkers(int workerSize) {
    webSocketService.setProducerWorkerSize(workerSize);
  }

  @Override
  public void setWebSocketSenderBufferSize(int bufferSize) {
    webSocketService.setSenderBufferSize(bufferSize);
  }

  @Override
  public void setWebSocketReceiverBufferSize(int bufferSize) {
    webSocketService.setReceiverBufferSize(bufferSize);
  }

  @Override
  public void setWebSocketUsingSsl(boolean usingSsl) {
    webSocketService.setUsingSsl(usingSsl);
  }

  @Override
  public void setSocketAcceptorServerAddress(String serverAddress) {
    datagramAddress = serverAddress;
    socketService.setAcceptorServerAddress(serverAddress);
    webSocketService.setServerAddress(serverAddress);
  }

  @Override
  public void setSocketAcceptorWorkers(int workerSize) {
    socketService.setAcceptorWorkerSize(workerSize);
  }

  @Override
  public void setSocketReaderWorkers(int workerSize) {
    datagramReaders = workerSize;
    socketService.setReaderWorkerSize(workerSize);
  }

  @Override
  public void setSocketWriterWorkers(int workerSize) {
    socketService.setWriterWorkerSize(workerSize);
  }

  @Override
  public void setSocketAcceptorBufferSize(int bufferSize) {
    socketService.setAcceptorBufferSize(bufferSize);
  }

  @Override
  public void setSocketReaderBufferSize(int bufferSize) {
    datagramBufferSize = bufferSize;
    socketService.setReaderBufferSize(bufferSize);
  }

  @Override
  public void setSocketWriterBufferSize(int bufferSize) {
    socketService.setWriterBufferSize(bufferSize);
  }

  @Override
  public void setSocketConfigurations(SocketConfiguration tcpSocketConfiguration,
                                      SocketConfiguration udpChannelConfiguration,
                                      SocketConfiguration webSocketConfiguration) {
    if (tcpSocketConfiguration != null) {
      socketServiceInitialized = true;
      socketService.setSocketConfigurations(tcpSocketConfiguration, udpChannelConfiguration);
    } else if (udpChannelConfiguration != null) {
      independentUdp = udpChannelConfiguration;
    }

    if (webSocketConfiguration != null) {
      webSocketServiceInitialized = true;
      webSocketService.setWebSocketConfiguration(webSocketConfiguration);
    }
  }

  @Override
  public void setSessionMaxIdleTimeInSeconds(int seconds) {
    sessionManager.configureMaxIdleTimeInSeconds(seconds);
  }

  @Override
  public void setSessionSlowConsumingInboundQueueWarningThreshold(int threshold) {
    sessionManager.configureSlowConsumingInboundQueueWarningThreshold(threshold);
  }

  @Override
  public void setSessionSlowConsumingOutboundQueueWarningThreshold(int threshold) {
    sessionManager.configureSlowConsumingOutboundQueueWarningThreshold(threshold);
  }

  @Override
  public void setSessionOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy) {
    sessionManager.configureOutboundQueuePolicy(outboundQueuePolicy);
  }

  @Override
  public void setSessionInboundQueueSize(int queueSize) {
    sessionManager.configureInboundQueueSize(queueSize);
  }

  @Override
  public void setSessionOutboundQueueSize(int queueSize) {
    sessionManager.configureOutboundQueueSize(queueSize);
  }

  @Override
  public void setPacketEncoder(BinaryPacketEncoder packetEncoder) {
    stagedEncoder = packetEncoder;
    socketService.setPacketEncoder(packetEncoder);
    webSocketService.setPacketEncoder(packetEncoder);
  }

  @Override
  public void setPacketDecoder(BinaryPacketDecoder packetDecoder) {
    stagedDecoder = packetDecoder;
    socketService.setPacketDecoder(packetDecoder);
    webSocketService.setPacketDecoder(packetDecoder);
  }

  @Override
  public void setDatagramPacketPolicy(DatagramPacketPolicy datagramPacketPolicy) {
    datagramPolicy = datagramPacketPolicy;
    socketService.setDatagramPacketPolicy(datagramPacketPolicy);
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

    var socketSessions = response.getRecipientSocketConnections();
    if (socketSessions != null) {
      var remaining = new ArrayList<Connection>();
      for (Connection session : socketSessions) {
        if (session.isStagedTcp()) {
          sendProviderPacket(response, markedAsLast, session, TransportType.TCP);
        } else {
          remaining.add(session);
        }
      }
      if (!remaining.isEmpty()) {
        writeLegacyTcp(response, markedAsLast, remaining);
      }
    }

    var datagramSessions = response.getRecipientDatagramConnections();
    if (datagramSessions != null) {
      var remaining = new ArrayList<Connection>();
      for (Connection session : datagramSessions) {
        if (session.isStagedTcp()) {
          sendProviderPacket(response, false, session, TransportType.UDP);
        } else {
          remaining.add(session);
        }
      }
      if (!remaining.isEmpty()) {
        writeLegacyUdp(response, remaining);
      }
    }

    var webSocketSessions = response.getRecipientWebSocketConnections();
    if (webSocketSessions != null) {
      var packet = createPacket(response, webSocketSessions, TransportType.WEB_SOCKET);
      packet.setMarkedAsLast(markedAsLast);
      webSocketService.write(packet);
      webSocketSessions.forEach(
          session -> eventManager.emit(ServerEvent.SESSION_WRITE_MESSAGE, session, packet));
    }
  }

  private void sendProviderPacket(OutboundDispatch response, boolean markedAsLast,
      Connection session, TransportType type) {
    var primary = configuredTcp;
    var pilot = stagedTcp;
    var target = primary != null && primary.owns(session) ? primary
        : pilot != null && pilot.owns(session) ? pilot : null;
    if (target == null) {
      // A stale physical route must never fall back to the original socket writer.
      return;
    }
    var packet = createPacket(response, List.of(session), type);
    packet.setRecipients(null);
    packet.setMarkedAsLast(markedAsLast);
    target.send(session, packet);
    eventManager.emit(ServerEvent.SESSION_WRITE_MESSAGE, session, packet);
  }

  private void writeLegacyTcp(OutboundDispatch response, boolean markedAsLast,
      Collection<Connection> sessions) {
    var packet = createPacket(response, sessions, TransportType.TCP);
    packet.setMarkedAsLast(markedAsLast);
    socketService.write(packet);
    sessions.forEach(session -> eventManager.emit(ServerEvent.SESSION_WRITE_MESSAGE, session, packet));
  }

  private void writeLegacyUdp(OutboundDispatch response, Collection<Connection> sessions) {
    var packet = createPacket(response, sessions, TransportType.UDP);
    socketService.write(packet);
    sessions.forEach(session -> eventManager.emit(ServerEvent.SESSION_WRITE_MESSAGE, session, packet));
  }

  private Packet createPacket(OutboundDispatch response, Collection<Connection> recipients,
                              TransportType transportType) {
    var packet = PacketImpl.newInstance();
    packet.setDataType(response.getDataType());
    if (response.getDeliveryOptions() != null) {
      packet.setDeliveryOptions(response.getDeliveryOptions());
    }
    packet.setData(response.getContent().toBinaries());
    packet.needsEncrypted(response.needsEncrypted());
    packet.setRecipients(recipients);
    packet.setTransportType(transportType);

    return packet;
  }
}

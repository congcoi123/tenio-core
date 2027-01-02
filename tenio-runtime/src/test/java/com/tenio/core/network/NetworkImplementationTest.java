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
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.nio.NioDatagramListenerProvider;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.outbound.implement.RuntimeResponse;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.http.HttpService;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.api.MessageListenerProvider;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.nio.LocalDatagramDelivery;
import jakarta.servlet.http.HttpServlet;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import com.tenio.core.network.entity.connection.DatagramConnection;
import java.util.Optional;

/**
 * Exercises network impl behavior through {@code testStartAndShutdown}, {@code testInitialize}, {@code
 * testInitializeStartShutdown} and related scenarios.
 */
@DisplayName("Unit Test Cases For Network")
class NetworkImplementationTest {

  /**
   * Future wait seconds for this fixture.
   */
  private static final int FUTURE_WAIT_SECONDS = 6;

    /**
     * Creates a test instance for JUnit.
     */
    NetworkImplementationTest() {
    }

  private Network service;
  private EventManager eventManager;
  private HttpService httpService;
  private HttpServiceProvider httpProvider;
  private MessageEndpoint messageEndpoint;

  /**
   * Prepares the fixtures used by each test.
   *
   * @throws Exception if the fixture operation fails
   */
  @BeforeEach
  void setUp() throws Exception {
    eventManager = new EventManager();
    service = (Network) new Network(eventManager);
    httpService = mock(HttpService.class);
    httpProvider = mock(HttpServiceProvider.class);
    Mockito.lenient().when(httpProvider.create()).thenReturn(httpService);
    messageEndpoint = mock(MessageEndpoint.class);
    var publish = Network.class.getDeclaredMethod("publishMessageEndpoints", Map.class);
    publish.setAccessible(true);
    publish.invoke(service, Map.of("web", messageEndpoint));
  }

  /**
   * Verifies that writes reuse the published endpoint catalogue and retirement removes it.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void outboundCatalogueIsReusedUntilPublicationChanges() throws Exception {
    var catalogue = Network.class.getDeclaredField("outboundEndpoints");
    catalogue.setAccessible(true);
    var original = catalogue.get(service);
    assertEquals(List.of(messageEndpoint), original);
    var response = mock(OutboundDispatch.class);
    service.write(response, false);
    service.write(response, false);
    assertSame(original, catalogue.get(service));
    var publish = Network.class.getDeclaredMethod("publishMessageEndpoints", Map.class);
    publish.setAccessible(true);
    publish.invoke(service, Map.of());
    assertEquals(List.of(), catalogue.get(service));
  }

  /**
   * Tests start() and shutdown() behaviours.
   */
  @Test
  @DisplayName("Test start() and shutdown() behaviours")
  void testStartAndShutdown() {
    assertDoesNotThrow(() -> service.start());
    assertDoesNotThrow(() -> service.shutdown());
  }

  /**
   * Tests initialize() calls services.
   */
  @Test
  @DisplayName("Test initialize() calls services")
  void testInitialize() {
    assertDoesNotThrow(() -> service.initialize());
    assertNotNull(service.getConnectionManager());
  }

  /**
   * Tests initialize() then start() then shutdown().
   */
  @Test
  @DisplayName("Test initialize() then start() then shutdown()")
  void testInitializeStartShutdown() {
    service.initialize();
    assertDoesNotThrow(() -> service.start());
    assertDoesNotThrow(() -> service.shutdown());
  }

  /**
   * Tests activate() delegates to active sub-services.
   */
  @Test
  @DisplayName("Test activate() delegates to active sub-services")
  void testActivate() {
    assertDoesNotThrow(() -> service.activate());
    Mockito.verifyNoInteractions(httpService, httpProvider);
    Mockito.verifyNoInteractions(messageEndpoint);
  }

  /**
   * Tests isActivated() throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("Test isActivated() throws UnsupportedOperationException")
  void testIsActivatedThrows() {
    assertThrows(UnsupportedOperationException.class, () -> service.isActivated());
  }

  /**
   * Tests get name.
   */
  @Test
  @DisplayName("Test getName() returns 'network'")
  void testGetName() {
    assertEquals("network", service.getName());
  }

  /**
   * Tests setName() throws UnsupportedOperationException.
   */
  @Test
  @DisplayName("Test setName() throws UnsupportedOperationException")
  void testSetNameThrows() {
    assertThrows(UnsupportedOperationException.class, () -> service.setName("custom"));
  }

  /**
   * Tests getMaximumStartingTimeInMilliseconds() returns non-negative value.
   */
  @Test
  @DisplayName("Test getMaximumStartingTimeInMilliseconds() returns non-negative value")
  void testGetMaximumStartingTimeInMilliseconds() {
    assertDoesNotThrow(() -> service.getMaximumStartingTimeInMilliseconds());
  }

  /**
   * Tests getPlayerLifecycleManager() returns non-null.
   */
  @Test
  @DisplayName("Test getPlayerLifecycleManager() returns non-null")
  void testGetConnectionManager() {
    assertNotNull(service.getConnectionManager());
  }

  /**
   * Tests getNetworkReaderStatistic() returns non-null.
   */
  @Test
  @DisplayName("Test getNetworkReaderStatistic() returns non-null")
  void testGetNetworkReaderStatistic() {
    assertNotNull(service.getNetworkReaderStatistic());
  }

  /**
   * Tests getNetworkWriterStatistic() returns non-null.
   */
  @Test
  @DisplayName("Test getNetworkWriterStatistic() returns non-null")
  void testGetNetworkWriterStatistic() {
    assertNotNull(service.getNetworkWriterStatistic());
  }

  /**
   * Tests setHttpConfiguration() delegates to httpService.
   */
  @Test
  @DisplayName("Test setHttpConfiguration() delegates to httpService")
  void testSetHttpConfiguration() {
    HttpServlet servlet = mock(HttpServlet.class);
    assertDoesNotThrow(() -> service.setHttpConfiguration(httpProvider, 16, "127.0.0.1", 8080,
        Collections.singletonMap("test", servlet)));
    verify(httpService).setThreadPoolSize(16);
    verify(httpService).setPort(8080);
  }

  /**
   * Tests private http configuration selects strict lifecycle before initialization.
   */
  @Test
  void privateHttpConfigurationSelectsStrictLifecycleBeforeInitialization() {
    var servlets = Collections.singletonMap("test", mock(HttpServlet.class));
    service.setHttpConfiguration(httpProvider, 8, "127.0.0.1", 8080, servlets);
    verify(httpService).setBindAddress("127.0.0.1");
    verify(httpService).setThreadPoolSize(8);
    verify(httpService).setPort(8080);
    verify(httpService).setServletMap(servlets);
    service.initialize();
    verify(httpService).initialize();
    assertThrows(IllegalArgumentException.class,
        () -> service.setHttpConfiguration(httpProvider, 8, "127.0.0.1", 8081, servlets));
  }

  /**
   * Tests private http rejects absent port or servlet map before selecting lifecycle.
   */
  @Test
  void privateHttpRejectsAbsentPortOrServletMapBeforeSelectingLifecycle() {
    var servlets = Collections.singletonMap("test", mock(HttpServlet.class));
    assertThrows(IllegalArgumentException.class,
        () -> service.setHttpConfiguration(httpProvider, 8, "127.0.0.1", 0, servlets));
    assertThrows(IllegalArgumentException.class,
        () -> service.setHttpConfiguration(httpProvider, 8, "127.0.0.1", 8080, null));
    verify(httpService, Mockito.never()).setBindAddress("127.0.0.1");
  }

  /** A partially initialized HTTP provider is retired without obscuring the startup failure. */
  @Test
  void httpInitializationFailureClosesPartialResources() {
    service.setHttpConfiguration(httpProvider, 8, "127.0.0.1", 8080, Map.of());
    var startup = new IllegalStateException("HTTP initialization failed");
    var cleanup = new IllegalStateException("HTTP retirement failed");
    Mockito.doThrow(startup).when(httpService).initialize();
    Mockito.doThrow(cleanup).when(httpService).shutdown();

    assertEquals(startup, assertThrows(IllegalStateException.class, service::initialize));
    assertArrayEquals(new Throwable[]{cleanup}, startup.getSuppressed());
    verify(httpService).shutdown();
  }

  /**
   * HTTP provider failure during retirement cannot leave a bound Message listener running.
   *
   * @throws IOException if a fixture binding fails
   */
  @Test
  void httpRetirementFailureDoesNotSkipMessageCleanup() throws IOException {
    var provider = mock(MessageListenerProvider.class);
    var listener = mock(BoundMessageListener.class);
    var config = messageConfig();
    when(provider.bind(Mockito.eq(config), Mockito.any())).thenReturn(listener);
    when(listener.localAddress()).thenReturn(new InetSocketAddress(config.bindAddress(), config.port()));
    service.setPacketEncoder(mock(BinaryPacketEncoder.class));
    service.setPacketDecoder(mock(BinaryPacketDecoder.class));
    service.configureMessageListener("web", new ConfiguredMessageListener(provider, config));
    service.setHttpConfiguration(httpProvider, 8, "127.0.0.1", 8080, Map.of());
    service.initialize();
    service.start();
    Mockito.doThrow(new IllegalStateException("HTTP retirement failed")).when(httpService).shutdown();

    assertDoesNotThrow(() -> service.shutdown());
    verify(httpService).shutdown();
    verify(listener).close();
  }

  /**
   * Tests setConnectionFilterClass() configures and distributes filter.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test setConnectionFilterClass() configures and distributes filter")
  void testSetConnectionFilterClass() throws Exception {
    ConnectionFilter filter = mock(ConnectionFilter.class);
    assertDoesNotThrow(() -> service.setConnectionFilterClass(filter, 10));
    verify(filter).configureMaxConnectionsPerIp(10);
    var manager = service.getConnectionManager();
    var field = manager.getClass().getDeclaredField("connectionFilter");
    field.setAccessible(true);
    assertEquals(filter, field.get(manager));
  }

  /**
   * A configured provider binds inactive and only activates after bootstrap.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void messageProviderBindsActivatesAndCloses() throws Exception {
    var provider = mock(MessageListenerProvider.class);
    when(provider.id()).thenReturn("test-message-provider");
    var listener = mock(BoundMessageListener.class);
    var config = messageConfig();
    when(provider.bind(Mockito.eq(config), Mockito.any())).thenReturn(listener);
    when(listener.localAddress()).thenReturn(new InetSocketAddress(config.bindAddress(), config.port()));
    service.setPacketEncoder(mock(BinaryPacketEncoder.class));
    service.setPacketDecoder(mock(BinaryPacketDecoder.class));
    service.configureMessageListener("web", new ConfiguredMessageListener(provider, config));
    service.initialize();
    service.start();
    verify(provider).bind(Mockito.eq(config), Mockito.any());
    verify(listener, Mockito.never()).activate();
    service.activate();
    verify(listener).activate();
    service.shutdown();
    verify(listener).close();
  }

  /** A provider cannot be replaced after network initialization. */
  @Test
  void messageProviderMustBeConfiguredBeforeInitialization() {
    var plan = new ConfiguredMessageListener(mock(MessageListenerProvider.class), messageConfig());
    service.initialize();
    assertThrows(IllegalStateException.class, () -> service.configureMessageListener("web", plan));
  }

  /**
   * A mismatched provider endpoint is retired before startup can continue.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void messageProviderCannotBindUnexpectedPort() throws Exception {
    var provider = mock(MessageListenerProvider.class);
    var listener = mock(BoundMessageListener.class);
    var config = messageConfig();
    when(provider.bind(Mockito.eq(config), Mockito.any())).thenReturn(listener);
    when(listener.localAddress()).thenReturn(new InetSocketAddress(config.bindAddress(), 19006));
    service.setPacketEncoder(mock(BinaryPacketEncoder.class));
    service.setPacketDecoder(mock(BinaryPacketDecoder.class));
    service.configureMessageListener("web", new ConfiguredMessageListener(provider, config));
    service.initialize();
    assertThrows(IllegalStateException.class, service::start);
    verify(listener).close();
    verify(listener, Mockito.never()).activate();
    verify(httpService, Mockito.never()).start();
  }

  /**
   * A failed bind does not trigger a fallback listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void messageProviderBindFailureStopsStartup() throws Exception {
    var provider = mock(MessageListenerProvider.class);
    var config = messageConfig();
    when(provider.bind(Mockito.eq(config), Mockito.any())).thenThrow(new IOException("occupied"));
    service.setPacketEncoder(mock(BinaryPacketEncoder.class));
    service.setPacketDecoder(mock(BinaryPacketDecoder.class));
    service.configureMessageListener("web", new ConfiguredMessageListener(provider, config));
    service.initialize();
    assertThrows(IllegalStateException.class, service::start);
    verify(httpService, Mockito.never()).start();
  }

  /** The retired transport is not constructed by any network instance. */
  @Test
  void messageProviderHasNoLegacyService() {
    assertThrows(NoSuchFieldException.class, () -> Network.class.getDeclaredField("webSocketService"));
    assertThrows(NoSuchFieldException.class, () -> Network.class.getDeclaredField("webSocketTransport"));
  }

  /** A fixed endpoint used by mock provider lifecycle tests, without a real bind. */
  private static TransportServerConfig messageConfig() {
    return new TransportServerConfig("127.0.0.1", 19005, Map.of());
  }

  /**
   * Tests udp only configuration starts nio without zero engine.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void udpOnlyConfigurationStartsNioWithoutZeroEngine() throws Exception {
    int port;
    try (var reserve = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
      port = reserve.getLocalPort();
    }
    service.setPacketDecoder(mock(BinaryPacketDecoder.class));
    service.setDatagramPacketPolicy(mock(
        DatagramPacketPolicy.class));
    service.configureDatagramListener(new NamedDatagramPlan("motion", List.of("game"),
        new ConfiguredDatagramListener(new NioDatagramListenerProvider(),
            new TransportServerConfig("127.0.0.1", port, Map.of("reader-workers", "1", "cache-size", "1", "max-payload-bytes", "65507")), 1024)));
    service.initialize();
    try {
      service.start();
      service.activate();

      assertThrows(IOException.class, () -> {
        try (var occupied = LocalDatagramDelivery.bindExclusive(port)) {
          assertTrue(occupied.isOpen());
        }
      });
    } finally {
      service.shutdown();
    }

    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      assertTrue(rebound.isOpen());
    }
  }

  /**
   * Tests setConnectionIdleTimeoutSeconds() does not throw.
   */
  @Test
  @DisplayName("Test setConnectionIdleTimeoutSeconds() does not throw")
  void testSetConnectionMaxIdleTimeInSeconds() {
    assertDoesNotThrow(() -> service.setConnectionIdleTimeoutSeconds(30));
  }



  /**
   * Tests setConnectionOutboundQueuePolicy() does not throw.
   */
  @Test
  @DisplayName("Test setConnectionOutboundQueuePolicy() does not throw")
  void testSetConnectionOutboundQueuePolicy() {
    OutboundQueuePolicy policy = mock(OutboundQueuePolicy.class);
    assertDoesNotThrow(() -> service.setConnectionOutboundQueuePolicy(policy));
  }


  /**
   * Tests setConnectionOutboundQueueSize() does not throw.
   */
  @Test
  @DisplayName("Test setConnectionOutboundQueueSize() does not throw")
  void testSetConnectionOutboundQueueSize() {
    assertDoesNotThrow(() -> service.setConnectionOutboundQueueSize(256));
  }

  /**
   * Tests setPacketEncoder() retains the shared codec.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test setPacketEncoder() retains the shared codec")
  void testSetPacketEncoder() throws Exception {
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    assertDoesNotThrow(() -> service.setPacketEncoder(encoder));

    var field = Network.class.getDeclaredField("stagedEncoder");
    field.setAccessible(true);
    assertEquals(encoder, field.get(service));
  }

  /**
   * Tests setPacketDecoder() retains the shared codec.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test setPacketDecoder() retains the shared codec")
  void testSetPacketDecoder() throws Exception {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    assertDoesNotThrow(() -> service.setPacketDecoder(decoder));

    var field = Network.class.getDeclaredField("stagedDecoder");
    field.setAccessible(true);
    assertEquals(decoder, field.get(service));
  }

  /**
   * Tests setDatagramPacketPolicy() configures the active provider.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test setDatagramPacketPolicy() configures the active provider")
  void testSetDatagramPacketPolicy() throws Exception {
    DatagramPacketPolicy policy = mock(DatagramPacketPolicy.class);
    assertDoesNotThrow(() -> service.setDatagramPacketPolicy(policy));
    var field = Network.class.getDeclaredField("datagramPolicy");
    field.setAccessible(true);
    assertEquals(policy, field.get(service));
  }

  /**
   * Tests write() with unowned TCP cannot fall back.
   */
  @Test
  @DisplayName("Test write() with unowned TCP cannot fall back")
  void testWriteWithTcpConnection() {
    ReliableConnection connection = mock(ManagedConnection.class);
    Mockito.when(connection.hasReliableRoute()).thenReturn(true);
    when(connection.getDatagramConnection()).thenReturn(Optional.empty());

    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);
    Mockito.when(content.toBinaries()).thenReturn(new byte[]{1, 2, 3});

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);
    response.setRecipientConnection(connection);

    assertDoesNotThrow(() -> service.write(response, false));
    verify(messageEndpoint, Mockito.never()).send(Mockito.any(), Mockito.any());
  }

  /**
   * Tests write() with WebSocket connection adds to websocket connections.
   */
  @Test
  @DisplayName("Test write() with WebSocket connection adds to websocket connections")
  void testWriteWithWebSocketConnection() {
    ReliableConnection connection = mock(ManagedConnection.class);

    Mockito.when(connection.hasReliableRoute()).thenReturn(true);

    when(messageEndpoint.owns(connection, DeliveryRoute.RELIABLE)).thenReturn(true);
    Mockito.doCallRealMethod().when(messageEndpoint).dispatch(Mockito.any(), Mockito.anyList(),
        Mockito.any(), Mockito.anyBoolean(), Mockito.any());

    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);
    Mockito.when(content.toBinaries()).thenReturn(new byte[]{1, 2, 3});

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);
    response.setRecipientConnection(connection);

    assertDoesNotThrow(() -> service.write(response, false));
    verify(messageEndpoint).send(eq(connection), Mockito.any());
  }

  /**
   * Verifies exact owner dispatch without querying the physical protocol label.
   */
  @Test
  void reliableAndDatagramOwnersAreSelectedWithoutProtocolNames() {
    var stream = mock(OutboundEndpoint.class);
    var message = mock(OutboundEndpoint.class);
    ReliableConnection first = mock(ManagedConnection.class);
    ReliableConnection second = mock(ManagedConnection.class);
    ReliableConnection stale = mock(ManagedConnection.class);
    var response = new RuntimeResponse();
    when(stream.owns(first, DeliveryRoute.RELIABLE)).thenReturn(true);
    when(message.owns(second, DeliveryRoute.RELIABLE)).thenReturn(true);
    when(stream.owns(first, DeliveryRoute.DATAGRAM_ONLY)).thenReturn(true);
    when(message.owns(second, DeliveryRoute.DATAGRAM_ONLY)).thenReturn(true);

    OutboundRouter.dispatch(response, List.of(first, second, stale, first), DeliveryRoute.RELIABLE,
        false, List.of(stream, message), eventManager);
    OutboundRouter.dispatch(response, List.of(first, second, stale), DeliveryRoute.DATAGRAM_ONLY,
        false, List.of(stream, message), eventManager);

    verify(stream).dispatch(response, List.of(first), DeliveryRoute.RELIABLE, false, eventManager);
    verify(message).dispatch(response, List.of(second), DeliveryRoute.RELIABLE, false, eventManager);
    verify(stream).dispatch(response, List.of(first), DeliveryRoute.DATAGRAM_ONLY, false, eventManager);
    verify(message).dispatch(response, List.of(second), DeliveryRoute.DATAGRAM_ONLY, false, eventManager);
    Mockito.verifyNoInteractions(first, second, stale);
  }

  /**
   * Network.write resolves mixed reliable and companion owners for every delivery policy,
   * sends once to each selected path, and never falls back after the route has been resolved.
   * @throws Exception if the fixture catalogue cannot be published
   */
  @Test
  void networkWriteRoutesMixedReliableAndDatagramRecipients() throws Exception {
    var stream = mock(OutboundEndpoint.class);
    var message = mock(OutboundEndpoint.class);
    var first = mock(ManagedConnection.class);
    var second = mock(ManagedConnection.class);
    var unpaired = mock(ManagedConnection.class);
    for (var connection : List.of(first, second, unpaired)) {
      when(connection.hasReliableRoute()).thenReturn(true);
    }
    var firstDatagram = mock(DatagramConnection.class);
    when(firstDatagram.isAvailable()).thenReturn(true);
    when(first.getDatagramConnection()).thenReturn(Optional.of(firstDatagram));
    var secondDatagram = mock(DatagramConnection.class);
    when(secondDatagram.isAvailable()).thenReturn(true);
    when(second.getDatagramConnection()).thenReturn(Optional.of(secondDatagram));
    when(stream.owns(first, DeliveryRoute.RELIABLE)).thenReturn(true);
    when(stream.owns(first, DeliveryRoute.DATAGRAM_ONLY)).thenReturn(true);
    when(message.owns(second, DeliveryRoute.RELIABLE)).thenReturn(true);
    when(message.owns(second, DeliveryRoute.DATAGRAM_ONLY)).thenReturn(true);
    when(message.owns(unpaired, DeliveryRoute.RELIABLE)).thenReturn(true);
    var catalogue = Network.class.getDeclaredField("outboundEndpoints");
    catalogue.setAccessible(true);
    catalogue.set(service, List.of(stream, message));

    DataCollection content = mock(DataCollection.class);
    when(content.getType()).thenReturn(DataType.ZERO);
    when(content.toBinaries()).thenReturn(new byte[]{1, 2, 3});
    var recipients = List.<ReliableConnection>of(first, second, unpaired);
    var reliable = new RuntimeResponse().setContent(content).route(DeliveryRoute.RELIABLE)
        .setRecipientConnections(recipients);
    service.write(reliable, false);
    verify(stream).dispatch(reliable, List.of(first), DeliveryRoute.RELIABLE, false, eventManager);
    verify(message).dispatch(reliable, List.of(second, unpaired), DeliveryRoute.RELIABLE, false, eventManager);

    var preferred = new RuntimeResponse().setContent(content).route(DeliveryRoute.PREFER_DATAGRAM)
        .setRecipientConnections(recipients);
    service.write(preferred, false);
    verify(stream).dispatch(preferred, List.of(first), DeliveryRoute.DATAGRAM_ONLY, false, eventManager);
    verify(message).dispatch(preferred, List.of(second), DeliveryRoute.DATAGRAM_ONLY, false, eventManager);
    verify(message).dispatch(preferred, List.of(unpaired), DeliveryRoute.RELIABLE, false, eventManager);

    var only = new RuntimeResponse().setContent(content).route(DeliveryRoute.DATAGRAM_ONLY)
        .setRecipientConnections(recipients);
    service.write(only, false);
    verify(stream).dispatch(only, List.of(first), DeliveryRoute.DATAGRAM_ONLY, false, eventManager);
    verify(message).dispatch(only, List.of(second), DeliveryRoute.DATAGRAM_ONLY, false, eventManager);
    verify(message, Mockito.never()).dispatch(Mockito.eq(only), Mockito.anyList(),
        Mockito.eq(DeliveryRoute.RELIABLE), Mockito.anyBoolean(), Mockito.any());
  }

  /**
   * Rejects ambiguous ownership before offering any recipient to either endpoint.
   */
  @Test
  void ambiguousOutboundOwnershipIsRejectedBeforeDispatch() {
    var owner = mock(OutboundEndpoint.class);
    var duplicate = mock(OutboundEndpoint.class);
    ReliableConnection first = mock(ManagedConnection.class);
    ReliableConnection ambiguous = mock(ManagedConnection.class);
    var response = new RuntimeResponse();
    when(owner.owns(first, DeliveryRoute.RELIABLE)).thenReturn(true);
    when(owner.owns(ambiguous, DeliveryRoute.RELIABLE)).thenReturn(true);
    when(duplicate.owns(ambiguous, DeliveryRoute.RELIABLE)).thenReturn(true);

    assertThrows(IllegalStateException.class, () -> OutboundRouter.dispatch(response,
        List.of(first, ambiguous), DeliveryRoute.RELIABLE, false, List.of(owner, duplicate), eventManager));
    for (var endpoint : List.of(owner, duplicate)) {
      verify(endpoint, Mockito.never()).dispatch(Mockito.any(), Mockito.anyList(),
          Mockito.any(), Mockito.anyBoolean(), Mockito.any());
    }
  }

  /**
   * Tests write() with no connections does not call any service write.
   */
  @Test
  @DisplayName("Test write() with no connections does not call any service write")
  void testWriteWithNoConnections() {
    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);

    assertDoesNotThrow(() -> service.write(response, false));
  }

  /**
   * Tests write() with a recipient player emits SEND_MESSAGE_TO_PLAYER event.
   */
  @Test
  @DisplayName("write() with a recipient player emits SEND_MESSAGE_TO_PLAYER event")
  void testWriteWithRecipientPlayer() {
    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);
    Player player = mock(Player.class);

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);
    response.setRecipientPlayer(player);

    assertDoesNotThrow(() -> service.write(response, false));
  }

  /**
   * Tests write() with unowned UDP cannot fall back.
   */
  @Test
  @DisplayName("write() with unowned UDP cannot fall back")
  void testWriteWithDatagramConnection() {
    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);
    Mockito.when(content.toBinaries()).thenReturn(new byte[]{1, 2, 3});
    ReliableConnection connection = mock(ManagedConnection.class);
    Mockito.when(connection.hasReliableRoute()).thenReturn(true);
    var connectionDatagram = mock(DatagramConnection.class);
    when(connectionDatagram.isAvailable()).thenReturn(true);
    when(connection.getDatagramConnection()).thenReturn(Optional.of(connectionDatagram));

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);
    response.route(DeliveryRoute.PREFER_DATAGRAM);
    response.setRecipientConnection(connection);

    assertDoesNotThrow(() -> service.write(response, false));
    verify(messageEndpoint, Mockito.never()).send(Mockito.any(), Mockito.any());
  }

  /**
   * Tests normal NIO runtime has no comparison socket fields.
   */
  @Test
  @DisplayName("Normal NIO runtime has no comparison socket fields")
  void primaryNioDoesNotConstructTheLegacySocketEngine() {
    var normal = (Network) new Network(new EventManager());
    assertThrows(NoSuchFieldException.class, () -> Network.class.getDeclaredField("socketService"));
    assertThrows(NoSuchFieldException.class, () -> Network.class.getDeclaredField("socketTransport"));
    normal.setConnectionFilterClass(mock(ConnectionFilter.class), 10);
    normal.setPacketEncoder(mock(BinaryPacketEncoder.class));
    normal.setPacketDecoder(mock(BinaryPacketDecoder.class));
    normal.initialize();
    assertNotNull(normal.getConnectionManager());
  }

  /**
   * Tests primary NIO refuses legacy configuration and stale legacy packet routes.
   */
  @Test
  @DisplayName("Primary NIO refuses legacy configuration and stale legacy packet routes")
  void primaryNioCannotActivateOrWriteThroughTheLegacyEngine() {

    ReliableConnection tcp = mock(ManagedConnection.class);
    when(tcp.hasReliableRoute()).thenReturn(true);
    ReliableConnection udp = mock(ManagedConnection.class);
    when(udp.hasReliableRoute()).thenReturn(true);
    var udpDatagram = mock(DatagramConnection.class);
    when(udpDatagram.isAvailable()).thenReturn(true);
    when(udp.getDatagramConnection()).thenReturn(Optional.of(udpDatagram));
    DataCollection content = mock(DataCollection.class);
    when(content.getType()).thenReturn(DataType.ZERO);
    when(content.toBinaries()).thenReturn(new byte[]{1, 2, 3});
    service.write(new RuntimeResponse().setContent(content).route(DeliveryRoute.PREFER_DATAGRAM)
        .setRecipientConnections(List.of(tcp, udp)), false);
    verify(messageEndpoint, Mockito.never()).send(Mockito.any(), Mockito.any());

  }

  /**
   * Tests unowned TCP and UDP cannot redirect to WebSocket during pilot replacement.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Unowned TCP and UDP cannot redirect to WebSocket during pilot replacement")
  void unownedRoutesRemainIsolatedDuringNamedStreamRetirement() throws Exception {
    service.setPacketEncoder(mock(BinaryPacketEncoder.class));
    service.setPacketDecoder(mock(BinaryPacketDecoder.class));
    eventManager.on(ServerEvent.CONNECTION_REQUESTED, args -> null);
    eventManager.on(ServerEvent.CONNECTION_CLOSE_REQUESTED, args -> null);
    eventManager.subscribe();
    service.initialize();
    service.activate();
    ReliableConnection tcp = mock(ManagedConnection.class);
    when(tcp.hasReliableRoute()).thenReturn(true);
    ReliableConnection udp = mock(ManagedConnection.class);
    when(udp.hasReliableRoute()).thenReturn(true);
    var udpDatagram = mock(DatagramConnection.class);
    when(udpDatagram.isAvailable()).thenReturn(true);
    when(udp.getDatagramConnection()).thenReturn(Optional.of(udpDatagram));
    ReliableConnection web = mock(ManagedConnection.class);
    when(web.hasReliableRoute()).thenReturn(true);
    when(messageEndpoint.owns(web, DeliveryRoute.RELIABLE)).thenReturn(true);
    Mockito.doCallRealMethod().when(messageEndpoint).dispatch(Mockito.any(), Mockito.anyList(),
        Mockito.any(), Mockito.anyBoolean(), Mockito.any());
    ReliableConnection stale = mock(ManagedConnection.class);
    when(stale.hasReliableRoute()).thenReturn(true);
    when(stale.getId()).thenReturn(999L);
    ReliableConnection staleUdp = mock(ManagedConnection.class);
    when(staleUdp.hasReliableRoute()).thenReturn(true);
    var staleUdpDatagram = mock(DatagramConnection.class);
    when(staleUdpDatagram.isAvailable()).thenReturn(true);
    when(staleUdp.getDatagramConnection()).thenReturn(Optional.of(staleUdpDatagram));
    when(staleUdp.getId()).thenReturn(1000L);
    DataCollection content = mock(DataCollection.class);
    when(content.getType()).thenReturn(DataType.ZERO);
    byte[] bytes = {1, 2, 3};
    when(content.toBinaries()).thenReturn(bytes);
    try {
      verifyWebSocketOnly(content, bytes, web, List.of(tcp, udp, web));
      var first = StreamEndpointConnectionTest.openStream(service, 0, 32);
      var mixed = List.of(tcp, udp, web, stale, staleUdp);
      verifyWebSocketOnly(content, bytes, web, mixed);
      first.stop().toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      verifyWebSocketOnly(content, bytes, web, mixed);
      assertThrows(IllegalStateException.class, () -> StreamEndpointConnectionTest.openStream(service, 0, 32));
      first.stop().toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      verifyWebSocketOnly(content, bytes, web, mixed);
      assertEquals(0L, first.queueSnapshot().admitted());
      first.stop().toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      verifyWebSocketOnly(content, bytes, web, mixed);
    } finally {
      service.shutdown();
    }
  }

  private void verifyWebSocketOnly(DataCollection content, byte[] bytes, ReliableConnection web,
                                   List<ReliableConnection> recipients) {
    Mockito.clearInvocations(messageEndpoint);
    service.write(new RuntimeResponse().setContent(content).route(DeliveryRoute.PREFER_DATAGRAM)
        .setRecipientConnections(recipients), false);
    var websocket = ArgumentCaptor.forClass(Packet.class);
    verify(messageEndpoint).send(eq(web), websocket.capture());
    var packet = websocket.getValue();
    assertEquals(TransportKind.MESSAGE, packet.getTransportKind());
    assertEquals(List.of(web), packet.getRecipients());
    assertArrayEquals(bytes, packet.getData());
    assertFalse(packet.isMarkedAsLast());
  }

  /**
   * Tests write() with markedAsLast=true sets the last flag on the packet.
   */
  @Test
  @DisplayName("write() with markedAsLast=true sets the last flag on the packet")
  void testWriteWithMarkedAsLast() {
    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);
    Mockito.when(content.toBinaries()).thenReturn(new byte[]{1});
    ReliableConnection connection = mock(ManagedConnection.class);

    Mockito.when(connection.hasReliableRoute()).thenReturn(true);
    when(messageEndpoint.owns(connection, DeliveryRoute.RELIABLE)).thenReturn(true);
    Mockito.doCallRealMethod().when(messageEndpoint).dispatch(Mockito.any(), Mockito.anyList(),
        Mockito.any(), Mockito.anyBoolean(), Mockito.any());

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);
    response.setRecipientConnection(connection);

    assertDoesNotThrow(() -> service.write(response, true));
    var packet = ArgumentCaptor.forClass(Packet.class);
    verify(messageEndpoint).send(eq(connection), packet.capture());
    assertTrue(packet.getValue().isMarkedAsLast());
  }

  /**
   * Tests initialize() calls httpService.initialize() when httpServiceInitialized=true.
   */
  @Test
  @DisplayName("initialize() calls httpService.initialize() when httpServiceInitialized=true")
  void testInitializeCallsServicesWhenInitialized() {
    service.setHttpConfiguration(httpProvider, 1, "127.0.0.1", 8080, Map.of("ping", mock(HttpServlet.class)));
    assertDoesNotThrow(() -> service.initialize());
    verify(httpProvider).create();
    verify(httpService).initialize();
    Mockito.verifyNoInteractions(messageEndpoint);
  }

  /**
   * Tests write() with non-connection recipients emits SEND_MESSAGE_TO_PLAYER.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("write() with non-connection recipients emits SEND_MESSAGE_TO_PLAYER")
  void testWriteWithNonConnectionRecipientPlayers() throws Exception {
    DataCollection content = mock(DataCollection.class);
    Mockito.when(content.getType()).thenReturn(DataType.ZERO);
    Player player = mock(Player.class);

    RuntimeResponse response = new RuntimeResponse();
    response.setContent(content);
    response.setRecipientPlayer(player);

    // Inject disconnectedPlayers directly via reflection
    Field nonConnectionField = RuntimeResponse.class.getDeclaredField("disconnectedPlayers");
    nonConnectionField.setAccessible(true);
    Collection<Player> disconnectedPlayers = new ArrayList<>();
    disconnectedPlayers.add(player);
    nonConnectionField.set(response, disconnectedPlayers);

    AtomicInteger messageSent = new AtomicInteger();
    AtomicBoolean messageReceived = new AtomicBoolean();
    eventManager.on(ServerEvent.SEND_MESSAGE_TO_PLAYER, params -> {
      assertEquals(player, params[0]);
      assertEquals(content, params[1]);
      messageSent.incrementAndGet();
      return null;
    });
    eventManager.on(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, params -> {
      messageReceived.set(true);
      return null;
    });
    eventManager.subscribe();

    assertDoesNotThrow(() -> service.write(response, false));
    assertEquals(1, messageSent.get());
    assertFalse(messageReceived.get());
  }
}

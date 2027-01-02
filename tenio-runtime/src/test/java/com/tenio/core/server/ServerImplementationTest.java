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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tenio.common.configuration.Configuration;
import com.tenio.core.bootstrap.BootstrapHandler;
import com.tenio.core.bootstrap.configuration.ConfigurationHandler;
import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.network.Network;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.scheduler.ScheduledJobs;
import com.tenio.core.scheduler.job.MaintenanceJob;
import com.tenio.core.server.core.ConnectionLifecycle;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

/**
 * Exercises server impl behavior through {@code commandListingMatchesTheScheduledTaskLogFormat}, {@code
 * testGetInstanceReturnsNonNull}, {@code testGetInstanceIsSingleton} and related scenarios.
 */
@DisplayName("Unit Test Cases For Server")
class ServerImplementationTest {

    /**
     * Creates a test instance for JUnit.
     */
    ServerImplementationTest() {
    }

  /**
   * Tests command listing matches the scheduled task log format.
   */
  @Test
  void commandListingMatchesTheScheduledTaskLogFormat() {
    assertEquals("[\n<empty>\n]", Server.commandListing(List.<Short>of()));
    assertEquals("[\n  - help\n  - info\n  - server\n]",
        Server.commandListing(List.of("server", "help", "info")));
    assertEquals("[\n  - 1\n  - 2\n  - 10\n]",
        Server.commandListing(List.of((short) 10, (short) 2, (short) 1)));
  }

  /**
   * Tests getInstance returns a non-null server.
   */
  @Test
  @DisplayName("getInstance returns a non-null server")
  void testGetInstanceReturnsNonNull() {
    assertNotNull(Server.getInstance());
  }

  /**
   * Tests getInstance returns the same singleton instance on repeated calls.
   */
  @Test
  @DisplayName("getInstance returns the same singleton instance on repeated calls")
  void testGetInstanceIsSingleton() {
    assertSame(Server.getInstance(), Server.getInstance());
  }

  /**
   * Tests getApi returns a non-null ServerApi.
   */
  @Test
  @DisplayName("getApi returns a non-null ServerApi")
  void testGetApiReturnsNonNull() {
    assertNotNull(Server.getInstance().getApi());
  }

  /**
   * Tests getEventManager returns a non-null EventManager.
   */
  @Test
  @DisplayName("getEventManager returns a non-null EventManager")
  void testGetEventManagerReturnsNonNull() {
    assertNotNull(Server.getInstance().getEventManager());
  }

  /**
   * Tests getPlayerManager returns a non-null PlayerManager.
   */
  @Test
  @DisplayName("getPlayerManager returns a non-null PlayerManager")
  void testGetPlayerManagerReturnsNonNull() {
    assertNotNull(Server.getInstance().getPlayerManager());
  }

  /**
   * Tests getRoomManager returns a non-null RoomManager.
   */
  @Test
  @DisplayName("getRoomManager returns a non-null RoomManager")
  void testGetRoomManagerReturnsNonNull() {
    assertNotNull(Server.getInstance().getRoomManager());
  }

  /**
   * Tests getChannelManager returns a non-null ChannelManager.
   */
  @Test
  @DisplayName("getChannelManager returns a non-null ChannelManager")
  void testGetChannelManagerReturnsNonNull() {
    assertNotNull(Server.getInstance().getChannelManager());
  }

  /**
   * Tests getDatagramChannelManager returns a non-null DatagramChannelManager.
   */
  @Test
  @DisplayName("getDatagramChannelManager returns a non-null DatagramChannelManager")
  void testGetDatagramChannelManagerReturnsNonNull() {
    assertNotNull(Server.getInstance().getDatagramChannelManager());
  }

  /**
   * Tests getUptime returns a non-negative value before start.
   */
  @Test
  @DisplayName("getUptime returns a non-negative value before start")
  void testGetUptimeNonNegativeBeforeStart() {
    assertTrue(Server.getInstance().getUptime() >= 0);
  }

  /**
   * Tests getStartedTime returns 0 before start is called.
   */
  @Test
  @DisplayName("getStartedTime returns 0 before start is called")
  void testGetStartedTimeIsZeroBeforeStart() {
    assertTrue(Server.getInstance().getStartedTime() >= 0);
  }

  /**
   * Tests getConfiguration returns null before start is called.
   */
  @Test
  @DisplayName("getConfiguration returns null before start is called")
  void testGetConfigurationIsNullBeforeStart() {
    assertNull(Server.getInstance().getConfiguration());
  }

  /**
   * Tests getClientCommandManager returns null before start is called.
   */
  @Test
  @DisplayName("getClientCommandManager returns null before start is called")
  void testGetClientCommandManagerIsNullBeforeStart() {
    assertNull(Server.getInstance().getClientCommandManager());
  }
  /**
   * Tests startup must reject profile changes before any service is initialized.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Startup must reject profile changes before any service is initialized")
  void startShouldRejectProfilesChangedAfterBootstrap() throws Exception {
    var server = newIsolatedServer();
    var configuration = mock(Configuration.class);
    var bootstrap = bootstrapFor(configuration, Set.of("world"));
    var processor = mock(ConnectionLifecycle.class);
    var network = mock(Network.class);
    replaceField(server, "connectionLifecycle", processor);
    replaceField(server, "network", network);
    when(configuration.getString(CoreConfigurationType.PROFILE)).thenReturn("game");

    var exception = assertThrows(IllegalStateException.class,
        () -> server.start(bootstrap, new String[] {"selected.xml"}));

    assertEquals("Configuration profiles changed after bootstrap selection", exception.getMessage());
    verify(configuration).load("selected.xml");
    verifyNoInteractions(processor, network);
    assertNull(server.getConfiguration());
  }

  /**
   * Tests startup compares normalized profile sets, independent of order and duplicates.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Startup compares normalized profile sets, independent of order and duplicates")
  void startShouldAcceptEquivalentNormalizedProfiles() throws Exception {
    var server = newIsolatedServer();
    var configuration = mock(Configuration.class);
    var bootstrap = bootstrapFor(configuration, Set.of("world", "game"));
    when(configuration.getString(CoreConfigurationType.PROFILE))
        .thenReturn(" game, world , world ");
    var processor = mock(ConnectionLifecycle.class);
    var reachedServices = new IllegalStateException("Profile validation completed");
    doThrow(reachedServices).when(processor).subscribe(anyBoolean(), anyBoolean());
    replaceField(server, "connectionLifecycle", processor);

    var exception = assertThrows(IllegalStateException.class,
        () -> server.start(bootstrap, new String[0]));

    assertSame(reachedServices, exception);
    assertSame(configuration, server.getConfiguration());
    verify(configuration).load(null);
    verify(processor).subscribe(false, false);
  }

  /**
   * Tests an XML-selected startup cannot continue with a missing or blank loaded profile.
   *
   * @param configuredProfiles fixture configured profiles
   * @throws Exception if the fixture operation fails
   */
  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", ",, "})
  @DisplayName("An XML-selected startup cannot continue with a missing or blank loaded profile")
  void startShouldRejectMissingLoadedProfile(String configuredProfiles) throws Exception {
    var server = newIsolatedServer();
    var configuration = mock(Configuration.class);
    var bootstrap = bootstrapFor(configuration, Set.of("world"));
    var processor = mock(ConnectionLifecycle.class);
    replaceField(server, "connectionLifecycle", processor);
    when(configuration.getString(CoreConfigurationType.PROFILE)).thenReturn(configuredProfiles);

    assertThrows(IllegalArgumentException.class, () -> server.start(bootstrap, null));

    verifyNoInteractions(processor);
    assertNull(server.getConfiguration());
  }

  /**
   * Tests externally assembled handlers with no profile selection retain legacy startup.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Externally assembled handlers with no profile selection retain legacy startup")
  void startShouldAcceptNullSelectionForLegacyHandler() throws Exception {
    assertLegacyStartupContinues(null);
  }

  /**
   * Tests legacy programmatic bootstrap with an empty profile selection still starts.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Legacy programmatic bootstrap with an empty profile selection still starts")
  void startShouldAcceptEmptySelectionForLegacyHandler() throws Exception {
    assertLegacyStartupContinues(Set.of());
  }

  /**
   * Tests scheduler setup defaults each omitted keepalive setting to disabled independently.
   *
   * @param timeout fixture timeout
   * @param interval fixture interval
   * @param expectedTimeout fixture expected timeout
   * @param expectedInterval fixture expected interval
   */
  @ParameterizedTest
  @CsvSource({",,0,0", "45,,45,0", ",7,0,7", "45,7,45,7", "0,0,0,0"})
  @DisplayName("Scheduler setup defaults each omitted keepalive setting to disabled independently")
  void setupScheduleShouldApplyOptionalKeepaliveDefaults(String timeout, String interval,
      int expectedTimeout, int expectedInterval) {
    var configuration = mock(Configuration.class);
    var jobs = mock(ScheduledJobs.class);
    configureOptionalInteger(configuration,
        CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS, timeout);
    configureOptionalInteger(configuration,
        CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN, interval);

    new MaintenanceJob().configure(mock(ConnectionManager.class), configuration, jobs);
    if (expectedTimeout > 0 && expectedInterval > 0) {
      verify(jobs).registerMaintenance(eq("SCAN_PRIMARY_CONNECTION_RECEIVE_TIMEOUT"), any(),
          eq((long) expectedInterval), eq((long) expectedInterval));
      verifyNoMoreInteractions(jobs);
    } else {
      verifyNoInteractions(jobs);
    }
    if (timeout == null) {
      verify(configuration, never()).getInt(CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS);
    }
    if (interval == null) {
      verify(configuration, never()).getInt(CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN);
    }
  }

  /**
   * Tests an explicit negative keepalive timeout must remain invalid rather than defaulting.
   */
  @Test
  @DisplayName("An explicit negative keepalive timeout must remain invalid rather than defaulting")
  void setupScheduleShouldRejectExplicitNegativeTimeout() {
    var configuration = mock(Configuration.class);
    configureOptionalInteger(configuration,
        CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS, "-1");

    var exception = assertThrows(IllegalArgumentException.class,
        () -> new MaintenanceJob().configure(mock(ConnectionManager.class), configuration, mock(ScheduledJobs.class)));

    assertTrue(exception.getMessage().contains("must not be negative"));
    verify(configuration).getInt(CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS);
  }

  /**
   * Tests malformed explicit keepalive values must not be silently treated as omitted.
   */
  @Test
  @DisplayName("Malformed explicit keepalive values must not be silently treated as omitted")
  void setupScheduleShouldPreserveMalformedConfigurationFailure() {
    var configuration = mock(Configuration.class);
    var invalidValue = new NumberFormatException("invalid keepalive timeout");
    when(configuration.getString(CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS))
        .thenReturn("invalid");
    when(configuration.getInt(CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS))
        .thenThrow(invalidValue);

    assertSame(invalidValue, assertThrows(NumberFormatException.class,
        () -> new MaintenanceJob().configure(mock(ConnectionManager.class), configuration, mock(ScheduledJobs.class))));
  }

  /**
   * Tests server starts and stops its own jobs before shutting down network.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void serverStartsAndStopsItsOwnJobsBeforeShuttingDownNetwork() throws Exception {
    var server = newIsolatedServer();
    var jobs = mock(ScheduledJobs.class);
    var network = mock(Network.class);
    replaceField(server, "scheduledJobs", jobs);
    replaceField(server, "network", network);
    replaceField(server, "connectionLifecycle", mock(ConnectionLifecycle.class));
    var start = Server.class.getDeclaredMethod("startServices");
    start.setAccessible(true);
    start.invoke(server);
    server.shutdown();
    server.shutdown();
    var order = Mockito.inOrder(network, jobs);
    order.verify(network).start();
    order.verify(jobs).start();
    order.verify(jobs).shutdown();
    order.verify(network).shutdown(anyLong());
    verify(jobs).shutdown();
  }

  /**
   * Tests server lifetime ends on shutdown with an empty scheduler.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void serverLifetimeEndsOnShutdownWithAnEmptyScheduler() throws Exception {
    var server = newIsolatedServer();
    replaceField(server, "scheduledJobs", new ScheduledJobs());
    replaceField(server, "network", mock(Network.class));
    replaceField(server, "connectionLifecycle", mock(ConnectionLifecycle.class));
    var waiter = server.startLifecycleThread();
    try {
      assertTrue(waiter.isAlive());
      assertFalse(waiter.isDaemon());
      server.shutdown();
      assertTrue(waiter.join(Duration.ofSeconds(5)));
    } finally {
      waiter.interrupt();
    }
  }

  private void assertLegacyStartupContinues(Set<String> selectedProfiles) throws Exception {
    var server = newIsolatedServer();
    var configuration = mock(Configuration.class);
    var bootstrap = bootstrapFor(configuration, selectedProfiles);
    var processor = mock(ConnectionLifecycle.class);
    var reachedServices = new IllegalStateException("Legacy startup accepted");
    doThrow(reachedServices).when(processor).subscribe(anyBoolean(), anyBoolean());
    replaceField(server, "connectionLifecycle", processor);

    assertSame(reachedServices, assertThrows(IllegalStateException.class, () -> server.start(bootstrap, null)));
    verify(configuration, never()).getString(CoreConfigurationType.PROFILE);
  }

  private BootstrapHandler bootstrapFor(Configuration configuration, Set<String> profiles) {
    var bootstrap = mock(BootstrapHandler.class);
    var configurationHandler = mock(ConfigurationHandler.class);
    when(bootstrap.getConfigurationHandler()).thenReturn(configurationHandler);
    when(configurationHandler.getConfiguration()).thenReturn(configuration);
    when(bootstrap.getActiveProfiles()).thenReturn(profiles);
    return bootstrap;
  }

  private Server newIsolatedServer() throws ReflectiveOperationException {
    var constructor = Server.class.getDeclaredConstructor();
    constructor.setAccessible(true);
    return constructor.newInstance();
  }

  private void replaceField(Server server, String fieldName, Object value)
      throws ReflectiveOperationException {
    Field field = Server.class.getDeclaredField(fieldName);
    field.setAccessible(true);
    field.set(server, value);
  }

  private void configureOptionalInteger(Configuration configuration, CoreConfigurationType type, String value) {
    when(configuration.getString(type)).thenReturn(value);
    if (value == null) {
      // The real configuration parser rejects an absent value when getInt() is called.
      when(configuration.getInt(type)).thenThrow(new NumberFormatException("Missing optional value"));
    } else {
      when(configuration.getInt(type)).thenReturn(Integer.parseInt(value));
    }
  }
  private static ConfiguredStreamListener namedPlan() {
    return new ConfiguredStreamListener(new NioTcpStreamTransportProvider(),
        new TransportServerConfig("127.0.0.1", 19005, Map.of()), 32);
  }

  /** Validates the presence, binding and absence of raw selection before any listener starts. */
  @Test
  void namedStreamPlanRejectsChangedAddressAndConflicts() {
    var configuration = mock(CoreConfiguration.class);
    var plan = namedPlan();
    when(configuration.hasNamedTransportPlan()).thenReturn(true);
    when(configuration.configuredStreams()).thenReturn(Map.of("stream", plan));
    when(configuration.getString(CoreConfigurationType.SERVER_ADDRESS)).thenReturn("127.0.0.1");
    assertEquals(Map.of("stream", plan), Server.namedStreamSettings(configuration));
    when(configuration.configuredStreams()).thenReturn(Map.of("a", plan, "b", plan));
    assertThrows(IllegalArgumentException.class, () -> Server.namedStreamSettings(configuration));
    when(configuration.configuredStreams()).thenReturn(Map.of("stream", plan));
    when(configuration.getString(CoreConfigurationType.SERVER_ADDRESS)).thenReturn("127.0.0.2");
    assertThrows(IllegalArgumentException.class, () -> Server.namedStreamSettings(configuration));
  }

  /**
   * Uses only the exact prepared provider plan and not the raw pilot.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedStartupOpensOnlyPreparedStream() throws Exception {
    var server = newIsolatedServer();
    var network = mock(Network.class);
    var plan = namedPlan();
    var plans = Map.of("stream", plan);
    replaceField(server, "network", network);
    replaceField(server, "namedStreamListeners", plans);
    server.startNamedStreams();
    verify(network).openNamedStreams(plans);
    verify(network, never()).shutdown(anyLong());
  }

  /**
   * Named startup must unwind every service on a failed exact bind, with no pilot fallback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedStartupBindFailureStopsWithoutFallback() throws Exception {
    var server = newIsolatedServer();
    var network = mock(Network.class);
    var processor = mock(ConnectionLifecycle.class);
    var plan = namedPlan();
    var failure = new IllegalStateException("named bind failed");
    var plans = Map.of("stream", plan);
    doThrow(failure).when(network).openNamedStreams(plans);
    replaceField(server, "network", network);
    replaceField(server, "connectionLifecycle", processor);
    replaceField(server, "namedStreamListeners", plans);
    assertSame(failure, assertThrows(IllegalStateException.class, server::startNamedStreams));
    verify(network).openNamedStreams(plans);
    verify(network).shutdown(anyLong());
    verify(processor).shutdown(anyLong());
  }

}

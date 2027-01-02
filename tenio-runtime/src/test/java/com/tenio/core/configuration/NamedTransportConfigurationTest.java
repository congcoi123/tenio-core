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

package com.tenio.core.configuration;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.HashMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.transport.configuration.TransportConfigurationSchema;
import com.tenio.core.transport.configuration.TransportConfigurationSchemas;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies named provider startup values, independent NIO datagrams and diagnostics before binding.
 *
 * @since 2.0.0
 */
class NamedTransportConfigurationTest {

    /**
     * Creates a test instance for JUnit.
     */
    NamedTransportConfigurationTest() {
    }

  /**
   * Temporary directory supplied by JUnit.
   */
  @TempDir
  Path directory;

  /**
   * Identifier of the physical stream provider in the configuration fixture.
   */
  private static final String TCP = """
      <Transport name="game-tcp" provider="nio-tcp" port="8032">
        <Property name="max-connections">128</Property>
      </Transport>
      """;
  /**
   * Identifier of the physical datagram provider in the configuration fixture.
   */
  private static final String UDP = """
      <Transport name="game-udp" provider="nio-udp" port="20004" depends-on="game-tcp"/>
      """;
  /**
   * Identifier of the physical message provider in the configuration fixture.
   */
  private static final String WS = """
      <Transport name="browser" provider="netty-websocket" port="8033">
        <Property name="ssl">true</Property>
      </Transport>
      """;

  /**
   * Tests uses independent datagrams and separate http service.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void usesIndependentDatagramsAndSeparateHttpService() throws Exception {
    var source = source(TCP + UDP + WS, "<Service name=\"rest\" provider=\"jetty-http\" port=\"9999\"/>",
        Map.of());
    var config = load(source);
    assertFalse(config.toString().contains("NETWORK_TCP"));
    assertEquals(8032, config.configuredStreams().get("game-tcp").config().port());
    assertFalse(config.toString().contains("NETWORK_UDP"));
    assertFalse(config.toString().contains("NETWORK_WEBSOCKET"));
    assertEquals(20004, config.configuredDatagrams().get("game-udp").settings().config().port());
    assertEquals(8033, config.configuredMessages().get("browser").config().port());
    var message = source.messageListeners().get("browser");
    assertEquals("netty-websocket", message.provider().id());
    assertEquals("true", message.config().options().get("ssl"));
    assertEquals(source.messageListeners(), config.configuredMessages());
    var http = (HttpServiceConfiguration) config.get(CoreConfigurationType.NETWORK_HTTP);
    assertEquals("rest", http.name());
    assertEquals(9999, http.port());
    assertEquals("jetty-http", http.provider());
    assertEquals("jetty-http", http.factory().id());
    assertTrue(config.toString().contains("\"provider\""));
    assertFalse(config.toString().contains("\"factory\""));
    assertFalse(config.toString().contains("WORKER_SOCKET_READER"));
    assertFalse(config.toString().contains("NETWORK_PROP_WEBSOCKET_USING_SSL"));
    assertEquals("1", source.datagramListeners().get("game-udp").settings().config()
        .options().get("reader-workers"));
    assertTrue(source.description().contains("game-udp.cache-size=1"));
    assertTrue(source.description().contains("Defaults applied"));
  }

  /**
   * Tests named overrides are validated and disabled udp has no readers.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedOverridesAreValidatedAndDisabledUdpHasNoReaders() throws Exception {
    var source = source(TCP + UDP + WS, "", Map.of(
        "transport.game-tcp.port", "19003",
        "transport.game-tcp.property.max-connections", "256",
        "transport.game-udp.enabled", "false",
        "transport.browser.port", "19004",
        "max-pending-player-commands", "256",
        "max-pending-room-commands", "32",
        "max-pending-commands", "6000",
        "max-concurrent-command-lanes", "3000"));
    var config = load(source);
    assertEquals(19003, config.configuredStreams().get("game-tcp").config().port());
    assertEquals(19004, config.configuredMessages().get("browser").config().port());
    assertFalse(config.toString().contains("NETWORK_UDP"));
    assertFalse(config.toString().contains("NETWORK_TCP_TRANSPORT_SELECTION"));
    assertEquals(256, config.configuredStreams().get("game-tcp").maxConnections());
    assertEquals(256, config.getInt(CoreConfigurationType.PROP_MAX_PENDING_PLAYER_COMMANDS));
    assertEquals(32, config.getInt(CoreConfigurationType.PROP_MAX_PENDING_ROOM_COMMANDS));
    assertEquals(6000, config.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMANDS));
    assertEquals(3000, config.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_COMMAND_LANES));
    assertTrue(source.description().contains("game-udp (nio-udp): disabled"));
    assertTrue(source.formatStartupLog(config.toString()).contains("[overridden]"));
    assertTrue(Files.readString(Path.of(source.path())).contains("port=\"8032\""));
  }

  /**
   * Tests missing udp reader count defaults to one and disabled udp does not bind.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void missingUdpReaderCountDefaultsToOneAndDisabledUdpDoesNotBind() throws Exception {
    String bare = "<Transport name=\"game-tcp\" provider=\"nio-tcp\" port=\"8032\"/>";
    var withUdp = source(bare + UDP, "", Map.of());
    var defaults = load(withUdp);
    assertEquals(100, defaults.getInt(CoreConfigurationType.PROP_MAX_PENDING_PLAYER_COMMANDS));
    assertEquals(64, defaults.getInt(CoreConfigurationType.PROP_MAX_PENDING_ROOM_COMMANDS));
    var sizing = ResourceSizing.current(
        defaults.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS),
        defaults.getInt(CoreConfigurationType.PROP_MAX_NUMBER_ROOMS));
    assertEquals(sizing.pendingCommands(), defaults.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMANDS));
    assertEquals(sizing.commandLanes(), defaults.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_COMMAND_LANES));
    assertEquals(sizing.pendingCommandBytes(), defaults.getInt(CoreConfigurationType.PROP_MAX_PENDING_COMMAND_BYTES));
    assertTrue(withUdp.description().contains("[automatic]"));
    var constrained = load(source(bare, "", Map.of("max-pending-commands", "1")));
    assertEquals(1, constrained.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_COMMAND_LANES));
    assertThrows(IllegalArgumentException.class,
        () -> source(bare, "", Map.of("max-pending-commands", "2147483647")));
    assertThrows(IllegalArgumentException.class,
        () -> source(bare, "", Map.of("max-concurrent-admissions", "2147483647")));
    assertFalse(defaults.toString().contains("WORKER_SOCKET_READER"));
    assertTrue(withUdp.description().contains("game-udp.reader-workers=1"));
    var withoutUdp = source(bare, "", Map.of());
    assertFalse(load(withoutUdp).toString().contains("WORKER_SOCKET_READER"));
    assertTrue(withoutUdp.datagramListeners().isEmpty());
  }

  /**
   * Tests primary nio uses independent datagram reader and configured connection limit.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void primaryNioUsesIndependentDatagramReaderAndConfiguredConnectionLimit() throws Exception {
    String tcp = "<Transport name=\"game-tcp\" provider=\"nio-tcp\" port=\"8032\"/>";
    var source = source(tcp + UDP, "", Map.of("transport.game-tcp.property.max-connections", "128"));
    var configuration = load(source);
    assertFalse(configuration.toString().contains("NETWORK_TCP_TRANSPORT_SELECTION"));
    assertEquals(128, configuration.configuredStreams().get("game-tcp").maxConnections());
    assertTrue(source.description().contains("max-connections=128"));
    assertTrue(source.formatStartupLog(configuration.toString())
        .contains("transport.game-tcp.property.max-connections"));
    assertFalse(configuration.toString().contains("NETWORK_TCP_TRANSPORT_SELECTION"));
    assertFalse(configuration.toString().contains("WORKER_SOCKET_READER"));
    assertEquals("1", source.datagramListeners().get("game-udp").settings().config()
        .options().get("reader-workers"));
  }

  /**
   * Tests primary nio supports bounded independent udp topology.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void primaryNioSupportsBoundedIndependentUdpTopology() throws Exception {
    String tcp = "<Transport name=\"game-tcp\" provider=\"nio-tcp\" port=\"8032\"/>";
    var source = source(tcp + UDP, "", Map.of("transport.game-udp.property.reader-workers", "2",
        "transport.game-udp.property.cache-size", "2"));
    var configuration = load(source);
    assertFalse(configuration.toString().contains("WORKER_SOCKET_READER"));
    assertEquals("2", configuration.configuredDatagrams().get("game-udp").settings().config().options().get("cache-size"));
    assertTrue(source.description().contains("reader-workers=2"));
    var plan = source.datagramListeners().get("game-udp");
    assertEquals("game-udp", plan.name());
    assertEquals(List.of("game-tcp"), plan.reliableNames());
    assertEquals("nio-udp", plan.settings().provider().id());
    assertEquals(Map.of("reader-workers", "2", "cache-size", "2", "max-payload-bytes", "65507"),
        plan.settings().config().options());
    assertEquals(source.datagramListeners(), configuration.configuredDatagrams());
    for (Map<String, String> invalid : List.of(
        Map.of("transport.game-udp.property.reader-workers", "17"),
        Map.of("transport.game-udp.property.cache-size", "65"),
        Map.of("transport.game-udp.property.reader-workers", "16",
            "transport.game-udp.property.cache-size", "5"))) {
      assertThrows(IllegalArgumentException.class, () -> source(tcp + UDP, "", invalid));
    }
  }

  /**
   * Verifies named provider options never populate historical worker or buffer keys,
   * while the canonical connection queue settings and provider-specific limits remain effective.
   * @throws Exception if the named configuration cannot be loaded
   */
  @Test
  void namedPlansOwnTheirOptionsWithoutRawWorkerOrBufferSettings() throws Exception {
    var source = source(TCP + UDP + WS, "", Map.of(
        "transport.game-tcp.property.reader-buffer-size", "4096",
        "transport.game-udp.property.reader-workers", "2",
        "transport.browser.property.consumer-workers", "3",
        "max-connection-response-queue-size", "256"));
    var config = load(source);
    for (var key : List.of("socket-reader",
        "socket-writer",
        "websocket-producer",
        "websocket-consumer",
        "websocket-using-ssl",
        "websocket-sender-buffer-size",
        "websocket-receiver-buffer-size",
        "socket-acceptor-buffer-size",
        "socket-reader-buffer-size",
        "socket-writer-buffer-size",
        "tcp-transport-selection")) {
      assertNull(CoreConfigurationType.getByValue(key));
    }
    assertEquals("4096",
        config.configuredStreams().get("game-tcp").config().options().get("reader-buffer-size"));
    assertEquals(4096, config.configuredDatagrams().get("game-udp").settings().maxPayloadBytes());
    assertTrue(source.description().contains("game-udp.effective-receive-limit=4096 bytes"));
    assertEquals("2", config.configuredDatagrams().get("game-udp").settings().config()
        .options().get("reader-workers"));
    assertEquals("3", config.configuredMessages().get("browser").config().options().get("consumer-workers"));
    assertEquals(256, config.getInt(CoreConfigurationType.PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE));
    assertTrue(config.toString().contains("PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE"));
    assertFalse(config.toString().contains("PROP_MAX_SESSION_RESPONSE_QUEUE_SIZE"));
    String log = source.formatStartupLog(config.toString());
    assertTrue(log.contains("transport.game-tcp.property.reader-buffer-size"));
    assertTrue(log.contains("transport.game-udp.property.reader-workers"));
    assertTrue(log.contains("transport.browser.property.consumer-workers"));
  }

  /** Rejects retired queue names and raw global provider overrides instead of silently translating them. */
  @Test
  void namedSchemaRejectsRetiredQueueAndProviderGlobalKeys() {
    for (String key : List.of("max-session-request-queue-size", "max-session-response-queue-size",
        "slow-consuming-warning-session-request-threshold", "slow-consuming-warning-session-response-threshold",
        "slow-consuming-warning-connection-response-threshold",
        "main-connection-keepalive-scan-interval", "main-connection-keepalive-timeout-seconds",
        "socket-reader", "websocket-using-ssl", "socket-reader-buffer-size")) {
      var failure = assertThrows(IllegalArgumentException.class,
          () -> source(TCP + UDP + WS, "", Map.of(key, "1")));
      assertTrue(failure.getMessage().contains(key));
      assertTrue(failure.getMessage().contains("docs/configuration-overrides.md"));
    }
  }

  /**
   * Retired warning and keepalive names are rejected in XML as well as override input.
   *
   * @throws Exception if the temporary configuration cannot be written
   */
  @Test
  void rejectsRetiredWarningAndKeepaliveXmlProperties() throws Exception {
    for (String key : List.of("slow-consuming-warning-connection-response-threshold",
        "main-connection-keepalive-scan-interval", "main-connection-keepalive-timeout-seconds")) {
      var path = Files.createTempFile(directory, "retired-", ".xml");
      Files.writeString(path, "<Server schemaVersion=\"2\"><Properties>"
          + "<Property name=\"server-address\">127.0.0.1</Property></Properties><Network><Transports>"
          + TCP + "</Transports></Network><Configuration><Properties><Property name=\""
          + key + "\">1</Property></Properties></Configuration></Server>");
      var failure = assertThrows(IllegalArgumentException.class,
          () -> ConfigurationSource.read(path.toString(), getClass().getClassLoader(), Map.of()));
      assertTrue(failure.getMessage().contains(key));
      assertTrue(failure.getMessage().contains("docs/configuration-overrides.md"));
    }
  }

  /**
   * Distinct named provider instances retain their own validated options and declaration order.
   * @throws Exception if configuration loading fails
   */
  @Test
  void multipleNamedStreamsKeepDistinctImmutablePlans() throws Exception {
    String secondary = TCP.replace("game-tcp", "secondary").replace("8032", "8035");
    var source = source(TCP + secondary + WS, "", Map.of(
        "transport.secondary.port", "19005", "transport.secondary.property.max-connections", "32"));
    var config = load(source);
    var plans = config.configuredStreams();
    assertEquals(List.of("game-tcp", "secondary"), List.copyOf(plans.keySet()));
    assertEquals(8032, plans.get("game-tcp").config().port());
    assertEquals(19005, plans.get("secondary").config().port());
    assertEquals(32, plans.get("secondary").maxConnections());
    assertSame(plans.get("game-tcp").provider(), plans.get("secondary").provider());
    assertEquals(source.streamListeners(), plans);
    assertThrows(UnsupportedOperationException.class, () -> plans.clear());
    assertFalse(config.toString().contains("NETWORK_TCP"));
    assertTrue(source.description().contains("secondary (nio-tcp): 127.0.0.1:19005"));
    assertTrue(source.formatStartupLog(config.toString()).contains("transport.secondary.port"));
    var disabled = load(source(TCP + secondary, "",
        Map.of("transport.secondary.enabled", "false")));
    assertEquals(Set.of("game-tcp"), disabled.configuredStreams().keySet());
  }

  /**
   * The dependent Datagram resolves the SECOND named Stream's options, not the first provider.
   * @throws Exception if the named configuration cannot be parsed
   */
  @Test
  void datagramCompanionSelectsTheExactNamedStreamAndReceiveLimit() throws Exception {
    String secondary = TCP.replace("game-tcp", "secondary").replace("8032", "8035");
    String companion = UDP.replace("depends-on=\"game-tcp\"", "depends-on=\"secondary\"");
    var source = source(TCP + secondary + companion, "", Map.of(
        "transport.game-tcp.property.reader-buffer-size", "1024",
        "transport.secondary.property.reader-buffer-size", "4096"));
    var configuration = load(source);
    var plan = configuration.configuredDatagrams().get("game-udp");
    assertEquals("game-udp", plan.name());
    assertEquals(List.of("secondary"), plan.reliableNames());
    assertEquals(4096, plan.settings().maxPayloadBytes());
    assertEquals(List.of("game-tcp", "secondary"),
        List.copyOf(configuration.configuredStreams().keySet()));
    assertTrue(source.description().contains("game-udp.depends-on=secondary"));
    assertTrue(source.description().contains("game-udp.effective-receive-limit=4096 bytes"));
    assertThrows(IllegalArgumentException.class, () -> source(TCP + secondary + companion,
        "", Map.of("transport.secondary.enabled", "false")));
  }

  /**
   * Shared OR eligibility uses the strictest peer receive limit and unique companion ownership.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void supportsSeveralNamedDatagramsAndMessagesWithSharedStreamDependencies() throws Exception {
    String secondary = TCP.replace("game-tcp", "secondary").replace("8032", "8035");
    String third = TCP.replace("game-tcp", "third").replace("8032", "8036");
    String shared = UDP.replace("depends-on=\"game-tcp\"", "depends-on=\"game-tcp, secondary\"");
    String separate = UDP.replace("game-udp", "other-motion").replace("20004", "20005")
        .replace("depends-on=\"game-tcp\"", "depends-on=\"third\"");
    String secondWeb = WS.replace("browser", "other-web").replace("8033", "8034");
    var config = load(source(TCP + secondary + third + shared + separate + WS + secondWeb,
        "", Map.of("transport.game-tcp.property.reader-buffer-size", "1024",
            "transport.secondary.property.reader-buffer-size", "4096")));
    assertEquals(Set.of("game-udp", "other-motion"), config.configuredDatagrams().keySet());
    assertEquals(Set.of("browser", "other-web"), config.configuredMessages().keySet());
    assertEquals(List.of("game-tcp", "secondary"),
        config.configuredDatagrams().get("game-udp").reliableNames());
    assertEquals(1024, config.configuredDatagrams().get("game-udp").settings().maxPayloadBytes());
    assertEquals(List.of("third"), config.configuredDatagrams().get("other-motion").reliableNames());
    assertThrows(IllegalArgumentException.class, () -> source(TCP + secondary + shared
        + separate.replace("depends-on=\"third\"", "depends-on=\"secondary\""), "", Map.of()));
    assertThrows(IllegalArgumentException.class, () -> source(TCP + secondary + shared, "",
        Map.of("transport.secondary.enabled", "false")));
    assertThrows(IllegalArgumentException.class, () -> source(TCP + secondary
        + shared.replace("game-tcp, secondary", "game-tcp, game-tcp"), "", Map.of()));
  }

  /** Rejects missing dependencies. */
  @Test
  void datagramCompanionRejectsInvalidNamedDependencies() {
    for (String invalid : List.of(
        UDP.replace("depends-on=\"game-tcp\"", "depends-on=\"missing\""),
        UDP.replace(" depends-on=\"game-tcp\"", ""))) {
      var failure = assertThrows(IllegalArgumentException.class,
          () -> source(TCP + WS + invalid, "", Map.of()));
      assertTrue(failure.getMessage().contains("depends-on"));
      assertTrue(failure.getMessage().contains("docs/configuration-overrides.md"));
    }
  }

  /**
   * Message-only and mixed reliable dependencies retain exact scopes and a shared receive ceiling.
   * @throws Exception if configuration loading fails
   */
  @Test
  void datagramSupportsMessageOnlyAndMixedReliableDependencies() throws Exception {
    String messageOnly = UDP.replace("depends-on=\"game-tcp\"", "depends-on=\"browser\"");
    var config = load(source(WS + messageOnly, "", Map.of(
        "transport.game-udp.property.max-payload-bytes", "2048")));
    var plan = config.configuredDatagrams().get("game-udp");
    assertEquals(List.of("browser"), plan.reliableNames());
    assertEquals(2048, plan.settings().maxPayloadBytes());
    assertTrue(config.configuredStreams().isEmpty());

    String mixed = UDP.replace("depends-on=\"game-tcp\"", "depends-on=\"game-tcp,browser\"");
    config = load(source(TCP + WS + mixed, "", Map.of(
        "transport.game-tcp.property.reader-buffer-size", "1024",
        "transport.game-udp.property.max-payload-bytes", "2048")));
    assertEquals(List.of("game-tcp", "browser"),
        config.configuredDatagrams().get("game-udp").reliableNames());
    assertEquals(1024, config.configuredDatagrams().get("game-udp").settings().maxPayloadBytes());
    assertThrows(IllegalArgumentException.class, () -> source(TCP + WS + mixed, "",
        Map.of("transport.browser.enabled", "false")));
  }

  /**
   * Tests rejects invalid providers and conflicts with actionable manual.
   */
  @Test
  void rejectsInvalidProvidersAndConflictsWithActionableManual() {
    for (String invalid : List.of(
        TCP + TCP, TCP.replace("nio-tcp", "zero-tcp"),
        TCP + TCP.replace("game-tcp", "other"),
        TCP + UDP.replace("game-tcp", "wrong"),
        TCP.replace("port=\"8032\"", "port=\"70000\""),
        TCP.replace("nio-tcp", "quic"), TCP + WS.replace("8033", "8032"),
        TCP + UDP.replace("nio-udp", "zero-udp"), TCP + UDP.replace("nio-udp", "nio-tcp"),
        TCP.replace("max-connections", "unexpected"), TCP.replace("max-connections", "reader-workers"),
        TCP.replace("port=\"8032\"", "port=\"8032\" bind-address=\"192.0.2.1\""),
        TCP + WS.replace(">true<", ">invalid<"))) {
      var failure = assertThrows(IllegalArgumentException.class,
          () -> source(invalid, "", Map.of()));
      assertTrue(failure.getMessage().contains("Invalid configuration"));
      assertTrue(failure.getMessage().contains("configuration.example.xml"));
      assertTrue(failure.getMessage().contains("docs/configuration-overrides.md"));
    }
  }

  /**
   * Tests rejects wrong overrides and invalid global values before loading configuration.
   */
  @Test
  void rejectsWrongOverridesAndInvalidGlobalValuesBeforeLoadingConfiguration() {
    for (Map<String, String> invalid : List.of(
        Map.of("transport.nope.port", "9"),
        Map.of("transport.game-tcp.port", "0"),
        Map.of("transport.game-tcp.property.reader-workers", "-1"),
        Map.of("transport.game-tcp.enabled", "false"),
        Map.of("socket.tcp.port", "1"),
        Map.of("max-connections-per-ip", "-1"),
        Map.of("processor", "0"),
        Map.of("max-concurrent-admissions", "0"),
        Map.of("primary-connection-receive-scan-interval-seconds", "-1"),
        Map.of("primary-connection-receive-timeout-seconds", "-1"),
        Map.of("max-pending-player-commands", "0"),
        Map.of("max-pending-commands", "0"),
        Map.of("max-concurrent-command-lanes", "0"),
        Map.of("max-pending-commands", "10", "max-concurrent-command-lanes", "11"),
        Map.of("max-pending-room-commands", "0"),
        Map.of("max-pending-room-commands", "-1"),
        Map.of("max-connection-request-queue-size", "100"),
        Map.of("unknown-setting", "1"),
        Map.of("max-pending-player-commands", "-1"))) {
      var failure = assertThrows(IllegalArgumentException.class,
          () -> source(TCP + UDP, "", invalid));
      assertTrue(failure.getMessage().contains("configuration.example.xml"));
    }
  }

  /**
   * Tests bundled default uses named transport and leaves other listeners disabled.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void bundledDefaultUsesNamedTransportAndLeavesOtherListenersDisabled() throws Exception {
    var source = ConfigurationSource.read(null, getClass().getClassLoader(),
        Map.of("transport.game.port", "18532"));
    var config = load(source);
    assertFalse(config.toString().contains("NETWORK_TCP_TRANSPORT_SELECTION"));
    assertEquals(ResourceSizing.listenerConnections(config.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS),
            config.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS)),
            config.configuredStreams().get("game").maxConnections());
    assertEquals(18532, config.configuredStreams().get("game").config().port());
    assertFalse(config.toString().contains("NETWORK_TCP"));
    assertFalse(config.toString().contains("NETWORK_UDP"));
    assertFalse(config.toString().contains("NETWORK_WEBSOCKET"));
    assertFalse(config.toString().contains("NETWORK_HTTP"));
    assertFalse(source.description().contains("nio-udp"));
  }

  /**
   * Verifies absent companion requirements are valid, while malformed and self-referencing
   * declarations fail before binding. Discovery reads the optional requirement once.
   */
  @Test
  void optionalCompanionMetadataIsValidatedOnce() {
    var schema = mock(TransportConfigurationSchema.class);
    when(schema.id()).thenReturn("probe");
    when(schema.options()).thenReturn(Map.of());
    when(schema.requiredPeerProvider()).thenReturn(Optional.empty());
    assertSame(schema, TransportConfigurationSchemas.index(List.of(schema)).get("probe"));
    verify(schema).requiredPeerProvider();

    when(schema.requiredPeerProvider()).thenReturn(Optional.of("other-provider"));
    assertSame(schema, TransportConfigurationSchemas.index(List.of(schema)).get("probe"));
    when(schema.requiredPeerProvider()).thenReturn(Optional.of("probe"));
    assertThrows(IllegalArgumentException.class, () -> TransportConfigurationSchemas.index(List.of(schema)));
    when(schema.requiredPeerProvider()).thenReturn(Optional.of("INVALID"));
    assertThrows(IllegalArgumentException.class, () -> TransportConfigurationSchemas.index(List.of(schema)));
    when(schema.requiredPeerProvider()).thenReturn(null);
    assertThrows(IllegalArgumentException.class, () -> TransportConfigurationSchemas.index(List.of(schema)));
  }

  /**
   * Checks that built-in option validation comes from the independently registered schemas.
   */
  @Test
  void builtInSchemasAreDiscoveredAndNormalizeTheirOwnOptions() {
    var schemas = TransportConfigurationSchemas.discover(getClass().getClassLoader());
    assertEquals(Set.of("nio-tcp", "nio-udp", "netty-websocket"), schemas.keySet());
    var tcp = schemas.get("nio-tcp").options();
    assertEquals("2048", tcp.get("max-connections").defaultValue());
    assertEquals("128", tcp.get("max-connections").normalize(" 0128 "));
    assertThrows(IllegalArgumentException.class, () -> tcp.get("max-connections").normalize("65536"));
    var udp = schemas.get("nio-udp");
    assertTrue(udp.datagramPort());
    assertTrue(udp.requiredPeerProvider().isEmpty());
    assertThrows(IllegalArgumentException.class, () -> udp.validatePeer(
        Map.of("reader-workers", "16", "cache-size", "5"), Map.of("reader-buffer-size", "32768")));
    assertThrows(IllegalArgumentException.class,
        () -> schemas.get("netty-websocket").options().get("ssl").normalize("yes"));
  }

  /**
   * Ensures duplicate provider identities fail rather than replacing an already discovered schema.
   */
  @Test
  void duplicateSchemaRegistrationIsRejected() {
    var schema = new ExternalConfigurationSchemaProbe();
    var failure = assertThrows(IllegalArgumentException.class,
        () -> TransportConfigurationSchemas.index(List.of(schema, schema)));
    assertTrue(failure.getMessage().contains("Duplicate transport configuration schema"));
  }

  /**
   * Exercises service discovery through the supplied application class loader.
   * Validation may accept a disabled external schema, but enabled startup cannot
   * silently fall back to an unrelated built-in listener.
   *
   * @throws Exception if the temporary service registration or XML cannot be read
   */
  @Test
  void externalSchemaValidatesDisabledDeclarationAndRequiresALifecycleBinding() throws Exception {
    var services = directory.resolve("META-INF/services");
    Files.createDirectories(services);
    Files.writeString(services.resolve(TransportConfigurationSchema.class.getName()),
        ExternalConfigurationSchemaProbe.class.getName() + "\n");
    try (var loader = new URLClassLoader(new URL[]{directory.toUri().toURL()}, getClass().getClassLoader())) {
      var xml = Files.createTempFile(directory, "external-schema-", ".xml");
      String endpoint = "<Server schemaVersion=\"2\"><Network><Transports>"
          + "<Transport name=\"probe\" provider=\"external-probe\" port=\"19008\" enabled=\"false\">"
          + "</Transport></Transports></Network></Server>";
      Files.writeString(xml, endpoint);
      var accepted = ConfigurationSource.read(xml.toString(), loader, Map.of());
      assertTrue(accepted.description().contains("probe.sample-window=7"));
      assertTrue(accepted.description().contains("probe (external-probe): disabled"));
      var invalid = assertThrows(IllegalArgumentException.class,
          () -> ConfigurationSource.read(xml.toString(), loader,
              Map.of("transport.probe.property.sample-window", "17")));
      assertTrue(invalid.getMessage().contains("configuration.example.xml"));
      var unbound = assertThrows(IllegalArgumentException.class,
          () -> ConfigurationSource.read(xml.toString(), loader, Map.of("transport.probe.enabled", "true")));
      assertTrue(unbound.getMessage().contains("no runtime lifecycle binding"));
    }
  }

  /**
   * Selects an independent HTTP provider using the same application class loader
   * as transport discovery. Configuration never creates a running HTTP service.
   *
   * @throws Exception if temporary XML or service registration cannot be read
   */
  @Test
  void externalHttpProviderResolvesWithoutCreatingService() throws Exception {
    var services = directory.resolve("META-INF/services");
    Files.createDirectories(services);
    Files.writeString(services.resolve(HttpServiceProvider.class.getName()),
        ExternalHttpProviderProbe.class.getName() + "\n");
    var xml = Files.writeString(directory.resolve("external-http.xml"),
        "<Server schemaVersion=\"2\"><Network><Transports>" + TCP
            + "</Transports></Network><Services>"
            + "<Service name=\"rest\" provider=\"external-http\" port=\"9999\"/>"
            + "</Services></Server>");
    try (var loader = new URLClassLoader(new URL[]{directory.toUri().toURL()},
        getClass().getClassLoader())) {
      var source = ConfigurationSource.read(xml.toString(), loader, Map.of());
      assertEquals("external-http", source.httpService().provider());
      assertEquals("external-http", source.httpService().factory().id());
      var disabled = ConfigurationSource.read(xml.toString(), loader,
          Map.of("service.rest.enabled", "false"));
      assertNull(disabled.httpService());
    }
  }

  /**
   * Rejects duplicate HTTP identities before any listener starts.
   *
   * @throws Exception if the temporary service registration cannot be read
   */
  @Test
  void duplicateHttpProviderRegistrationFailsBeforeBinding() throws Exception {
    var services = directory.resolve("META-INF/services");
    Files.createDirectories(services);
    Files.writeString(services.resolve(HttpServiceProvider.class.getName()),
        ExternalHttpProviderProbe.class.getName() + "\n"
            + ExternalHttpProviderProbe.Duplicate.class.getName() + "\n");
    var xml = Files.writeString(directory.resolve("duplicate-http.xml"),
        "<Server schemaVersion=\"2\"><Network><Transports>" + TCP
            + "</Transports></Network></Server>");
    try (var loader = new URLClassLoader(new URL[]{directory.toUri().toURL()},
        getClass().getClassLoader())) {
      var failure = assertThrows(IllegalArgumentException.class,
          () -> ConfigurationSource.read(xml.toString(), loader, Map.of()));
      assertTrue(failure.getMessage().contains("Duplicate HTTP provider"));
    }
  }

  /**
   * Tests every former fixed listener and provider override against a valid base plan.
   *
   * @param key lookup key exercised by the test
   */
  @ParameterizedTest
  @ValueSource(strings = {"socket.tcp.port", "socket.udp.port", "socket.websocket.port", "socket.http.port",
      "socket-reader", "socket-writer", "websocket-producer", "websocket-consumer", "websocket-using-ssl",
      "websocket-sender-buffer-size", "websocket-receiver-buffer-size", "socket-acceptor-buffer-size",
      "socket-reader-buffer-size", "socket-writer-buffer-size", "tcp-transport-selection"})
  void retiredOverridesFailBeforeBinding(String key) {
    var failure = assertThrows(IllegalArgumentException.class, () -> source(TCP, "", Map.of(key, "1")));
    assertTrue(failure.getMessage().contains(key));
  }

  /**
   * A raw socket declaration cannot select a provider, even without schemaVersion.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void rejectsUnversionedSocketStartup() throws Exception {
    var path = Files.writeString(directory.resolve("raw.xml"), """
        <Server><Properties><Property name="profile">default</Property></Properties>
          <Network><Sockets><Port name="game" type="tcp">8032</Port></Sockets></Network>
        </Server>
        """);
    var failure = assertThrows(IllegalArgumentException.class,
        () -> ConfigurationSource.read(path.toString(), getClass().getClassLoader()));
    assertTrue(failure.getMessage().contains("Network/Transports"));
  }

  /**
   * The Message plan keeps normalized worker, TLS and buffer options through startup.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void messageSettingsAreValidatedBeforeBinding() throws Exception {
    var options = Map.of("producer-workers", "2", "consumer-workers", "3",
        "sender-buffer-size", "1024", "receiver-buffer-size", "2048", "ssl", "false",
        "max-connections", "2", "handshake-timeout-seconds", "3", "first-message-timeout-seconds", "4");
    var overrides = new HashMap<String, String>();
    options.forEach((key, value) -> overrides.put("transport.browser.property." + key, value));
    var plan = load(source(TCP + WS, "", overrides)).configuredMessages().get("browser");
    assertEquals("netty-websocket", plan.provider().id());
    assertEquals("127.0.0.1", plan.config().bindAddress());
    assertEquals(8033, plan.config().port());
    assertEquals(options, plan.config().options());
    overrides.put("transport.browser.property.producer-workers", "0");
    assertThrows(IllegalArgumentException.class, () -> source(TCP + WS, "", overrides));
    overrides.put("transport.browser.property.producer-workers", "65");
    assertThrows(IllegalArgumentException.class, () -> source(TCP + WS, "", overrides));
    overrides.put("transport.browser.property.producer-workers", "1");
    overrides.put("transport.browser.property.receiver-buffer-size", "1048577");
    assertThrows(IllegalArgumentException.class, () -> source(TCP + WS, "", overrides));
  }

  /**
   * Validates the shared frame limit before any Stream listener is bound.
   *
   * @throws Exception if the fixture configuration cannot be read
   */
  @Test
  void validatesSharedStreamFrameLimit() throws Exception {
    var key = CoreConfigurationType.NETWORK_PROP_MAX_STREAM_FRAME_BYTES;
    assertEquals(1_048_576, load(source(TCP, "", Map.of())).getInt(key));
    assertEquals(1, load(source(TCP, "", Map.of("max-stream-frame-bytes", "1"))).getInt(key));
    assertEquals(67_108_864,
        load(source(TCP, "", Map.of("max-stream-frame-bytes", "67108864"))).getInt(key));
    for (String invalid : List.of("0", "-1", "67108865", "2147483648")) {
      assertThrows(IllegalArgumentException.class,
          () -> source(TCP, "", Map.of("max-stream-frame-bytes", invalid)));
    }
  }

  private ConfigurationSource source(String transports, String services,
      Map<String, String> overrides) throws Exception {
    var path = Files.createTempFile(directory, "named-", ".xml");
    Files.writeString(path, "<Server schemaVersion=\"2\"><Properties><Property name=\"server-address\">127.0.0.1"
        + "</Property></Properties><Network><Transports>" + transports
        + "</Transports></Network><Services>" + services + "</Services></Server>");
    return ConfigurationSource.read(path.toString(), getClass().getClassLoader(), overrides);
  }

  private CoreConfiguration load(ConfigurationSource source) throws Exception {
    var configuration = new CoreConfiguration();
    configuration.loadPrepared(source.path(), source);
    return configuration;
  }

  /** Both reliable listeners derive one default from population and admission limits, while explicit overrides win. */
  @Test
  void automaticReliableCapacityAppliesToStreamAndMessage() throws Exception {
    String bare = """
        <Transport name="game" provider="nio-tcp" port="8032"/>
        <Transport name="browser" provider="netty-websocket" port="8033"/>
        """;
    var settings = Map.of("max-number-players", "100", "max-concurrent-admissions", "8");
    var config = load(source(bare, "", settings));
    assertEquals(108, config.configuredStreams().get("game").maxConnections());
    assertEquals("108", config.configuredMessages().get("browser").config().options().get("max-connections"));
    var explicit = load(source(bare, "", Map.of("max-number-players", "100", "max-concurrent-admissions", "8",
        "transport.game.property.max-connections", "17", "transport.browser.property.max-connections", "19")));
    assertEquals(17, explicit.configuredStreams().get("game").maxConnections());
    assertEquals("19", explicit.configuredMessages().get("browser").config().options().get("max-connections"));
  }
}

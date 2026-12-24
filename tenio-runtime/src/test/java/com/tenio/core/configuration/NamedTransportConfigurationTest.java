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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.define.TransportType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies named provider startup values, independent NIO datagrams and diagnostics before binding.
 *
 * @since 2.0.0
 */
class NamedTransportConfigurationTest {

  @TempDir
  Path directory;

  private static final String TCP = """
      <Transport name="game-tcp" provider="nio-tcp" port="8032">
        <Property name="max-connections">128</Property>
      </Transport>
      """;
  private static final String UDP = """
      <Transport name="game-udp" provider="nio-udp" port="20004" depends-on="game-tcp"/>
      """;
  private static final String WS = """
      <Transport name="browser" provider="netty-websocket" port="8033">
        <Property name="ssl">true</Property>
      </Transport>
      """;

  @Test
  void usesIndependentDatagramsAndSeparateHttpService() throws Exception {
    var source = source(TCP + UDP + WS, "<Service name=\"rest\" provider=\"jetty-http\" port=\"9999\"/>",
        Map.of());
    var config = load(source);
    assertEquals(new SocketConfiguration("game-tcp", TransportType.TCP, 8032, 1),
        config.get(CoreConfigurationType.NETWORK_TCP));
    assertEquals(new SocketConfiguration("game-udp", TransportType.UDP, 20004, 1),
        config.get(CoreConfigurationType.NETWORK_UDP));
    assertEquals(new SocketConfiguration("browser", TransportType.WEB_SOCKET, 8033, 1),
        config.get(CoreConfigurationType.NETWORK_WEBSOCKET));
    assertEquals(new SocketConfiguration("rest", TransportType.HTTP, 9999, 1),
        config.get(CoreConfigurationType.NETWORK_HTTP));
    assertEquals(1, config.getInt(CoreConfigurationType.WORKER_SOCKET_READER));
    assertTrue(config.getBoolean(CoreConfigurationType.NETWORK_PROP_WEBSOCKET_USING_SSL));
    assertTrue(source.description().contains("independent UDP readers=1, channels=1"));
    assertTrue(source.description().contains("game-udp.cache-size=1"));
    assertTrue(source.description().contains("Defaults applied"));
  }

  @Test
  void namedOverridesAreValidatedAndDisabledUdpHasNoReaders() throws Exception {
    var source = source(TCP + UDP + WS, "", Map.of(
        "transport.game-tcp.port", "19003",
        "transport.game-tcp.property.max-connections", "256",
        "transport.game-udp.enabled", "false",
        "transport.browser.port", "19004",
        "max-connection-request-queue-size", "256"));
    var config = load(source);
    assertEquals(19003, ((SocketConfiguration) config.get(CoreConfigurationType.NETWORK_TCP)).port());
    assertEquals(19004, ((SocketConfiguration) config.get(CoreConfigurationType.NETWORK_WEBSOCKET)).port());
    assertNull(config.get(CoreConfigurationType.NETWORK_UDP));
    assertEquals("nio-primary:256", config.getString(CoreConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
    assertEquals(256, config.getInt(CoreConfigurationType.PROP_MAX_SESSION_REQUEST_QUEUE_SIZE));
    assertTrue(source.description().contains("independent UDP readers=0, channels=0"));
    assertTrue(source.formatStartupLog(config.toString()).contains("[overridden]"));
    assertTrue(Files.readString(Path.of(source.path())).contains("port=\"8032\""));
  }

  @Test
  void missingUdpReaderCountDefaultsToOneAndDisabledUdpDoesNotBind() throws Exception {
    String bare = "<Transport name=\"game-tcp\" provider=\"nio-tcp\" port=\"8032\"/>";
    var withUdp = source(bare + UDP, "", Map.of());
    assertEquals(1, load(withUdp).getInt(CoreConfigurationType.WORKER_SOCKET_READER));
    assertTrue(withUdp.description().contains("game-udp.reader-workers=1"));
    var withoutUdp = source(bare, "", Map.of());
    assertEquals(1, load(withoutUdp).getInt(CoreConfigurationType.WORKER_SOCKET_READER));
    assertTrue(withoutUdp.description().contains("independent UDP readers=0, channels=0"));
  }

  @Test
  void primaryNioUsesIndependentDatagramReaderAndConfiguredConnectionLimit() throws Exception {
    String tcp = "<Transport name=\"game-tcp\" provider=\"nio-tcp\" port=\"8032\"/>";
    var source = source(tcp + UDP, "", Map.of("transport.game-tcp.property.max-connections", "128"));
    var configuration = load(source);
    assertEquals("nio-primary:128", configuration.getString(CoreConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
    assertEquals(1, configuration.getInt(CoreConfigurationType.WORKER_SOCKET_READER));
    assertTrue(source.description().contains("independent UDP readers=1"));
  }

  @Test
  void primaryNioSupportsBoundedIndependentUdpTopology() throws Exception {
    String tcp = "<Transport name=\"game-tcp\" provider=\"nio-tcp\" port=\"8032\"/>";
    var source = source(tcp + UDP, "", Map.of("transport.game-udp.property.reader-workers", "2",
        "transport.game-udp.property.cache-size", "2"));
    var configuration = load(source);
    assertEquals(2, configuration.getInt(CoreConfigurationType.WORKER_SOCKET_READER));
    assertEquals(2, ((SocketConfiguration) configuration.get(CoreConfigurationType.NETWORK_UDP)).cacheSize());
    assertTrue(source.description().contains("independent UDP readers=2, channels=4"));
    for (Map<String, String> invalid : java.util.List.of(
        Map.of("transport.game-udp.property.reader-workers", "17"),
        Map.of("transport.game-udp.property.cache-size", "65"),
        Map.of("transport.game-udp.property.reader-workers", "16",
            "transport.game-udp.property.cache-size", "5"))) {
      assertThrows(IllegalArgumentException.class, () -> source(tcp + UDP, "", invalid));
    }
  }

  @Test
  void rejectsInvalidProvidersAndConflictsWithActionableManual() {
    for (String invalid : java.util.List.of(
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

  @Test
  void rejectsWrongOverridesAndInvalidGlobalValuesBeforeLoadingConfiguration() {
    for (Map<String, String> invalid : java.util.List.of(
        Map.of("transport.nope.port", "9"),
        Map.of("transport.game-tcp.port", "0"),
        Map.of("transport.game-tcp.property.reader-workers", "-1"),
        Map.of("transport.game-tcp.enabled", "false"),
        Map.of("socket.tcp.port", "1"),
        Map.of("max-connections-per-ip", "-1"),
        Map.of("processor", "0"),
        Map.of("unknown-setting", "1"),
        Map.of("max-connection-request-queue-size", "-1"))) {
      var failure = assertThrows(IllegalArgumentException.class,
          () -> source(TCP + UDP, "", invalid));
      assertTrue(failure.getMessage().contains("configuration.example.xml"));
    }
  }

  @Test
  void bundledDefaultUsesNamedTransportAndLeavesOtherListenersDisabled() throws Exception {
    var source = ConfigurationSource.read(null, getClass().getClassLoader(),
        Map.of("transport.tcp.port", "18532"));
    var config = load(source);
    assertEquals("nio-primary:2048", config.getString(CoreConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
    assertEquals(18532, ((SocketConfiguration) config.get(CoreConfigurationType.NETWORK_TCP)).port());
    assertNull(config.get(CoreConfigurationType.NETWORK_UDP));
    assertNull(config.get(CoreConfigurationType.NETWORK_WEBSOCKET));
    assertNull(config.get(CoreConfigurationType.NETWORK_HTTP));
    assertFalse(source.description().contains("nio-udp"));
  }

  private ConfigurationSource source(String transports, String services,
      Map<String, String> overrides) throws Exception {
    var path = Files.createTempFile(directory, "named-", ".xml");
    Files.writeString(path, "<Server schemaVersion=\"2\"><Properties><Property name=\"server-address\">127.0.0.1"
        + "</Property></Properties><Network><Transports>" + transports
        + "</Transports></Network><Services>" + services + "</Services></Server>");
    return ConfigurationSource.read(path.toString(), getClass().getClassLoader(), overrides);
  }

  private DefaultCoreConfiguration load(ConfigurationSource source) throws Exception {
    var configuration = new DefaultCoreConfiguration();
    configuration.loadPrepared(source.path(), source);
    return configuration;
  }
}

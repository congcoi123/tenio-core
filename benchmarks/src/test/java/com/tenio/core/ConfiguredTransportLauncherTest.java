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

package com.tenio.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.entity.Player;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportApplication;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportDatagram;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportEcho;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportExtensions;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportCommandPolicy;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportOrderedCommand;
import com.tenio.core.fixture.transportlauncher.ConfiguredTransportRecovery;
import com.tenio.core.network.Network;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.common.data.DataType;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.packet.PacketHeader;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.jetty.JettyHttp;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.TransportProvider;
import com.tenio.core.transport.netty.NettyWebSocketServer;
import com.tenio.core.transport.nio.LocalDatagramDelivery;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.net.ConnectException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.KeyStore;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises production bootstrap in separate, disposable, loopback-only JVMs. */
class ConfiguredTransportLauncherTest {

    /**
     * Number of times the same external provider fixture is launched to verify repeated startup.
     */
    private static final int PROVIDER_RESTART_ROUNDS = 2;

    /**
     * Maximum attempts to select a non-conflicting fixture port.
     */
    private static final int PORT_SELECTION_ATTEMPTS = 8;

    /**
     * Intermediate 1 socket read timeout milliseconds for this fixture.
     */
    private static final int INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS = 750;

    /**
     * Shortest socket read timeout milliseconds for this fixture.
     */
    private static final int SHORTEST_SOCKET_READ_TIMEOUT_MILLISECONDS = 250;

    /**
     * Longest socket read timeout milliseconds for this fixture.
     */
    private static final int LONGEST_SOCKET_READ_TIMEOUT_MILLISECONDS = 5000;

    /**
     * Shortest future wait seconds for this fixture.
     */
    private static final int SHORTEST_FUTURE_WAIT_SECONDS = 8;

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 8;

    /**
     * Longest future wait seconds for this fixture.
     */
    private static final int LONGEST_FUTURE_WAIT_SECONDS = 45;

    /**
     * Intermediate 1 future wait seconds for this fixture.
     */
    private static final int INTERMEDIATE_1_FUTURE_WAIT_SECONDS = 15;

    /**
     * Short retry pause milliseconds for this fixture.
     */
    private static final int SHORT_RETRY_PAUSE_MILLISECONDS = 20;

    /**
     * Poll wait seconds for this fixture.
     */
    private static final int POLL_WAIT_SECONDS = 8;

    /**
     * Poll wait milliseconds for this fixture.
     */
    private static final int POLL_WAIT_MILLISECONDS = 50;

    /**
     * Future wait milliseconds for this fixture.
     */
    private static final int FUTURE_WAIT_MILLISECONDS = 200;

    /**
     * Long retry pause milliseconds for this fixture.
     */
    private static final int LONG_RETRY_PAUSE_MILLISECONDS = 25;

  /**
   * Creates a test instance for JUnit.
   */
  ConfiguredTransportLauncherTest() {
  }
  /**
   * Loopback host used by packaged transport fixtures.
   */
  private static final String HOST = "127.0.0.1";
  /**
   * Maximum wait for a fixture operation to complete.
   */
  private static final int TIMEOUT = 25;
  /**
   * Maximum wait for socket I/O in the packaged fixture.
   */
  private static final int IO_TIMEOUT = 8000;
  /**
   * Output marker indicating the child server is ready.
   */
  private static final String READY = "CONFIGURED_TRANSPORT_READY selection=";
  /**
   * Output marker confirming child server shutdown.
   */
  private static final String STOPPED = "CONFIGURED_TRANSPORT_STOPPED";
  private static final ObjectMapper JSON = new ObjectMapper();
  /**
   * Temporary directory supplied by JUnit.
   */
  @TempDir
  Path directory;

  /**
   * Verifies the closure probe still fails for a genuine listener and succeeds after it closes.
   * The chosen local source port must never match the tested listener port.
   *
   * @throws IOException if the loopback fixture cannot reserve or bind a port
   */
  @Test
  void closureProbeDistinguishesActiveAndClosedListener() throws IOException {
    int port;
    try (var listener = reserveTcp(0)) {
      port = listener.getLocalPort();
      var failure = assertThrows(AssertionError.class, () -> assertClosed(port));
      assertNotNull(failure.getCause());
      assertTrue(failure.getCause().getMessage().startsWith("Listener is still accepting: "));
    }
    try (var probe = bindDistinctSource(port)) {
      assertNotEquals(port, probe.getLocalPort());
      assertFalse(probe.isConnected());
    }
    assertClosed(port);
  }

  /**
   * Tests named default starts nio tcp web socket and udp.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedDefaultStartsNioTcpWebSocketAndUdp() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("named.xml"), """
        <Server>
          <Properties>
            <Property name="profile">default</Property>
            <Property name="server-address">127.0.0.1</Property>
          </Properties>
          <Network>
            <Transports>
              <Transport name="game-tcp" provider="nio-tcp" port="8032"/>
              <Transport name="game-udp" provider="nio-udp" port="20004" depends-on="game-tcp"/>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
            <Properties><Property name="packet-compression-threshold-bytes">0</Property></Properties>
          </Network>
        </Server>
        """);
    try (var child = launch(ports, xml, true,
        "--transport.game-tcp.port=" + ports.tcp(),
        "--transport.game-udp.port=" + ports.udp(),
        "--transport.browser.port=" + ports.websocket())) {
      child.awaitAutomaticStreamCapacity();
      String configLog = child.log();
      for (String queueSetting : List.of("PROP_MAX_PENDING_PLAYER_COMMANDS",
          "PROP_MAX_PENDING_ROOM_COMMANDS",
          "PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE")) {
        assertTrue(configLog.contains(queueSetting),
            () -> "Named startup did not report " + queueSetting + "\n" + configLog);
      }
      for (String retired : List.of("PROP_MAX_CONNECTION_REQUEST_QUEUE_SIZE", "PROP_SLOW_CONSUMING_WARNING_CONNECTION_RESPONSE_THRESHOLD",
          "WORKER_SOCKET_READER",
          "WORKER_SOCKET_WRITER", "WORKER_WEBSOCKET_PRODUCER", "WORKER_WEBSOCKET_CONSUMER",
          "NETWORK_PROP_SOCKET_READER_BUFFER_SIZE", "NETWORK_PROP_WEBSOCKET_USING_SSL",
          "NETWORK_TCP_TRANSPORT_SELECTION")) {
        assertFalse(configLog.contains(retired), "Named startup reported raw setting: " + retired);
      }
      exchangeWebSocket(ports.websocket(), "browser-default", true);
      verifyRejectedWebSocketPayload(ports.websocket(), false, 1002);
      verifyRejectedWebSocketPayload(ports.websocket(), true, 1003);
      verifyUnknownUdpRejected(child, ports.udp());
      verifyAuthenticatedUdpThroughSelectedTcp(child, ports, "nio-tcp", "named");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * A named Stream bind collision must not disturb the existing owner or
   * leak the Message, Datagram and HTTP endpoints started earlier in the attempt.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedStreamBindCollisionRollsBackOtherEndpoints() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("named-bind-rollback.xml"), """
        <Server schemaVersion="2">
          <Properties>
            <Property name="profile">default</Property>
            <Property name="server-address">127.0.0.1</Property>
          </Properties>
          <Network>
            <Transports>
              <Transport name="game" provider="nio-tcp" port="8032"/>
              <Transport name="companion" provider="nio-udp" port="20004" depends-on="game"/>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
          </Network>
          <Services><Service name="rest" provider="jetty-http" port="9999"/></Services>
        </Server>
        """);
    String[] overrides = {
        "--transport.game.port=" + ports.tcp(),
        "--transport.companion.port=" + ports.udp(),
        "--transport.browser.port=" + ports.websocket(),
        "--service.rest.port=" + ports.http()
    };
    try (var occupied = reserveTcp(ports.tcp());
         var blocked = launch(ports, xml, true, overrides)) {
      blocked.expectFailure("Could not start configured stream nio-tcp");
      // Initiate closure from the client so the owner port can be rebound immediately.
      occupied.setSoTimeout(IO_TIMEOUT);
      try (var client = connect(occupied.getLocalPort()); var accepted = occupied.accept()) {
        accepted.setSoTimeout(IO_TIMEOUT);
        client.getOutputStream().write(42);
        assertEquals(42, accepted.getInputStream().read());
        client.shutdownOutput();
        assertEquals(-1, accepted.getInputStream().read());
      }
      assertClosed(ports.websocket());
      assertClosed(ports.http());
      assertUdpReleased(ports.udp());
    }
    try (var child = launch(ports, xml, true, overrides);
         var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()) {
      child.awaitAutomaticStreamCapacity();
      exchangeHttp(http, ports.http());
      exchangeWebSocket(ports.websocket(), "named-rebind");
      verifyAuthenticatedUdpThroughSelectedTcp(child, ports, "nio-tcp", "named-rebind");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertClosed(ports.http());
    assertUdpReleased(ports.udp());
  }

  /**
   * Two named Stream instances share the processor but not admission capacity or physical routes.
   * A collision on the second port rolls back the first, and a fresh process binds both.
   * @throws Exception if the real launcher or network exchanges fail
   */
  @Test
  void multipleNamedStreamsIsolateRoutesCapsAndRollback() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("named-multiple-streams.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network>
            <Transports>
              <Transport name="primary" provider="nio-tcp" port="8032">
                <Property name="max-connections">2</Property>
              </Transport>
              <Transport name="secondary" provider="nio-tcp" port="8035">
                <Property name="max-connections">1</Property>
              </Transport>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
          </Network>
        </Server>
        """);
    String[] overrides = {
        "--transport.primary.port=" + ports.tcp(),
        "--transport.secondary.port=" + ports.secondStream(),
        "--transport.browser.port=" + ports.websocket()
    };
    try (var occupied = reserveTcp(ports.secondStream());
         var blocked = launch(ports, xml, true, overrides)) {
      blocked.expectFailure("Could not start configured stream nio-tcp (secondary)");
      assertClosed(ports.tcp());
      assertClosed(ports.websocket());
      occupied.setSoTimeout(IO_TIMEOUT);
      try (var client = connect(occupied.getLocalPort()); var accepted = occupied.accept()) {
        accepted.setSoTimeout(IO_TIMEOUT);
        client.getOutputStream().write(42);
        assertEquals(42, accepted.getInputStream().read());
        client.shutdownOutput();
        assertEquals(-1, accepted.getInputStream().read());
      }
    }
    try (var child = launch(ports, xml, true, overrides)) {
      child.awaitLine(READY + "named-streams:primary,secondary");
      assertFalse(child.log().contains("\"NETWORK_TCP\""));
      try (var secondary = connect(ports.secondStream()); var primary = connect(ports.tcp())) {
        loginStreamPlayer(secondary, "named-secondary", "nio-tcp", -1);
        loginStreamPlayer(primary, "named-primary", "nio-tcp", -1);
        try (var excess = connect(ports.secondStream())) {
          assertPeerClosed(excess);
        }
        try (var another = connect(ports.tcp())) {
          loginStreamPlayer(another, "named-primary-second", "nio-tcp", -1);
          exchangeTcpData(secondary, "tcp-data-named-secondary");
          exchangeTcpData(primary, "tcp-data-named-primary");
          exchangeTcpData(another, "tcp-data-named-primary-second");
        }
        exchangeWebSocket(ports.websocket(), "named-browser");
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.secondStream());
    assertClosed(ports.websocket());
  }

  /**
   * A Datagram companion for the second named Stream must never attach to an unpaired Stream.
   * The distinct receive buffers also detect selecting the first factory match.
   * @throws Exception if the real launcher or network exchanges fail
   */
  @Test
  void namedDatagramCompanionUsesExactSecondStreamAndRejectsUnpairedPlayers() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("named-scoped-datagram.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network>
            <Transports>
              <Transport name="first" provider="nio-tcp" port="8032">
                <Property name="reader-buffer-size">1024</Property>
              </Transport>
              <Transport name="paired" provider="nio-tcp" port="8035">
                <Property name="reader-buffer-size">4096</Property>
              </Transport>
              <Transport name="motion" provider="nio-udp" port="20004" depends-on="paired"/>
            </Transports>
          </Network>
        </Server>
        """);
    String[] overrides = {
        "--transport.first.port=" + ports.tcp(),
        "--transport.paired.port=" + ports.secondStream(),
        "--transport.motion.port=" + ports.udp()
    };
    try (var child = launch(ports, xml, true, overrides);
         var firstUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
         var pairedUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
      child.awaitLine(READY + "named-streams:first,paired");
      assertTrue(child.log().contains("motion.depends-on=paired"));
      assertTrue(child.log().contains("motion.effective-receive-limit=4096 bytes"));
      int retiredRoutingId;
      String pairedIdentity;
      try (var first = connect(ports.tcp()); var paired = connect(ports.secondStream())) {
        String firstIdentity = loginStreamPlayer(first, "unpaired", "nio-tcp", -1);
        pairedIdentity = loginStreamPlayer(paired, "paired", "nio-tcp", ports.udp());

        sendUdp(firstUdp, ports.udp(), -1, firstIdentity);
        var rejected = readTcpMap(first);
        assertEquals("INVALID_TRANSPORT_KIND", rejected.getString("result"));
        assertEquals(-1, rejected.getInteger("routing"));
        retiredRoutingId = authenticateUdp(paired, pairedUdp, ports.udp(), pairedIdentity);
        // Larger than the first Stream's reader buffer; the second defines the receive ceiling.
        exchangeUdp(pairedUdp, ports.udp(), retiredRoutingId, "udp-data-large-" + "x".repeat(1500));
        firstUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        sendUdp(firstUdp, ports.udp(), retiredRoutingId, "udp-data-wrong-peer");
        assertThrows(SocketTimeoutException.class, () -> readUdp(firstUdp));
        exchangeTcpData(first, "tcp-data-unpaired");
        exchangeTcpData(paired, "tcp-data-paired");
        first.shutdownOutput();
        assertPeerClosed(first);
        paired.shutdownOutput();
        assertPeerClosed(paired);
      }
      child.drain();

      // A fresh incarnation of the same identity on the unpaired listener cannot
      // acquire the old companion. The old routing ID must not reach it.
      try (var unpaired = connect(ports.tcp())) {
        var proof = DataUtility.newZeroMap().putString("proof", pairedIdentity);
        unpaired.getOutputStream().write(encode(proof, true));
        var reply = readTcpMap(unpaired);
        assertEquals(pairedIdentity, reply.getString("proof"));
        assertEquals("nio-tcp", reply.getString("route"));
        assertEquals(-1, reply.getInteger("datagramPort"));
        sendUdp(pairedUdp, ports.udp(), -1, pairedIdentity);
        assertEquals("INVALID_TRANSPORT_KIND", readTcpMap(unpaired).getString("result"));
        int offset = child.log().length();
        sendUdp(pairedUdp, ports.udp(), retiredRoutingId, "udp-data-retired-scope");
        child.awaitLineAfter("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN", offset);
        pairedUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        assertThrows(SocketTimeoutException.class, () -> readUdp(pairedUdp));
        exchangeTcpData(unpaired, "tcp-data-rejoined-unpaired");
        unpaired.shutdownOutput();
        assertPeerClosed(unpaired);
      }
      child.drain();
      try (var replacement = connect(ports.secondStream())) {
        String identity = loginStreamPlayer(replacement, "new-paired", "nio-tcp", ports.udp());
        int newRoutingId = authenticateUdp(replacement, pairedUdp, ports.udp(), identity);
        assertNotEquals(retiredRoutingId, newRoutingId);
        exchangeUdp(pairedUdp, ports.udp(), newRoutingId, "udp-data-rejoined");
        replacement.shutdownOutput();
        assertPeerClosed(replacement);
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.secondStream());
    assertUdpReleased(ports.udp());
  }

  /**
   * Shared Datagram eligibility is OR across Streams and a Message; unrelated listeners retain exact ownership.
   * Two Message listeners of the same provider also own independent response routes.
   * @throws Exception if a packaged listener or exchange fails
   */
  @Test
  void namedTopologySharesDatagramAndIsolatesMultipleMessageListeners() throws Exception {
    var ports = Ports.allocate();
    int secondWeb;
    int secondUdp;
    // Reserve all original numeric ports while allocating the additional listeners.
    try (var a = reserveTcp(ports.tcp()); var b = reserveTcp(ports.secondStream());
         var c = reserveTcp(ports.websocket()); var d = reserveTcp(ports.http());
         var firstUdp = new DatagramSocket(ports.udp(), InetAddress.getByName(HOST));
         var web = reserveTcp(0); var udp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
      secondWeb = web.getLocalPort();
      secondUdp = udp.getLocalPort();
    }
    Path xml = Files.writeString(directory.resolve("named-shared-datagram.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network><Transports>
            <Transport name="game" provider="nio-tcp" port="8032"/>
            <Transport name="game2" provider="nio-tcp" port="8035"/>
            <Transport name="other" provider="nio-tcp" port="8036"/>
            <Transport name="motion" provider="nio-udp" port="20004" depends-on="game,game2,web"/>
            <Transport name="other-motion" provider="nio-udp" port="20005" depends-on="other"/>
            <Transport name="web" provider="netty-websocket" port="8033"/>
            <Transport name="web2" provider="netty-websocket" port="8034"/>
          </Transports></Network>
        </Server>
        """);
    String[] overrides = {
        "--transport.game.port=" + ports.tcp(), "--transport.game2.port=" + ports.secondStream(),
        "--transport.other.port=" + ports.http(), "--transport.motion.port=" + ports.udp(),
        "--transport.other-motion.port=" + secondUdp, "--transport.web.port=" + ports.websocket(),
        "--transport.web2.port=" + secondWeb
    };
    try (var child = launch(ports, xml, true, overrides);
         var firstUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
         var secondPeer = new DatagramSocket(0, InetAddress.getByName(HOST));
         var otherUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
      child.awaitLine(READY + "named-streams:game,game2,other");
      try (var first = connect(ports.tcp()); var second = connect(ports.secondStream());
           var other = connect(ports.http())) {
        String firstIdentity = loginStreamPlayer(first, "shared-a", "nio-tcp", ports.udp());
        String secondIdentity = loginStreamPlayer(second, "shared-b", "nio-tcp", ports.udp());
        String otherIdentity = loginStreamPlayer(other, "isolated-c", "nio-tcp", secondUdp);
        sendUdp(firstUdp, secondUdp, -1, firstIdentity);
        assertEquals("INVALID_TRANSPORT_KIND", readTcpMap(first).getString("result"));
        int a = authenticateUdp(first, firstUdp, ports.udp(), firstIdentity);
        int b = authenticateUdp(second, secondPeer, ports.udp(), secondIdentity);
        int c = authenticateUdp(other, otherUdp, secondUdp, otherIdentity);
        // Same peer, known routing ID, wrong bound Datagram listener must never route.
        firstUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        sendUdp(firstUdp, secondUdp, a, "udp-data-wrong-listener");
        assertThrows(SocketTimeoutException.class, () -> readUdp(firstUdp));
        exchangeUdp(firstUdp, ports.udp(), a, "udp-data-shared-a");
        exchangeUdp(secondPeer, ports.udp(), b, "udp-data-shared-b");
        exchangeUdp(otherUdp, secondUdp, c, "udp-data-other-c");
        exchangeTcpData(first, "tcp-data-shared-a");
        exchangeTcpData(second, "tcp-data-shared-b");
        exchangeTcpData(other, "tcp-data-other-c");
      }
      child.drain();
      try (var http = HttpClient.newHttpClient();
           var web = new MixedWebPeer(http, ports.websocket(), false);
           var unpaired = new MixedWebPeer(http, secondWeb, false);
           var webUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        String identity = "ws-auth-" + UUID.randomUUID();
        var welcome = web.exchangeMap(DataUtility.newMsgMap().putString("proof", identity));
        assertEquals(ports.udp(), welcome.getInteger("datagramPort"));
        sendUdp(webUdp, secondUdp, -1, identity);
        assertEquals("INVALID_TRANSPORT_KIND", web.readMap().getString("result"));
        sendUdp(webUdp, ports.udp(), -1, identity);
        var accepted = web.readMap();
        assertEquals("SUCCESS", accepted.getString("result"));
        int routingId = accepted.getInteger("routing");
        assertTrue(routingId >= 0);
        exchangeUdp(webUdp, ports.udp(), routingId, "udp-data-from-message");
        web.exchange("ws-data-active-message", false);
        String unpairedIdentity = "ws-auth-" + UUID.randomUUID();
        var unpairedWelcome = unpaired.exchangeMap(DataUtility.newMsgMap().putString("proof", unpairedIdentity));
        assertEquals(-1, unpairedWelcome.getInteger("datagramPort"));
        sendUdp(webUdp, ports.udp(), -1, unpairedIdentity);
        assertEquals("INVALID_TRANSPORT_KIND", unpaired.readMap().getString("result"));
        web.disconnect();
        unpaired.disconnect();
        child.drain();
        sendUdp(webUdp, ports.udp(), routingId, "udp-data-retired-message");
        webUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        assertThrows(SocketTimeoutException.class, () -> readUdp(webUdp));
      }
      exchangeWebSocket(secondWeb, "named-web-b", true);
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.secondStream());
    assertClosed(ports.http());
    assertClosed(ports.websocket());
    assertClosed(secondWeb);
    assertUdpReleased(ports.udp());
    assertUdpReleased(secondUdp);
  }

  /**
   * A Message-only reliable topology can authenticate, deliver and retire a Datagram companion
   * without creating an unrelated Stream listener.
   * @throws Exception if a listener or exchange fails
   */
  @Test
  void messageOnlyTopologySupportsDatagramCompanion() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("message-only-datagram.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network><Transports>
            <Transport name="web" provider="netty-websocket" port="8033"/>
            <Transport name="motion" provider="nio-udp" port="20004" depends-on="web"/>
          </Transports></Network>
        </Server>
        """);
    try (var child = launch(ports, xml, true, "--transport.web.port=" + ports.websocket(),
             "--transport.motion.port=" + ports.udp());
         var http = HttpClient.newHttpClient()) {
      child.awaitLine(READY + "named:no-stream");
      try (var web = new MixedWebPeer(http, ports.websocket(), false);
           var udp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        String identity = "ws-auth-" + UUID.randomUUID();
        var welcome = web.exchangeMap(DataUtility.newMsgMap().putString("proof", identity));
        assertEquals(ports.udp(), welcome.getInteger("datagramPort"));
        sendUdp(udp, ports.udp(), -1, identity);
        var accepted = web.readMap();
        assertEquals("SUCCESS", accepted.getString("result"));
        int routingId = accepted.getInteger("routing");
        exchangeUdp(udp, ports.udp(), routingId, "udp-data-message-only");
        web.exchange("ws-data-message-only", false);
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * A deliberately blocked application authentication consumes exactly one live admission slot.
   * Other physical Stream and Message connections are refused without queued login. Both refusal
   * capacities preserve a final reply when requested and close the exact connection afterward.
   * @throws Exception if the packaged runtime or real sockets fail
   */
  @Test
  void boundedVirtualAdmissionRejectsSaturationAndReusesCapacity() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("bounded-admission.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network><Transports>
            <Transport name="game" provider="nio-tcp" port="8032">
              <Property name="max-connections">4</Property>
            </Transport>
            <Transport name="web" provider="netty-websocket" port="8033">
              <Property name="max-connections">4</Property>
            </Transport>
          </Transports></Network>
          <Configuration><Properties>
            <Property name="max-concurrent-admissions">1</Property>
            <Property name="max-number-players">1</Property>
          </Properties></Configuration>
        </Server>
        """);
    try (var child = launch(ports, xml, true, "--transport.game.port=" + ports.tcp(),
        "--transport.web.port=" + ports.websocket());
         var http = HttpClient.newHttpClient()) {
      // Leave physical listener headroom to isolate application admission and Player refusal.
      child.awaitLine(READY + "named-stream:nio-tcp:4");
      try (var first = connect(ports.tcp())) {
        first.getOutputStream().write(encode(DataUtility.newZeroMap()
            .putString("proof", "admission-hold"), true));
        child.awaitLine("CONFIGURED_ADMISSION_HELD virtual=true");
        try (var second = connect(ports.tcp())) {
          second.getOutputStream().write(encode(DataUtility.newZeroMap()
              .putString("proof", "admission-rejected"), true));
          assertPeerClosed(second);
          verifyFinalCapacityRefusals(http, ports, ConnectionEstablishedResult.REACHED_MAX_CONCURRENT_ADMISSIONS);
        } finally {
          child.releaseAdmission();
        }
        assertEquals("admission-hold", readTcpMap(first).getString("proof"));
        first.shutdownOutput();
        assertPeerClosed(first);
      }
      child.drain();
      try (var next = connect(ports.tcp())) {
        String identity = loginStreamPlayer(next, "admission-reused", "nio-tcp", -1);
        assertNotNull(identity);
        exchangeTcpData(next, "tcp-data-admission-reused");
        verifyFinalCapacityRefusals(http, ports, ConnectionEstablishedResult.REACHED_MAX_PLAYERS);
        exchangeTcpData(next, "tcp-data-admission-reused-after-refusal");
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  private void verifyFinalCapacityRefusals(HttpClient http, Ports ports,
      ConnectionEstablishedResult expected) throws Exception {
    try (var stream = connect(ports.tcp())) {
      stream.getOutputStream().write(encode(DataUtility.newZeroMap()
          .putString("proof", "capacity-refusal-reply"), true));
      assertEquals(expected.name(), readTcpMap(stream).getString("result"));
      assertPeerClosed(stream);
    }
    try (var web = new MixedWebPeer(http, ports.websocket(), false)) {
      web.sendMap(DataUtility.newMsgMap().putString("proof", "capacity-refusal-reply"));
      var reply = web.readMapOrPeerClose();
      assertNotNull(reply, "Refusal reply must precede peer closure");
      assertEquals(expected.name(), reply.getString("result"));
      web.awaitPeerClosed();
    }
  }

  /**
   * The public event route and annotated command route share bounded scheduling and preserve
   * serial exactly-once dispatch on a real Player connection in separate packaged processes.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void eventAndCommandRoutesSerializeRealPlayerInputsExactlyOnce() throws Exception {
    for (boolean commands : List.of(false, true)) {
      var ports = Ports.allocate();
      Path xml = Files.writeString(directory.resolve("serial-gameplay-" + commands + ".xml"), """
          <Server schemaVersion="2">
            <Properties><Property name="profile">default</Property></Properties>
            <Network><Transports>
              <Transport name="game" provider="nio-tcp" port="8032"/>
            </Transports></Network>
          </Server>
          """);
      var profile = commands ? "default,command-fixture" : "default";
      var route = commands ? "command" : "event";
      String first = "tcp-data-serial-first";
      String second = "tcp-data-serial-second";
      try (var child = launch(ports, xml, true, "--profile=" + profile,
               "--transport.game.port=" + ports.tcp())) {
        child.awaitAutomaticStreamCapacity();
        try (var client = connect(ports.tcp())) {
          loginStreamPlayer(client, "serial-gameplay", "nio-tcp", -1);
          client.getOutputStream().write(encode(DataUtility.newZeroMap().putString("proof", first), true));
          child.awaitLine("CONFIGURED_GAMEPLAY " + route + " " + first + " virtual=true");
          client.getOutputStream().write(encode(DataUtility.newZeroMap().putString("proof", second), true));
          client.setSoTimeout(SHORTEST_SOCKET_READ_TIMEOUT_MILLISECONDS);
          try {
            assertThrows(SocketTimeoutException.class, () -> readTcpMap(client));
            assertFalse(child.log().contains("CONFIGURED_GAMEPLAY " + route + " " + second));
          } finally {
            child.releaseGameplay();
            client.setSoTimeout(LONGEST_SOCKET_READ_TIMEOUT_MILLISECONDS);
          }
          var a = readTcpMap(client);
          var b = readTcpMap(client);
          assertEquals(first, a.getString("proof"));
          assertEquals(second, b.getString("proof"));
          assertEquals(route, a.getString("dispatch"));
          assertEquals(route, b.getString("dispatch"));
          child.awaitLine("CONFIGURED_GAMEPLAY " + route + " " + second + " virtual=true");
          assertEquals(2, child.log().lines().filter(line -> line.startsWith("CONFIGURED_GAMEPLAY ")).count());
          client.shutdownOutput();
          assertPeerClosed(client);
        }
        child.drain();
        child.stop();
      }
      assertClosed(ports.tcp());
    }
  }

  /**
   * Holds more idle authenticated streams than the child JVM has carrier threads.
   * A new login and an established-client response must progress concurrently.
   *
   * @throws Exception if a connection, login or shutdown fails
   */
  @Test
  void idleStreamsDoNotExhaustVirtualThreadCarriers() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("shared-selector.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network><Transports>
            <Transport name="game" provider="nio-tcp" port="8032"/>
          </Transports></Network>
        </Server>
        """);
    try (var child = launchWithVmOptions(ports, xml, false, List.of(),
        List.of("-Djdk.virtualThreadScheduler.maxPoolSize=64"),
        "--max-connections-per-ip=104",
        "--transport.game.port=" + ports.tcp())) {
      child.awaitAutomaticStreamCapacity();
      var peers = new ArrayList<Socket>();
      try {
        for (int index = 0; index < 97; index++) {
          var peer = connect(ports.tcp());
          peers.add(peer);
          loginStreamPlayer(peer, "selector-" + index, "nio-tcp", -1);
        }
        // The first player's command must progress while all 97 sockets remain open.
        var established = peers.getFirst();
        String proof = "tcp-data-shared-selector";
        established.getOutputStream().write(
            encode(DataUtility.newZeroMap().putString("proof", proof), true));
        assertEquals(proof, readTcpMap(established).getString("proof"));
      } finally {
        for (var peer : peers) {
          peer.close();
        }
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
  }

  /**
   * Observes both providers through one refusal callback and proves that a rejected
   * connection neither releases another peer's address slot nor enters application admission.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void namedProvidersShareConnectionRefusalEvent() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("named-refusal.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network>
            <Transports>
              <Transport name="game" provider="nio-tcp" port="8032"/>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
          </Network>
        </Server>
        """);
    try (var child = launch(ports, xml, true, "--max-connections-per-ip=1",
        "--transport.game.port=" + ports.tcp(), "--transport.browser.port=" + ports.websocket())) {
      child.awaitAutomaticStreamCapacity();
      try (var survivor = connect(ports.tcp())) {
        exchangeTcp(survivor, "refusal-survivor", "nio-tcp");
        try (var rejected = connect(ports.tcp())) {
          assertPeerClosed(rejected);
        }
        child.awaitLine("CONFIGURED_TRANSPORT_REFUSED provider=nio-tcp remote=" + HOST);
        verifyAddressRefusedWebSocket(ports.websocket());
        child.awaitLine("CONFIGURED_TRANSPORT_REFUSED provider=netty-websocket remote=" + HOST);
        assertEquals(2L, child.log().lines()
            .filter(line -> line.startsWith("CONFIGURED_TRANSPORT_REFUSED provider=")).count());
      }
      child.drain();
      exchangeWebSocket(ports.websocket(), "refusal-capacity-reused");
      assertEquals(2L, child.log().lines()
          .filter(line -> line.startsWith("CONFIGURED_TRANSPORT_REFUSED provider=")).count());
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Verifies an independently registered application filter with a real admitted and refused connection,
   * and exact identity of custom Player and Room subclasses registered through the public API.
   *
   * @throws Exception if a fixture operation fails
   */
  @Test
  void applicationFilterAndCustomEntitiesRemainExtensible() throws Exception {
    var ports = Ports.allocate();
    var xml = writeConfiguration(ports, 0);
    try (var child = launch(ports, xml, true, "--profile=default,extension-fixture",
        "--max-connections-per-ip=2")) {
      child.awaitAutomaticStreamCapacity();
      child.awaitLine("CUSTOM_FILTER_CONFIGURED 2");
      try (var survivor = connect(ports.tcp())) {
        exchangeTcp(survivor, "custom-extension-player", "nio-tcp");
        child.awaitLine("CUSTOM_FILTER_RESULT SUCCESS");
        child.awaitLine("CUSTOM_ENTITIES_REGISTERED");
        try (var rejected = connect(ports.tcp())) {
          assertPeerClosed(rejected);
        }
        child.awaitLine("CUSTOM_FILTER_RESULT REACHED_MAX_CONNECTION_PER_IP");
        child.awaitLine("CONFIGURED_TRANSPORT_REFUSED provider=nio-tcp remote=" + HOST);
      }
      child.drain();
      try (var replacement = connect(ports.tcp())) {
        exchangeTcp(replacement, "custom-filter-slot-reused", "nio-tcp");
      }
      child.stop();
    }
    assertClosed(ports.tcp());
  }

  /** Requires transport termination, without any application reply, after a valid first frame. */
  /**
   * Demonstrates that a pre-admission child consumes and then returns a physical listener slot.
   *
   * @throws Exception if the disposable server or client cannot complete the scenario
   */
  @Test
  void messageNegotiationBoundsIdleChildren() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("message-negotiation.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network><Transports>
            <Transport name="web" provider="netty-websocket" port="8033">
              <Property name="max-connections">1</Property>
              <Property name="handshake-timeout-seconds">1</Property>
              <Property name="first-message-timeout-seconds">3</Property>
            </Transport>
          </Transports></Network>
        </Server>
        """);
    try (var child = launch(ports, xml, true, "--transport.web.port=" + ports.websocket());
         var http = HttpClient.newHttpClient()) {
      child.awaitLine(READY + "named:no-stream");
      try (var silentHandshake = connect(ports.websocket())) {
        assertPeerClosed(silentHandshake);
      }

      var closed = new CompletableFuture<Void>();
      var socket = http.newWebSocketBuilder()
          .buildAsync(URI.create("ws://" + HOST + ":" + ports.websocket() + "/websocket"),
              new NegotiationObserver(closed))
          .get(NEGOTIATION_OBSERVATION_SECONDS, TimeUnit.SECONDS);
      try {
        try (var rejected = connect(ports.websocket())) {
          assertPeerClosed(rejected);
        }
        closed.get(NEGOTIATION_OBSERVATION_SECONDS, TimeUnit.SECONDS);
      } finally {
        socket.abort();
      }
      exchangeWebSocket(ports.websocket(), "message-slot-reused");
      child.stop();
    }
    assertClosed(ports.websocket());
  }

  /** Observes the physical close without sending an application message. */
  private static final class NegotiationObserver implements WebSocket.Listener {
    private final CompletableFuture<Void> closed;

    private NegotiationObserver(CompletableFuture<Void> closed) {
      this.closed = closed;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
      closed.complete(null);
      return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable cause) {
      closed.completeExceptionally(cause);
    }
  }

  /** Maximum wait for the fixture's handshake and observed physical retirement. */
  private static final int NEGOTIATION_OBSERVATION_SECONDS = 5;

  /**
   * Verifies frame-length rejection retires only the offending Stream and keeps the listener usable.
   *
   * @throws Exception if the disposable server or client cannot complete the scenario
   */
  @Test
  void streamFrameLimitClosesOnlyTheOwningRoute() throws Exception {
    var ports = Ports.allocate();
    var xml = writeConfiguration(ports, 0);
    try (var child = launch(ports, xml, true, "--max-stream-frame-bytes=4096")) {
      child.awaitAutomaticStreamCapacity();
      try (var peer = connect(ports.tcp())) {
        var header = new PacketHeader(true, false, false, false, DataType.ZERO);
        var bytes = ByteBuffer.allocate(1 + Short.BYTES)
            .put(CodecUtility.encodeFirstHeaderByte(header)).putShort((short) 4097).array();
        peer.getOutputStream().write(bytes);
        assertPeerClosed(peer);
      }
      try (var healthy = connect(ports.tcp())) {
        exchangeTcp(healthy, "after-frame-refusal", "nio-tcp");
      }
      child.stop();
    }
    assertClosed(ports.tcp());
  }

  private static void verifyAddressRefusedWebSocket(int port) throws Exception {
    var terminal = new CompletableFuture<Void>();
    var replies = new AtomicInteger();
    var listener = new WebSocket.Listener() {
      @Override
      public void onOpen(WebSocket socket) {
        socket.request(1);
      }

      @Override
      public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer bytes, boolean last) {
        replies.incrementAndGet();
        socket.request(1);
        return null;
      }

      @Override
      public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
        terminal.complete(null);
        return null;
      }

      @Override
      public void onError(WebSocket socket, Throwable cause) {
        terminal.complete(null);
      }
    };
    try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()) {
      var web = http.newWebSocketBuilder()
          .buildAsync(URI.create("ws://" + HOST + ":" + port + "/ws"), listener)
          .get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      try {
        web.sendBinary(ByteBuffer.wrap(
            encode(DataUtility.newMsgMap().putString("proof", "refused-message"), false)), true)
            .get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        terminal.get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals(0, replies.get());
      } finally {
        web.abort();
      }
    }
  }

  /**
   * Tests configured primary uses normal port and authenticated udp.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void configuredPrimaryUsesNormalPortAndAuthenticatedUdp() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("primary.xml"), """
        <Server schemaVersion="2">
          <Properties>
            <Property name="profile">default</Property>
            <Property name="server-address">127.0.0.1</Property>
          </Properties>
          <Network>
            <Transports>
              <Transport name="game-tcp" provider="nio-tcp" port="8032">
                <Property name="max-connections">128</Property>
              </Transport>
              <Transport name="game-udp" provider="nio-udp" port="20004" depends-on="game-tcp"/>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
            <Properties><Property name="packet-compression-threshold-bytes">0</Property></Properties>
          </Network>
        </Server>
        """);
    try (var child = launch(ports, xml, true,
        "--transport.game-tcp.port=" + ports.tcp(),
        "--transport.game-udp.port=" + ports.udp(),
        "--transport.browser.port=" + ports.websocket())) {
      child.awaitLine(READY + "named-stream:nio-tcp:128");
      exchangeWebSocket(ports.websocket(), "browser-primary");
      verifyUnknownUdpRejected(child, ports.udp());
      verifyAuthenticatedUdpThroughSelectedTcp(child, ports, "nio-tcp", "primary");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * Tests configured primary supports independent udp readers and channels.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void configuredPrimarySupportsIndependentUdpReadersAndChannels() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("primary-udp-group.xml"), """
        <Server schemaVersion="2">
          <Properties>
            <Property name="profile">default</Property>
            <Property name="server-address">127.0.0.1</Property>
          </Properties>
          <Network>
            <Transports>
              <Transport name="game-tcp" provider="nio-tcp" port="8032"/>
              <Transport name="game-udp" provider="nio-udp" port="20004" depends-on="game-tcp">
                <Property name="reader-workers">2</Property>
                <Property name="cache-size">2</Property>
              </Transport>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
            <Properties><Property name="packet-compression-threshold-bytes">0</Property></Properties>
          </Network>
        </Server>
        """);
    String[] overrides = {
        "--transport.game-tcp.port=" + ports.tcp(),
        "--transport.game-udp.port=" + ports.udp(),
        "--transport.browser.port=" + ports.websocket()};
    try (var occupied = LocalDatagramDelivery.bindExclusive(ports.udp());
         var blocked = launch(ports, xml, true, overrides)) {
      blocked.expectFailure("Could not bind configured datagram endpoint");
      assertTrue(occupied.isOpen());
    }
    try (var child = launch(ports, xml, true, overrides)) {
      child.awaitAutomaticStreamCapacity();
      String firstIdentity = "udp-auth-" + UUID.randomUUID();
      String secondIdentity = "udp-auth-" + UUID.randomUUID();
      try (var first = connect(ports.tcp());
           var second = connect(ports.tcp());
           var firstUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var secondUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var rival = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        exchangeTcp(first, firstIdentity, "nio-tcp");
        exchangeTcp(second, secondIdentity, "nio-tcp");
        int firstRoutingId = authenticateUdp(first, firstUdp, ports.udp(), firstIdentity);
        int secondRoutingId = authenticateUdp(second, secondUdp, ports.udp(), secondIdentity);
        assertNotEquals(firstRoutingId, secondRoutingId);
        exchangeUdp(firstUdp, ports.udp(), firstRoutingId, "udp-data-first");
        exchangeUdp(secondUdp, ports.udp(), secondRoutingId, "udp-data-second");
        rival.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        sendUdp(rival, ports.udp(), firstRoutingId, "udp-data-forged");
        assertThrows(SocketTimeoutException.class, () -> readUdp(rival));
        exchangeUdp(firstUdp, ports.udp(), firstRoutingId, "udp-data-owner");
        exchangeUdp(secondUdp, ports.udp(), secondRoutingId, "udp-data-other");
      }
      exchangeWebSocket(ports.websocket(), "browser-group");
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * Builds a provider JAR using only the public transport SPI and JDK, then runs the
   * same application launcher with an unknown provider ID and setting. The packaged
   * invocation also checks the immutable framework artifacts before and after the test.
   *
   * @throws Exception if compilation, admission, real connection traffic, shutdown or a rejection fails
   */
  @Test
  void independentStreamProviderJarSupportsRealConnectionAndRebind() throws Exception {
    var before = packagedCoreHashes();
    var jars = buildExternalProbeJars();
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("external-provider.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network>
            <Transports>
              <Transport name="probe" provider="external-stream-probe" port="8032"/>
            </Transports>
            <Properties><Property name="packet-compression-threshold-bytes">0</Property></Properties>
          </Network>
        </Server>
        """);
    String port = "--transport.probe.port=" + ports.tcp();
    String chunk = "--transport.probe.property.receive-chunk=37";
    for (int attempt = 0; attempt < PROVIDER_RESTART_ROUNDS; attempt++) {
      try (var child = launch(ports, xml, true, List.of(jars.provider()), port, chunk)) {
        child.awaitLine("EXTERNAL_PROBE_RECEIVE_CHUNK=37");
        child.awaitLine(READY + "named-stream:external-stream-probe:2");
        try (var tcp = connect(ports.tcp())) {
          exchangeTcp(tcp, "udp-auth-" + UUID.randomUUID(), "external-stream-probe");
          exchangeTcpData(tcp, "tcp-data-external-provider-" + attempt);
          child.stop();
          assertPeerClosed(tcp);
        }
      }
      assertClosed(ports.tcp());
    }
    try (var absent = launch(ports, xml, true, List.of(), port)) {
      absent.expectFailure("transport schema not installed");
    }
    assertClosed(ports.tcp());
    try (var invalid = launch(ports, xml, true, List.of(jars.provider()), port,
        "--transport.probe.property.receive-chunk=0")) {
      invalid.expectFailure("expected an integer from 1 to 8192");
    }
    assertClosed(ports.tcp());
    try (var duplicate = launch(ports, xml, true, List.of(jars.duplicate()), port)) {
      duplicate.expectFailure("A transport provider is already registered: external-stream-probe");
    }
    assertClosed(ports.tcp());
    assertEquals(before, packagedCoreHashes(), "Provider acceptance must not modify the packaged host");
  }

  /**
   * Exercises authenticated datagrams through a separately compiled provider JAR,
   * including exact endpoint rebind, missing provider and invalid/duplicate rejection.
   *
   * @throws Exception if the runtime cannot admit, route or retire a datagram peer
   */
  @Test
  void independentDatagramProviderJarSupportsAuthenticatedCompanionAndRebind() throws Exception {
    final var before = packagedCoreHashes();
    var jars = buildExternalProbeJars();
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("external-datagram.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network>
            <Transports>
              <Transport name="game" provider="nio-tcp" port="8032">
                <Property name="reader-buffer-size">4096</Property>
              </Transport>
              <Transport name="probe" provider="external-datagram-probe"
                         depends-on="game" port="8033"/>
            </Transports>
            <Properties><Property name="packet-compression-threshold-bytes">0</Property></Properties>
          </Network>
        </Server>
        """);
    String tcp = "--transport.game.port=" + ports.tcp();
    String udp = "--transport.probe.port=" + ports.udp();
    String ceiling = "--transport.probe.property.receive-ceiling=2048";
    for (int attempt = 0; attempt < PROVIDER_RESTART_ROUNDS; attempt++) {
      try (var child = launch(ports, xml, true, List.of(jars.provider()), tcp, udp, ceiling)) {
        child.awaitLine("EXTERNAL_DATAGRAM_RECEIVE_CEILING=2048");
        child.awaitAutomaticStreamCapacity();
        verifyUnknownUdpRejected(child, ports.udp());
        String identity = "udp-auth-" + UUID.randomUUID();
        try (var connection = connect(ports.tcp());
             var peer = new DatagramSocket(0, InetAddress.getByName(HOST));
             var rival = new DatagramSocket(0, InetAddress.getByName(HOST))) {
          exchangeTcp(connection, identity, "nio-tcp");
          int routingId = authenticateUdp(connection, peer, ports.udp(), identity);
          exchangeUdp(peer, ports.udp(), routingId, "udp-data-external-" + attempt);
          rival.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
          sendUdp(rival, ports.udp(), routingId, "udp-data-forged");
          assertThrows(SocketTimeoutException.class, () -> readUdp(rival));
          exchangeUdp(peer, ports.udp(), routingId, "udp-data-owner-" + attempt);
          exchangeTcpData(connection, "tcp-data-external-" + attempt);
          connection.shutdownOutput();
          assertPeerClosed(connection);
          child.drain();
          int offset = child.log().length();
          peer.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
          sendUdp(peer, ports.udp(), routingId, "udp-data-retired");
          child.awaitLineAfter("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN", offset);
          assertThrows(SocketTimeoutException.class, () -> readUdp(peer));
        }
        child.stop();
      }
      assertClosed(ports.tcp());
      assertUdpReleased(ports.udp());
    }
    try (var absent = launch(ports, xml, true, List.of(), tcp, udp)) {
      absent.expectFailure("transport schema not installed");
    }
    assertClosed(ports.tcp());
    assertUdpReleased(ports.udp());
    try (var invalid = launch(ports, xml, true, List.of(jars.provider()), tcp, udp,
        "--transport.probe.property.receive-ceiling=1")) {
      invalid.expectFailure("Invalid independent datagram receive-ceiling");
    }
    assertClosed(ports.tcp());
    assertUdpReleased(ports.udp());
    try (var duplicate = launch(ports, xml, true, List.of(jars.duplicateDatagram()), tcp, udp)) {
      duplicate.expectFailure("Duplicate datagram provider: external-datagram-probe");
    }
    assertClosed(ports.tcp());
    assertUdpReleased(ports.udp());
    assertEquals(before, packagedCoreHashes(), "Provider acceptance must not modify the packaged host");
  }

  /**
   * Verifies an independently compiled reliable Message provider against the unchanged host
   * using a different wire envelope, real authentication, request/reply, and exact rebind.
   *
   * @throws Exception if provider installation or application acceptance fails
   */
  @Test
  void independentMessageProviderJarSupportsRealConnectionAndRebind() throws Exception {
    var before = packagedCoreHashes();
    var jars = buildExternalProbeJars();
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("external-message.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network>
            <Transports>
              <Transport name="probe" provider="external-message-probe" port="8033"/>
            </Transports>
            <Properties><Property name="packet-compression-threshold-bytes">0</Property></Properties>
          </Network>
        </Server>
        """);
    String port = "--transport.probe.port=" + ports.websocket();
    String ceiling = "--transport.probe.property.message-ceiling=2048";
    for (int attempt = 0; attempt < PROVIDER_RESTART_ROUNDS; attempt++) {
      try (var child = launch(ports, xml, true, List.of(jars.provider()), port, ceiling)) {
        child.awaitLine("EXTERNAL_MESSAGE_CEILING=2048");
        child.awaitLine(READY + "named:no-stream");
        try (var socket = connect(ports.websocket())) {
          String identity = "ws-auth-" + UUID.randomUUID();
          String proof = "ws-data-external-" + attempt;
          var initial = exchangeIndependentMessage(socket, identity);
          assertEquals(identity, initial.getString("proof"));
          assertEquals("external-message-probe", initial.getString("messageProvider"));
          assertEquals(proof, exchangeIndependentMessage(socket, proof).getString("proof"));
          child.stop();
          assertPeerClosed(socket);
        }
      }
      assertClosed(ports.websocket());
    }
    try (var absent = launch(ports, xml, true, List.of(), port)) {
      absent.expectFailure("transport schema not installed");
    }
    assertClosed(ports.websocket());
    try (var invalid = launch(ports, xml, true, List.of(jars.provider()), port,
        "--transport.probe.property.message-ceiling=1")) {
      invalid.expectFailure("Invalid independent message-ceiling");
    }
    assertClosed(ports.websocket());
    try (var duplicate = launch(ports, xml, true, List.of(jars.duplicateMessage()), port)) {
      duplicate.expectFailure("Duplicate message provider: external-message-probe");
    }
    assertClosed(ports.websocket());
    assertEquals(before, packagedCoreHashes(), "Provider acceptance must not modify the packaged host");
  }

  private static MsgPackMap exchangeIndependentMessage(Socket socket, String proof) throws IOException {
    byte[] request = encode(DataUtility.newMsgMap().putString("proof", proof), false);
    var output = new DataOutputStream(socket.getOutputStream());
    output.writeInt(request.length);
    output.write(request);
    output.flush();
    var input = new DataInputStream(socket.getInputStream());
    int size = input.readInt();
    assertTrue(size > 0 && size <= 2048);
    byte[] bytes = input.readNBytes(size);
    assertEquals(size, bytes.length);
    assertFalse(CodecUtility.decodeFirstHeaderByte(bytes[0]).hasLengthPrefixed());
    return (MsgPackMap) new BinaryPacketDecoder().decode(bytes);
  }

  /**
   * The original provider JAR and a variant with a deliberately conflicting service entry.
   *
   * @param provider valid external provider
   * @param duplicate duplicate stream-service negative control
   * @param duplicateDatagram duplicate datagram-service negative control
   * @param duplicateMessage duplicate message-service negative control
   * @since 2.0.0
   */
  private record ProbeJars(Path provider, Path duplicate, Path duplicateDatagram, Path duplicateMessage) { }

  private ProbeJars buildExternalProbeJars() throws Exception {
    Path testClasses = Path.of(getClass().getProtectionDomain().getCodeSource()
        .getLocation().toURI()).toAbsolutePath().normalize();
    Path source = testClasses.getParent().getParent().getParent()
        .resolve("benchmarks/src/provider-canary/java/example/tenio/canary");
    Path spi = Path.of(TransportProvider.class.getProtectionDomain()
        .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
    Path classes = Files.createTempDirectory(directory, "external-provider-classes-");
    var compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "JDK compiler is required for independent provider acceptance");
    var errors = new ByteArrayOutputStream();
    int result = compiler.run(null, null, errors, "--release", "21", "-proc:none",
        "-classpath", spi.toString(), "-d", classes.toString(),
        source.resolve("ProbeProvider.java").toString(), source.resolve("ProbeSchema.java").toString(),
        source.resolve("ProbeDatagramProvider.java").toString(),
        source.resolve("ProbeDatagramSchema.java").toString(),
        source.resolve("ProbeMessageProvider.java").toString(), source.resolve("ProbeMessageSchema.java").toString());
    assertEquals(0, result, errors.toString(StandardCharsets.UTF_8));
    Path provider = directory.resolve("external-stream-probe.jar");
    Path duplicate = directory.resolve("external-stream-duplicate.jar");
    Path duplicateDatagram = directory.resolve("external-datagram-duplicate.jar");
    Path duplicateMessage = directory.resolve("external-message-duplicate.jar");
    writeProbeJar(provider, classes, false, false, false);
    writeProbeJar(duplicate, classes, true, false, false);
    writeProbeJar(duplicateDatagram, classes, false, true, false);
    writeProbeJar(duplicateMessage, classes, false, false, true);
    return new ProbeJars(provider, duplicate, duplicateDatagram, duplicateMessage);
  }

  private static void writeProbeJar(Path output, Path classes, boolean duplicate,
      boolean duplicateDatagram, boolean duplicateMessage) throws IOException {
    try (var archive = new JarOutputStream(Files.newOutputStream(output));
         var paths = Files.walk(classes)) {
      for (Path path : paths.filter(Files::isRegularFile).sorted().toList()) {
        archive.putNextEntry(new JarEntry(classes.relativize(path).toString().replace('\\', '/')));
        Files.copy(path, archive);
        archive.closeEntry();
      }
      String provider = "example.tenio.canary.ProbeProvider\n";
      if (duplicate) {
        provider += "example.tenio.canary.ProbeProvider$Duplicate\n";
      }
      archive.putNextEntry(new JarEntry(
          "META-INF/services/com.tenio.core.transport.api.TransportProvider"));
      archive.write(provider.getBytes(StandardCharsets.UTF_8));
      archive.closeEntry();
      archive.putNextEntry(new JarEntry(
          "META-INF/services/com.tenio.core.transport.configuration.TransportConfigurationSchema"));
      archive.write(("example.tenio.canary.ProbeSchema\n"
          + "example.tenio.canary.ProbeDatagramSchema\n"
          + "example.tenio.canary.ProbeMessageSchema\n").getBytes(StandardCharsets.UTF_8));
      archive.closeEntry();
      archive.putNextEntry(new JarEntry(
          "META-INF/services/com.tenio.core.transport.api.DatagramListenerProvider"));
      String datagram = "example.tenio.canary.ProbeDatagramProvider\n";
      if (duplicateDatagram) {
        datagram += "example.tenio.canary.ProbeDatagramProvider$Duplicate\n";
      }
      archive.write(datagram.getBytes(StandardCharsets.UTF_8));
      archive.closeEntry();
      archive.putNextEntry(new JarEntry(
          "META-INF/services/com.tenio.core.transport.api.MessageListenerProvider"));
      String message = "example.tenio.canary.ProbeMessageProvider\n";
      if (duplicateMessage) {
        message += "example.tenio.canary.ProbeMessageProvider$Duplicate\n";
      }
      archive.write(message.getBytes(StandardCharsets.UTF_8));
      archive.closeEntry();
    }
  }

  private static Map<Path, String> packagedCoreHashes() throws Exception {
    var result = new HashMap<Path, String>();
    for (Class<?> type : List.of(Player.class,
        PlayerIncarnationRegistry.class,
        TransportProvider.class,
        NioTcpStreamTransportProvider.class,
        NettyWebSocketServer.class,
        JettyHttp.class,
        Network.class)) {
      Path origin = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
      if (Files.isRegularFile(origin)) {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(origin));
        result.put(origin, HexFormat.of().formatHex(digest));
      }
    }
    Path runtime = Path.of(Network.class.getProtectionDomain()
        .getCodeSource().getLocation().toURI()).toRealPath();
    if (Files.isRegularFile(runtime)) {
      assertEquals(7, result.size(), "Packaged acceptance must freeze all seven Core JARs");
    }
    return Map.copyOf(result);
  }

  /**
   * Checks that a capped private NIO listener does not constrain the ordinary NIO port.
   *
   * @throws Exception if the disposable real server workload fails
   */
  @Test
  void configuredCompanionPreservesPrimaryWireRoutesAndEnforcesItsOwnCap() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-streams:game,second";
    Path xml = writeConfiguration(ports, 2);
    try (var child = launch(ports, xml, "--transport.second.property.max-connections=1")) {
      child.awaitLine(READY + selection);
      try (var secondStream = connect(ports.secondStream());
           var primary = connect(ports.tcp())) {
        exchangeTcp(secondStream, "candidate", "nio-tcp");
        exchangeTcp(primary, "baseline", "nio-tcp");
        exchangeWebSocket(ports.websocket(), "browser-companion");
        verifyUnknownUdpRejected(child, ports.udp());
        try (var excess = connect(ports.secondStream())) {
          // A refused connection may deliver EOF or reset depending on the OS.
          assertPeerClosed(excess);
        }
        try (var anotherPrimary = connect(ports.tcp())) {
          exchangeTcp(anotherPrimary, "baseline-after-cap", "nio-tcp");
        }
        // Keep the accepted candidate open through actual Core shutdown.
        child.stop();
        assertPeerClosed(secondStream);
      }
    }
    assertClosed(ports.secondStream());
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Tests xml companion selection starts the exact requested route.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void xmlCompanionSelectionStartsTheExactRequestedRoute() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-streams:game,second";
    try (var child = launch(ports, writeConfiguration(ports, 2))) {
      child.awaitLine(READY + selection);
      try (var secondStream = connect(ports.secondStream())) {
        exchangeTcp(secondStream, "xml-candidate", "nio-tcp");
      }
      child.stop();
    }
    assertClosed(ports.secondStream());
  }

  /**
   * Overrides private staging at startup without disturbing the current port owner.
   *
   * @throws Exception if the disposable real server workload fails
   */
  @Test
  void disableOverrideLeavesOccupiedCompanionPortAlone() throws Exception {
    var ports = Ports.allocate();
    Path xml = writeConfiguration(ports, 2);
    try (var occupied = reserveTcp(ports.secondStream());
         var child = launch(ports, xml, "--transport.second.enabled=false", "--transport.motion.enabled=false")) {
      child.awaitAutomaticStreamCapacity();
      try (var primary = connect(ports.tcp())) {
        exchangeTcp(primary, "override", "nio-tcp");
      }
      child.stop();
      verifyOccupiedListener(occupied);
    }
    assertClosed(ports.tcp());
  }

  /**
   * Tests conflicting configured port aborts real launcher before ready.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void conflictingConfiguredPortAbortsRealLauncherBeforeReady() throws Exception {
    var ports = Ports.allocate();
    try (var child = launch(ports, writeConfiguration(ports, 2),
        "--transport.second.port=" + ports.tcp())) {
      child.expectFailure("ports must not conflict");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Tests actual bind failure aborts startup and preserves the existing owner.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void actualBindFailureAbortsStartupAndPreservesTheExistingOwner() throws Exception {
    var ports = Ports.allocate();
    try (var occupied = reserveTcp(ports.secondStream());
         var child = launch(ports,
             writeConfiguration(ports, 2))) {
      child.expectFailure("Could not start configured stream");
      verifyOccupiedListener(occupied);
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Tests replacement uses configured port and switches back through fresh core processes.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementUsesConfiguredPortAndSwitchesBackThroughFreshCoreProcesses() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:2";
    // Close clients before changing JVMs so the server isn't holding a live connection
    // or an active-close TIME_WAIT on its well-known port.
    try (var baseline = launch(ports, null, "--transport.motion.enabled=false")) {
      baseline.awaitAutomaticStreamCapacity();
      try (var client = connect(ports.tcp())) {
        exchangeTcp(client, "before-replacement", "nio-tcp");
        client.shutdownOutput();
        assertPeerClosed(client);
      }
      baseline.drain();
      baseline.stop();
    }
    try (var candidate = launch(ports, null, "--transport.motion.enabled=false",
        "--transport.game.property.max-connections=2")) {
      candidate.awaitLine(READY + selection);
      try (var client = connect(ports.tcp())) {
        exchangeTcp(client, "replacement", "nio-tcp");
        client.shutdownOutput();
        assertPeerClosed(client);
      }
      exchangeWebSocket(ports.websocket(), "browser-during-replacement");
      candidate.drain();
      candidate.stop();
    }
    assertClosed(ports.secondStream());
    try (var restored = launch(ports, null, "--transport.motion.enabled=false",
        "--transport.game.property.max-connections=2048")) {
      restored.awaitLine(READY + "named-stream:nio-tcp:2048");
      try (var client = connect(ports.tcp())) {
        exchangeTcp(client, "after-replacement", "nio-tcp");
        client.shutdownOutput();
        assertPeerClosed(client);
      }
      restored.drain();
      restored.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Tests replacement tcp only enforces cap and closes an active peer.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementTcpOnlyEnforcesCapAndClosesAnActivePeer() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:1";
    try (var child = launch(ports, null, "--transport.game.property.max-connections=1",
        "--transport.motion.enabled=false", "--transport.web.enabled=false")) {
      child.awaitLine(READY + selection);
      try (var first = connect(ports.tcp())) {
        exchangeTcp(first, "tcp-only-replacement", "nio-tcp");
        try (var excess = connect(ports.tcp())) {
          assertPeerClosed(excess);
        }
        child.stop();
        assertPeerClosed(first);
      }
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertClosed(ports.secondStream());
  }

  /**
   * Tests replacement rejects unsupported udp worker configuration before ready.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementRejectsUnsupportedUdpWorkerConfigurationBeforeReady() throws Exception {
    var ports = Ports.allocate();
    try (var child = launch(ports, null,
        "--transport.motion.property.reader-workers=0")) {
      child.expectFailure("reader-workers");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Confirms a private replacement bind conflict aborts rather than selecting another listener.
   *
   * @throws Exception if the disposable real server workload fails
   */
  @Test
  void occupiedReplacementPortAbortsRatherThanFallingBackToPrimary() throws Exception {
    var ports = Ports.allocate();
    try (var occupied = reserveTcp(ports.tcp());
         var child = launch(ports, null, "--transport.motion.enabled=false",
             "--transport.game.property.max-connections=2")) {
      child.expectFailure("Could not start configured stream");
      verifyOccupiedListener(occupied);
    }
    assertClosed(ports.websocket());
    assertClosed(ports.secondStream());
  }

  /**
   * Tests companion supports authenticated udp and does not redirect its physical endpoint.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void companionSupportsAuthenticatedUdpAndDoesNotRedirectItsPhysicalEndpoint() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-streams:game,second";
    try (var child = launch(ports, writeConfiguration(ports, 2))) {
      child.awaitLine(READY + selection);
      String secondStreamIdentity = "udp-auth-" + UUID.randomUUID();
      String primaryIdentity = "udp-auth-" + UUID.randomUUID();
      try (var secondStream = connect(ports.secondStream());
           var primary = connect(ports.tcp());
           var secondStreamUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var primaryUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var rival = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        exchangeTcp(secondStream, secondStreamIdentity, "nio-tcp");
        exchangeTcp(primary, primaryIdentity, "nio-tcp");
        int secondStreamRoutingId = authenticateUdp(secondStream, secondStreamUdp, ports.udp(), secondStreamIdentity);
        int primaryRoutingId = authenticateUdp(primary, primaryUdp, ports.udp(), primaryIdentity);
        assertNotEquals(secondStreamRoutingId, primaryRoutingId);
        exchangeUdp(secondStreamUdp, ports.udp(), secondStreamRoutingId, "udp-data-secondary-one");
        exchangeUdp(primaryUdp, ports.udp(), primaryRoutingId, "udp-data-primary-one");

        // A rival holding the integer routing ID cannot move an authenticated secondary endpoint.
        rival.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        sendUdp(rival, ports.udp(), secondStreamRoutingId, "udp-data-rival");
        assertThrows(SocketTimeoutException.class, () -> readUdp(rival));

        // Even a repeated explicit authentication cannot replace the secondary physical UDP binding.
        sendUdp(rival, ports.udp(), -1, secondStreamIdentity);
        var duplicate = readTcpMap(secondStream);
        assertEquals("INVALID_TRANSPORT_KIND", duplicate.getString("result"));
        assertEquals(-1, duplicate.getInteger("routing"));

        // TCP remains usable after both accepted and rejected UDP traffic.
        secondStream.getOutputStream().write(encode(
            DataUtility.newZeroMap().putString("proof", "tcp-data-after-udp"), true));
        assertEquals("tcp-data-after-udp", readTcpMap(secondStream).getString("proof"));
        exchangeUdp(secondStreamUdp, ports.udp(), secondStreamRoutingId, "udp-data-secondary-two");
        exchangeUdp(primaryUdp, ports.udp(), primaryRoutingId, "udp-data-primary-two");

        secondStream.shutdownOutput();
        assertPeerClosed(secondStream);
        primary.shutdownOutput();
        assertPeerClosed(primary);
        child.drain();
        sendUdp(secondStreamUdp, ports.udp(), secondStreamRoutingId, "udp-data-retired");
        child.awaitLine("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
        child.stop();
      }
    }
  }

  /**
   * Tests authenticated udp works across same port tcp replacement and explicit switchback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void authenticatedUdpWorksAcrossSamePortTcpReplacementAndExplicitSwitchback() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:2";
    try (var baseline = launch(ports, null)) {
      baseline.awaitAutomaticStreamCapacity();
      verifyAuthenticatedUdpThroughSelectedTcp(baseline, ports, "nio-tcp", "baseline");
    }
    try (var replacement = launch(ports, null, "--transport.motion.property.reader-workers=1",
        "--transport.game.property.max-connections=2")) {
      replacement.awaitLine(READY + selection);
      exchangeWebSocket(ports.websocket(), "browser-replacement-udp");
      verifyAuthenticatedUdpThroughSelectedTcp(replacement, ports, "nio-tcp", "replacement");
    }
    assertClosed(ports.tcp());
    assertUdpReleased(ports.udp());
    try (var restored = launch(ports, null, "--transport.game.property.max-connections=2048")) {
      restored.awaitLine(READY + "named-stream:nio-tcp:2048");
      verifyAuthenticatedUdpThroughSelectedTcp(restored, ports, "nio-tcp", "restored");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * Tests occupied independent udp port aborts replacement and preserves existing owner.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void occupiedIndependentUdpPortAbortsReplacementAndPreservesExistingOwner() throws Exception {
    var ports = Ports.allocate();
    try (var occupied = new DatagramSocket(ports.udp(), InetAddress.getByName(HOST));
         var child = launch(ports, null, "--transport.motion.property.reader-workers=1",
             "--transport.game.property.max-connections=2")) {
      child.expectFailure("Could not bind configured datagram endpoint");
      occupied.setSoTimeout(IO_TIMEOUT);
      byte[] proof = {42};
      try (var sender = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        sender.send(new DatagramPacket(proof, proof.length, new InetSocketAddress(HOST, ports.udp())));
      }
      var received = new DatagramPacket(new byte[8], 8);
      occupied.receive(received);
      assertEquals(1, received.getLength());
      assertEquals(42, received.getData()[0]);
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Exercises the real NIO TCP, UDP and WebSocket routes during connection churn.
   *
   * @throws Exception if the disposable real server workload fails
   */
  @Test
  void primaryMixedTransportWorkloadPreservesPeerIsolationDuringConnectionChurn() throws Exception {
    verifyMixedTransportWorkload(false, false, 100);
  }

  /**
   * Tests replacement mixed transport workload preserves peer isolation during connection churn.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementMixedTransportWorkloadPreservesPeerIsolationDuringConnectionChurn()
      throws Exception {
    verifyMixedTransportWorkload(true, false, 100);
  }

  /**
   * Tests replacement supports standalone http during extended mixed traffic.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementSupportsStandaloneHttpDuringExtendedMixedTraffic() throws Exception {
    verifyMixedTransportWorkload(true, true, 300);
  }

  /**
   * Tests replacement rejects an http port conflicting with web socket before ready.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementRejectsAnHttpPortConflictingWithWebSocketBeforeReady() throws Exception {
    var ports = Ports.allocate();
    try (var child = launch(ports, null, "--transport.motion.property.reader-workers=1",
        "--service.rest.enabled=true", "--service.rest.port=" + ports.websocket(),
        "--transport.game.property.max-connections=2")) {
      child.expectFailure("ports must not conflict");
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * Tests occupied http port aborts replacement and preserves current owner.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void occupiedHttpPortAbortsReplacementAndPreservesCurrentOwner() throws Exception {
    var ports = Ports.allocate();
    try (var occupied = reserveTcp(ports.http());
         var child = launch(ports, null, "--transport.motion.property.reader-workers=1",
             "--service.rest.enabled=true", "--service.rest.port=" + ports.http(),
             "--transport.game.property.max-connections=2")) {
      child.expectFailure("Could not start configured HTTP");
      verifyOccupiedListener(occupied);
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * Tests replacement tcp bind failure rolls back already started private http.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void replacementTcpBindFailureRollsBackAlreadyStartedPrivateHttp() throws Exception {
    var ports = Ports.allocate();
    try (var occupied = reserveTcp(ports.tcp());
         var child = launch(ports, null, "--transport.motion.property.reader-workers=1",
             "--service.rest.enabled=true", "--service.rest.port=" + ports.http(),
             "--transport.game.property.max-connections=2")) {
      child.expectFailure("Could not start configured stream");
      verifyOccupiedListener(occupied);
    }
    assertClosed(ports.http());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  /**
   * Tests retained recovery preserves state during continuous four transport traffic.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void retainedRecoveryPreservesStateDuringContinuousFourTransportTraffic() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:8";
    try (var child = launch(ports, null, "--transport.motion.property.reader-workers=1",
        "--profile=default,recovery-fixture", "--service.rest.enabled=true", "--service.rest.port=" + ports.http(),
        "--transport.game.property.max-connections=8")) {
      child.awaitLine(READY + selection);
      try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
           var survivor = connect(ports.tcp());
           var survivorUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var browser = new MixedWebPeer(http, ports.websocket());
           var first = connect(ports.tcp());
           var firstUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        int survivorRoutingId = admitMixedPeer(survivor, survivorUdp, ports.udp(), "nio-tcp");
        String identity = "udp-auth-recovery-" + UUID.randomUUID();
        first.getOutputStream().write(encode(
            DataUtility.newZeroMap().putString("proof", identity), true));
        var admission = readTcpMap(first);
        assertEquals(identity, admission.getString("proof"));
        assertEquals("nio-tcp", admission.getString("route"));
        String token = admission.getString("token");
        assertTrue(token != null && !token.isBlank(), "Missing fixture recovery token");
        int firstRoutingId = authenticateUdp(first, firstUdp, ports.udp(), identity);
        for (int score = 1; score <= 10; score++) {
          mutateRecoveredPlayer(first, score);
        }

        // All four survivor streams start together and stay in the same child across recovery.
        int rounds = 500;
        try (var executor = Executors.newFixedThreadPool(4)) {
          var start = new CyclicBarrier(5);
          var streams = List.<Callable<Integer>>of(
              () -> repeatMixed(rounds, "tcp-data-survivor-",
                  proof -> exchangeTcpData(survivor, proof)),
              () -> repeatMixed(rounds, "udp-data-survivor-",
                  proof -> exchangeUdp(survivorUdp, ports.udp(), survivorRoutingId, proof)),
              () -> repeatMixed(rounds, "ws-data-survivor-",
                  proof -> browser.exchange(proof, false)),
              () -> repeatMixed(rounds, "http-", ignored -> exchangeHttp(http, ports.http())));
          // Use an ordinary proof for the non-enrolled TCP survivor.
          var results = new ArrayList<Future<Integer>>();
          for (var stream : streams) {
            results.add(executor.submit(() -> {
              start.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
              return stream.call();
            }));
          }
          start.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
          first.shutdownOutput();
          assertPeerClosed(first);
          child.awaitTwoConnections();
          firstUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
          sendUdp(firstUdp, ports.udp(), firstRoutingId, "udp-data-retired-recovery");
          child.awaitLine("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
          assertThrows(SocketTimeoutException.class, () -> readUdp(firstUdp));

          try (var resumed = connect(ports.tcp());
               var resumedUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
            String rotated = resumePlayer(resumed, identity, token, 10);
            rejectRecoveryToken(ports.tcp(), identity, token, 10);
            int resumedRoutingId = authenticateUdp(resumed, resumedUdp, ports.udp(), identity);
            mutateRecoveredPlayer(resumed, 11);
            exchangeUdp(resumedUdp, ports.udp(), resumedRoutingId, "udp-data-after-recovery");

            // Valid token also supports replacing the still-active physical route.
            try (var replacement = connect(ports.tcp());
                 var replacementUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
              String next = resumePlayer(replacement, identity, rotated, 11);
              assertFalse(next.equals(token), "Token must not revert to its earlier value");
              assertPeerClosed(resumed);
              rejectRecoveryToken(ports.tcp(), identity, rotated, 11);
              int replacementRoutingId = authenticateUdp(replacement, replacementUdp,
                  ports.udp(), identity);
              resumedUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
              sendUdp(resumedUdp, ports.udp(), replacementRoutingId, "udp-data-stale-active-peer");
              assertThrows(SocketTimeoutException.class, () -> readUdp(resumedUdp));
              exchangeUdp(replacementUdp, ports.udp(), replacementRoutingId, "udp-data-new-recovery");
              mutateRecoveredPlayer(replacement, 12);
              replacement.shutdownOutput();
              assertPeerClosed(replacement);
            }
          }
          for (var result : results) {
            assertEquals(rounds, result.get(LONGEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
          }
        }
        exchangeTcpData(survivor, "tcp-data-after-retained-recovery");
        exchangeUdp(survivorUdp, ports.udp(), survivorRoutingId, "udp-data-after-retained-recovery");
        browser.exchange("ws-data-after-retained-recovery", false);
        exchangeHttp(http, ports.http());
        survivor.shutdownOutput();
        assertPeerClosed(survivor);
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertClosed(ports.http());
    assertUdpReleased(ports.udp());
  }

  /**
   * Tests recovery switches between web socket and second TCP listener without losing logical state.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void recoverySwitchesBetweenWebSocketAndSecondTcpWithoutLosingLogicalState()
      throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:8";
    Path xml = writeConfiguration(ports, 0);
    Files.writeString(xml, Files.readString(xml).replace("depends-on=\"game\"", "depends-on=\"game,web\""));
    try (var child = launch(ports, xml, "--transport.motion.property.reader-workers=1",
        "--profile=default,recovery-fixture", "--service.rest.enabled=true", "--service.rest.port=" + ports.http(),
        "--transport.game.property.max-connections=8")) {
      child.awaitLine(READY + selection);
      try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
           var survivor = connect(ports.tcp());
           var survivorUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var observer = new MixedWebPeer(http, ports.websocket());
           var first = new MixedWebPeer(http, ports.websocket(), false);
           var firstUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        int survivorRoutingId = admitMixedPeer(survivor, survivorUdp, ports.udp(), "nio-tcp");
        String identity = "ws-auth-recovery-" + UUID.randomUUID();
        var admission = first.exchangeMap(DataUtility.newMsgMap().putString("proof", identity));
        assertEquals(identity, admission.getString("proof"));
        assertEquals("websocket", admission.getString("route"));
        String logical = admission.getString("logical");
        String firstPhysical = admission.getString("physical");
        String token = admission.getString("token");
        assertTrue(logical != null && !logical.isBlank(), "Missing logical marker");
        assertTrue(firstPhysical != null && !firstPhysical.isBlank(), "Missing physical owner");
        assertTrue(token != null && !token.isBlank(), "Missing recovery token");
        assertEquals(ports.udp(), admission.getInteger("datagramPort"));
        sendUdp(firstUdp, ports.udp(), -1, identity);
        var firstAssociation = first.readMap();
        assertEquals("SUCCESS", firstAssociation.getString("result"));
        int firstRoutingId = firstAssociation.getInteger("routing");
        exchangeUdp(firstUdp, ports.udp(), firstRoutingId, "udp-data-before-message-recovery");
        mutateRecoveredWebPlayer(first, 1);

        // A valid browser token can replace its still-connected WebSocket with the second TCP listener.
        try (var tcp = connect(ports.tcp());
             var oldUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
          sendRecovery(tcp, identity, token, 1);
          var snapshot = readTcpMap(tcp);
          String rotated = assertCrossTcpSnapshot(snapshot, identity, logical, firstPhysical,
              token, 1);
          String tcpPhysical = snapshot.getString("physical");
          first.awaitPeerClosed();
          rejectWebRecoveryToken(http, ports.websocket(), identity, token, 1);
          firstUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
          sendUdp(firstUdp, ports.udp(), firstRoutingId, "udp-data-stale-message-recovery");
          assertThrows(SocketTimeoutException.class, () -> readUdp(firstUdp));
          int oldRoutingId = authenticateUdp(tcp, oldUdp, ports.udp(), identity);
          assertNotEquals(firstRoutingId, oldRoutingId);
          exchangeUdp(oldUdp, ports.udp(), oldRoutingId, "udp-data-from-web-recovery");
          mutateRecoveredPlayer(tcp, 2);
          exchangeHttp(http, ports.http());

          // The same logical marker and application state survive the reverse codec change.
          try (var nextWeb = new MixedWebPeer(http, ports.websocket(), false)) {
            var webSnapshot = nextWeb.exchangeMap(webCredentials(identity, rotated, 2));
            String webToken = assertCrossWebSnapshot(webSnapshot, identity, logical, tcpPhysical,
                rotated, 2);
            String nextWebPhysical = webSnapshot.getString("physical");
            assertPeerClosed(tcp);
            rejectRecoveryToken(ports.tcp(), identity, rotated, 2);
            oldUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
            sendUdp(oldUdp, ports.udp(), oldRoutingId, "udp-data-retired-cross-format");
            child.awaitLine("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
            assertThrows(SocketTimeoutException.class, () -> readUdp(oldUdp));

            // A replacement Message owner needs a fresh authenticated association.
            sendUdp(oldUdp, ports.udp(), -1, identity);
            var freshUdp = nextWeb.readMap();
            assertEquals("SUCCESS", freshUdp.getString("result"));
            int webRoutingId = freshUdp.getInteger("routing");
            assertNotEquals(oldRoutingId, webRoutingId);
            assertNotEquals(firstRoutingId, webRoutingId);
            exchangeUdp(oldUdp, ports.udp(), webRoutingId, "udp-data-after-message-recovery");
            mutateRecoveredWebPlayer(nextWeb, 3);

            // Now detach the physical browser connection, then recover to a fresh TCP route.
            nextWeb.disconnect();
            child.awaitTwoConnections();
            try (var finalTcp = connect(ports.tcp());
                 var finalUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
              sendRecovery(finalTcp, identity, webToken, 3);
              var finalSnapshot = readTcpMap(finalTcp);
              String finalToken = assertCrossTcpSnapshot(finalSnapshot, identity, logical,
                  nextWebPhysical, webToken, 3);
              assertFalse(finalToken.equals(token) || finalToken.equals(rotated),
                  "Recovery must not reuse a consumed token");
              rejectWebRecoveryToken(http, ports.websocket(), identity, webToken, 3);
              int finalRoutingId = authenticateUdp(finalTcp, finalUdp, ports.udp(), identity);
              assertNotEquals(webRoutingId, finalRoutingId);
              sendUdp(oldUdp, ports.udp(), finalRoutingId, "udp-data-stale-cross-format-peer");
              assertThrows(SocketTimeoutException.class, () -> readUdp(oldUdp));
              exchangeUdp(finalUdp, ports.udp(), finalRoutingId, "udp-data-final-cross-format");
              mutateRecoveredPlayer(finalTcp, 4);
              runMixedWave(survivor, survivorUdp, survivorRoutingId, finalTcp, finalUdp,
                  finalRoutingId, observer, ports.udp(), "cross-format", 500, http, ports.http());
              mutateRecoveredPlayer(finalTcp, 5);
              finalTcp.shutdownOutput();
              assertPeerClosed(finalTcp);
            }
          }
        }
        survivor.shutdownOutput();
        assertPeerClosed(survivor);
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertClosed(ports.http());
    assertUdpReleased(ports.udp());
  }

  /**
   * Verifies connection recovery in both directions between the named stream and message providers.
   *
   * @throws Exception if a connection, ownership fence or recovered application state fails
   */
  @Test
  void namedMessageProviderRecoversAcrossStreamAndMessage() throws Exception {
    var ports = Ports.allocate();
    Path xml = Files.writeString(directory.resolve("named-message-recovery.xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default,recovery-fixture</Property></Properties>
          <Network>
            <Transports>
              <Transport name="game" provider="nio-tcp" port="8032"/>
              <Transport name="browser" provider="netty-websocket" port="8033"/>
            </Transports>
          </Network>
        </Server>
        """);
    try (var child = launch(ports, xml, true, "--profile=default,recovery-fixture",
        "--transport.game.port=" + ports.tcp(), "--transport.browser.port=" + ports.websocket())) {
      child.awaitAutomaticStreamCapacity();
      try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
           var first = new MixedWebPeer(http, ports.websocket(), false)) {
        String identity = "ws-auth-recovery-" + UUID.randomUUID();
        var admission = first.exchangeMap(DataUtility.newMsgMap().putString("proof", identity));
        assertEquals("netty-websocket", admission.getString("messageProvider"));
        String logical = admission.getString("logical");
        String firstPhysical = admission.getString("physical");
        String token = admission.getString("token");
        assertNotNull(logical);
        assertNotNull(token);
        mutateRecoveredWebPlayer(first, 1);
        try (var tcp = connect(ports.tcp())) {
          sendRecovery(tcp, identity, token, 1);
          var snapshot = readTcpMap(tcp);
          String rotated = assertCrossTcpSnapshot(snapshot, identity, logical, firstPhysical, token, 1);
          first.awaitPeerClosed();
          mutateRecoveredPlayer(tcp, 2);
          try (var next = new MixedWebPeer(http, ports.websocket(), false)) {
            var nextSnapshot = next.exchangeMap(webCredentials(identity, rotated, 2));
            assertCrossWebSnapshot(nextSnapshot, identity, logical, snapshot.getString("physical"), rotated, 2);
            assertPeerClosed(tcp);
            rejectWebRecoveryToken(http, ports.websocket(), identity, rotated, 2);
            mutateRecoveredWebPlayer(next, 3);
            next.disconnect();
          }
        }
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
  }

  /**
   * Tests same recovery token cannot win both tcp and web socket admission.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void sameRecoveryTokenCannotWinBothTcpAndWebSocketAdmission() throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:8";
    try (var child = launch(ports, null, "--transport.motion.property.reader-workers=1",
        "--profile=default,recovery-fixture", "--transport.game.property.max-connections=8")) {
      child.awaitLine(READY + selection);
      try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
           var first = new MixedWebPeer(http, ports.websocket(), false);
           var candidateTcp = connect(ports.tcp());
           var candidateWeb = new MixedWebPeer(http, ports.websocket(), false);
           var udp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        String identity = "ws-auth-recovery-" + UUID.randomUUID();
        var admission = first.exchangeMap(DataUtility.newMsgMap().putString("proof", identity));
        assertEquals(identity, admission.getString("proof"));
        String logical = admission.getString("logical");
        String physical = admission.getString("physical");
        String token = admission.getString("token");
        assertTrue(logical != null && !logical.isBlank());
        assertTrue(physical != null && !physical.isBlank());
        assertTrue(token != null && !token.isBlank());
        mutateRecoveredWebPlayer(first, 1);

        // Submit both handshakes from separate client threads using the same single-use token.
        var start = new CyclicBarrier(3);
        try (var executor = Executors.newFixedThreadPool(2)) {
          var tcp = executor.submit(() -> {
            start.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
            sendRecovery(candidateTcp, identity, token, 1);
            try {
              return readTcpMap(candidateTcp);
            } catch (EOFException | SocketException rejected) {
              return null;
            }
          });
          var web = executor.submit(() -> {
            start.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
            candidateWeb.sendMap(webCredentials(identity, token, 1));
            return candidateWeb.readMapOrPeerClose();
          });
          start.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
          var tcpResult = tcp.get(INTERMEDIATE_1_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
          var webResult = web.get(INTERMEDIATE_1_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
          assertTrue((tcpResult == null) != (webResult == null),
              "Exactly one transport must claim the token");
          first.awaitPeerClosed();
          if (tcpResult != null) {
            assertCrossTcpSnapshot(tcpResult, identity, logical, physical, token, 1);
            int routingId = authenticateUdp(candidateTcp, udp, ports.udp(), identity);
            exchangeUdp(udp, ports.udp(), routingId, "udp-data-race-winner");
            mutateRecoveredPlayer(candidateTcp, 2);
            candidateTcp.shutdownOutput();
            assertPeerClosed(candidateTcp);
          } else {
            assertCrossWebSnapshot(webResult, identity, logical, physical, token, 1);
            mutateRecoveredWebPlayer(candidateWeb, 2);
          }
        }
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
  }

  private static MsgPackMap webCredentials(String identity, String token, int cursor) {
    var request = DataUtility.newMsgMap().putString("proof", "recover-resume")
        .putString("identity", identity).putString("token", token);
    request.putInteger("cursor", cursor);
    return request;
  }

  private static String assertCrossTcpSnapshot(ZeroMap snapshot, String identity,
      String logical, String oldPhysical, String token, int score) {
    assertEquals("recover-resumed", snapshot.getString("proof"));
    assertEquals(identity, snapshot.getString("identity"));
    assertEquals(logical, snapshot.getString("logical"));
    assertNotEquals(oldPhysical, snapshot.getString("physical"));
    assertTrue(snapshot.getString("physical") != null && !snapshot.getString("physical").isBlank());
    assertEquals(score, snapshot.getInteger("score"));
    assertEquals(score, snapshot.getInteger("cursor"));
    String rotated = snapshot.getString("token");
    assertTrue(rotated != null && !rotated.isBlank() && !rotated.equals(token),
        "Recovery token must be rotated");
    return rotated;
  }

  private static String assertCrossWebSnapshot(MsgPackMap snapshot, String identity,
      String logical, String oldPhysical, String token, int score) {
    assertEquals("recover-resumed", snapshot.getString("proof"));
    assertEquals(identity, snapshot.getString("identity"));
    assertEquals(logical, snapshot.getString("logical"));
    assertNotEquals(oldPhysical, snapshot.getString("physical"));
    assertTrue(snapshot.getString("physical") != null && !snapshot.getString("physical").isBlank());
    assertEquals(score, snapshot.getInteger("score"));
    assertEquals(score, snapshot.getInteger("cursor"));
    String rotated = snapshot.getString("token");
    assertTrue(rotated != null && !rotated.isBlank() && !rotated.equals(token),
        "Recovery token must be rotated");
    return rotated;
  }

  private static void mutateRecoveredWebPlayer(MixedWebPeer web, int score) throws Exception {
    String proof = "ws-data-recovery-" + score;
    var reply = web.exchangeMap(DataUtility.newMsgMap().putString("proof", proof));
    assertEquals(proof, reply.getString("proof"));
    assertEquals(score, reply.getInteger("score"));
    assertEquals(score, reply.getInteger("cursor"));
  }

  private static void rejectWebRecoveryToken(HttpClient client, int port, String identity,
      String token, int cursor) throws Exception {
    try (var stale = new MixedWebPeer(client, port, false)) {
      stale.sendMap(webCredentials(identity, token, cursor));
      stale.awaitPeerClosed();
      assertTrue(stale.replies.isEmpty(), "Rejected token must not receive a login or snapshot");
    }
  }

  private static void mutateRecoveredPlayer(Socket tcp, int score) throws IOException {
    String proof = "tcp-data-recovery-" + score;
    tcp.getOutputStream().write(encode(DataUtility.newZeroMap().putString("proof", proof), true));
    var reply = readTcpMap(tcp);
    assertEquals(proof, reply.getString("proof"));
    assertEquals(score, reply.getInteger("score"));
    assertEquals(score, reply.getInteger("cursor"));
  }

  private static void sendRecovery(Socket tcp, String identity, String token, int cursor)
      throws IOException {
    var credentials = DataUtility.newZeroMap().putString("proof", "recover-resume")
        .putString("identity", identity).putString("token", token).putInteger("cursor", cursor);
    tcp.getOutputStream().write(encode(credentials, true));
  }

  private static String resumePlayer(Socket tcp, String identity, String token, int score)
      throws IOException {
    sendRecovery(tcp, identity, token, score);
    var snapshot = readTcpMap(tcp);
    assertEquals("recover-resumed", snapshot.getString("proof"));
    assertEquals(identity, snapshot.getString("identity"));
    assertEquals(score, snapshot.getInteger("score"));
    assertEquals(score, snapshot.getInteger("cursor"));
    String rotated = snapshot.getString("token");
    assertTrue(rotated != null && !rotated.isBlank() && !rotated.equals(token),
        "Recovery token must be rotated");
    return rotated;
  }

  private static void rejectRecoveryToken(int port, String identity, String token, int cursor)
      throws IOException {
    try (var stale = connect(port)) {
      sendRecovery(stale, identity, token, cursor);
      assertPeerClosed(stale);
    }
  }

  private void verifyMixedTransportWorkload(boolean replacement, boolean privateHttp, int rounds)
      throws Exception {
    var ports = Ports.allocate();
    String selection = "named-stream:nio-tcp:" + (replacement ? 3 : 2048);
    String reader = "--transport.motion.property.reader-workers=" + (replacement ? 1 : 2);
    String route = "nio-tcp";

    var options = new ArrayList<>(List.of(reader,
        "--transport.game.property.max-connections=" + (replacement ? 3 : 2048)));
    if (privateHttp) {
      options.add("--service.rest.enabled=true");
      options.add("--service.rest.port=" + ports.http());
    }
    try (var child = launch(ports, null, options.toArray(String[]::new))) {
      child.awaitLine(READY + selection);
      child.awaitLine("CONFIGURED_TRANSPORT_HTTP=" + (privateHttp ? "enabled" : "disabled"));
      try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
           var survivor = connect(ports.tcp());
           var survivorUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var departing = connect(ports.tcp());
           var departingUdp = new DatagramSocket(0, InetAddress.getByName(HOST));
           var browser = new MixedWebPeer(http, ports.websocket())) {
        if (privateHttp) {
          exchangeHttp(http, ports.http());
        }
        int survivorRoutingId = admitMixedPeer(survivor, survivorUdp, ports.udp(), route);
        int departingRoutingId = admitMixedPeer(departing, departingUdp, ports.udp(), route);
        assertNotEquals(survivorRoutingId, departingRoutingId);

        runMixedWave(survivor, survivorUdp, survivorRoutingId, departing, departingUdp,
            departingRoutingId, browser, ports.udp(), "before", rounds,
            privateHttp ? http : null, ports.http());

        // Explicit TCP EOF retires the authenticated UDP mapping while the other routes stay up.
        departing.shutdownOutput();
        assertPeerClosed(departing);
        child.awaitTwoConnections();
        departingUdp.setSoTimeout(INTERMEDIATE_1_SOCKET_READ_TIMEOUT_MILLISECONDS);
        sendUdp(departingUdp, ports.udp(), departingRoutingId, "udp-data-retired-mixed");
        child.awaitLine("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
        assertThrows(SocketTimeoutException.class, () -> readUdp(departingUdp));

        // Surviving peers can still exchange both formats before a new admission.
        exchangeTcpData(survivor, "tcp-data-survivor");
        exchangeUdp(survivorUdp, ports.udp(), survivorRoutingId, "udp-data-survivor");
        browser.exchange("ws-data-survivor", false);
        if (privateHttp) {
          exchangeHttp(http, ports.http());
        }

        try (var joined = connect(ports.tcp());
             var joinedUdp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
          int joinedRoutingId = admitMixedPeer(joined, joinedUdp, ports.udp(), route);
          assertNotEquals(survivorRoutingId, joinedRoutingId);
          if (replacement) {
            // The retired physical UDP peer cannot take over a new authenticated route.
            sendUdp(departingUdp, ports.udp(), joinedRoutingId, "udp-data-old-peer");
            assertThrows(SocketTimeoutException.class, () -> readUdp(departingUdp));
            exchangeUdp(joinedUdp, ports.udp(), joinedRoutingId, "udp-data-new-peer");
          }
          runMixedWave(survivor, survivorUdp, survivorRoutingId, joined, joinedUdp,
              joinedRoutingId, browser, ports.udp(), "after", rounds,
              privateHttp ? http : null, ports.http());
          joined.shutdownOutput();
          assertPeerClosed(joined);
        }
        survivor.shutdownOutput();
        assertPeerClosed(survivor);
      }
      child.drain();
      child.stop();
    }
    assertClosed(ports.tcp());
    assertClosed(ports.websocket());
    assertUdpReleased(ports.udp());
    if (privateHttp) {
      assertClosed(ports.http());
    }
  }

  private static void exchangeHttp(HttpClient client, int port) throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://" + HOST + ":" + port + "/ping"))
        .version(HttpClient.Version.HTTP_1_1).timeout(Duration.ofSeconds(8)).GET().build();
    var response = client.send(request, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, response.statusCode());
    assertTrue(response.headers().firstValue("Content-Type").orElse("")
        .startsWith("application/json"));
    var json = JSON.readTree(response.body());
    assertEquals("success", json.path("status").asText());
    assertEquals("PING PONG", json.path("data").path("message").asText());
  }

  private static int admitMixedPeer(Socket tcp, DatagramSocket udp, int port, String route)
      throws IOException {
    String identity = "udp-auth-" + UUID.randomUUID();
    exchangeTcp(tcp, identity, route);
    return authenticateUdp(tcp, udp, port, identity);
  }

  private static void exchangeTcpData(Socket tcp, String proof) throws IOException {
    tcp.getOutputStream().write(encode(DataUtility.newZeroMap().putString("proof", proof), true));
    assertEquals(proof, readTcpMap(tcp).getString("proof"));
  }

  private static void runMixedWave(Socket first, DatagramSocket firstUdp, int firstRoutingId,
      Socket second, DatagramSocket secondUdp, int secondRoutingId, MixedWebPeer browser,
      int udpPort, String label, int rounds, HttpClient http, int httpPort) throws Exception {
    // Five game streams and optional HTTP, one outstanding request each. A distinct proof on every
    // request detects a missing, duplicate, reordered or misdirected response.
    List<Callable<Integer>> streams = new ArrayList<>(List.of(
        () -> repeatMixed(rounds, "tcp-data-" + label + "-first-", proof -> exchangeTcpData(first, proof)),
        () -> repeatMixed(rounds, "udp-data-" + label + "-first-",
            proof -> exchangeUdp(firstUdp, udpPort, firstRoutingId, proof)),
        () -> repeatMixed(rounds, "tcp-data-" + label + "-second-", proof -> exchangeTcpData(second, proof)),
        () -> repeatMixed(rounds, "udp-data-" + label + "-second-",
            proof -> exchangeUdp(secondUdp, udpPort, secondRoutingId, proof)),
        () -> repeatMixed(rounds, "ws-data-" + label + "-", proof -> browser.exchange(proof, false))));
    if (http != null) {
      streams.add(() -> repeatMixed(rounds, "http-", ignored -> exchangeHttp(http, httpPort)));
    }
    var start = new CyclicBarrier(streams.size());
    var synchronizedStreams = new ArrayList<Callable<Integer>>();
    for (var stream : streams) {
      synchronizedStreams.add(() -> {
        start.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS);
        return stream.call();
      });
    }
    try (var executor = Executors.newFixedThreadPool(streams.size())) {
      var results = executor.invokeAll(synchronizedStreams, 45, TimeUnit.SECONDS);
      for (var result : results) {
        assertFalse(result.isCancelled(), "Mixed stream missed its deadline: " + label);
        assertEquals(rounds, result.get());
      }
    }
  }

  /**
   * Test proof exchange used by {@code ConfiguredTransportLauncherTest}, with {@code exchange} operations.
   */
  @FunctionalInterface
  private interface ProofExchange {
    void exchange(String proof) throws Exception;
  }

  private static int repeatMixed(int rounds, String prefix, ProofExchange exchange) throws Exception {
    for (int index = 0; index < rounds; index++) {
      exchange.exchange(prefix + index);
      Thread.sleep(SHORT_RETRY_PAUSE_MILLISECONDS);
    }
    return rounds;
  }

  /**
   * Test mixed web peer used by {@code ConfiguredTransportLauncherTest}, with {@code exchange}, {@code exchangeMap},
   * {@code sendMap} operations.
   */
  private static final class MixedWebPeer implements AutoCloseable, WebSocket.Listener {
    private final ArrayBlockingQueue<byte[]> replies;
    private final ByteArrayOutputStream fragments;
    private final AtomicReference<Throwable> failure;
    private final CompletableFuture<Void> peerClosed;
    private final WebSocket web;

    private MixedWebPeer(HttpClient client, int port) throws Exception {
      this(client, port, true);
    }

    private MixedWebPeer(HttpClient client, int port, boolean admit) throws Exception {
      this(client, URI.create("ws://" + HOST + ":" + port + "/ws"), admit);
    }

    private MixedWebPeer(HttpClient client, URI uri, boolean admit) throws Exception {
      this.replies = new ArrayBlockingQueue<>(1);
      this.fragments = new ByteArrayOutputStream();
      this.failure = new AtomicReference<>();
      this.peerClosed = new CompletableFuture<>();
      web = client.newWebSocketBuilder()
          .buildAsync(uri, this)
          .get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      try {
        if (admit) {
          exchange("ws-auth-" + UUID.randomUUID(), true);
        }
      } catch (Exception | AssertionError admissionFailure) {
        web.abort();
        throw admissionFailure;
      }
    }

    private void exchange(String proof, boolean admission) throws Exception {
      var map = exchangeMap(DataUtility.newMsgMap().putString("proof", proof));
      assertEquals(proof, map.getString("proof"));
      if (admission) {
        assertEquals("websocket", map.getString("route"));
      }
    }

    private MsgPackMap exchangeMap(MsgPackMap request) throws Exception {
      sendMap(request);
      return readMap();
    }

    private void sendMap(MsgPackMap request) throws Exception {
      web.sendBinary(ByteBuffer.wrap(encode(request, false)), true).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
    }

    private MsgPackMap readMap() throws Exception {
      byte[] bytes = replies.poll(POLL_WAIT_SECONDS, TimeUnit.SECONDS);
      if (failure.get() != null) {
        throw new IOException("Mixed WebSocket failed", failure.get());
      }
      assertNotNull(bytes, "Missing mixed WebSocket response");
      return decodeWebMap(bytes);
    }

    private MsgPackMap readMapOrPeerClose() throws Exception {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
      while (System.nanoTime() - deadline < 0) {
        byte[] bytes = replies.poll(POLL_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS);
        if (bytes != null) {
          return decodeWebMap(bytes);
        }
        if (peerClosed.isDone()) {
          bytes = replies.poll();
          return bytes == null ? null : decodeWebMap(bytes);
        }
      }
      throw new TimeoutException("No recovery response or remote close");
    }

    private static MsgPackMap decodeWebMap(byte[] bytes) {
      assertFalse(CodecUtility.decodeFirstHeaderByte(bytes[0]).hasLengthPrefixed());
      return (MsgPackMap) new BinaryPacketDecoder().decode(bytes);
    }

    private void awaitPeerClosed() throws Exception {
      peerClosed.get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void onOpen(WebSocket socket) {
      socket.request(1);
    }

    @Override
    public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer bytes, boolean last) {
      byte[] part = new byte[bytes.remaining()];
      bytes.get(part);
      fragments.writeBytes(part);
      if (last) {
        if (!replies.offer(fragments.toByteArray())) {
          failure.compareAndSet(null, new IOException("Unsolicited mixed WebSocket reply"));
        }
        fragments.reset();
      }
      socket.request(1);
      return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable cause) {
      failure.compareAndSet(null, cause);
      peerClosed.complete(null);
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
      failure.compareAndSet(null, new IOException("Mixed WebSocket closed: " + code));
      peerClosed.complete(null);
      return null;
    }

    private void disconnect() {
      web.abort();
    }

    @Override
    public void close() {
      disconnect();
    }
  }

  private static void verifyAuthenticatedUdpThroughSelectedTcp(Child child, Ports ports,
      String route, String label) throws Exception {
    String identity = "udp-auth-" + UUID.randomUUID();
    try (var tcp = connect(ports.tcp());
         var udp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
      exchangeTcp(tcp, identity, route);
      int routingId = authenticateUdp(tcp, udp, ports.udp(), identity);
      exchangeUdp(udp, ports.udp(), routingId, "udp-data-" + label);
      tcp.getOutputStream().write(encode(
          DataUtility.newZeroMap().putString("proof", "tcp-data-" + label), true));
      assertEquals("tcp-data-" + label, readTcpMap(tcp).getString("proof"));
      tcp.shutdownOutput();
      assertPeerClosed(tcp);
      child.drain();
      sendUdp(udp, ports.udp(), routingId, "udp-data-retired-" + label);
      child.awaitLine("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
      child.stop();
    }
  }

  private static void assertUdpReleased(int port) throws IOException {
    try (var channel = LocalDatagramDelivery.bindExclusive(port)) {
      assertEquals(new InetSocketAddress(HOST, port), channel.getLocalAddress());
    }
  }

  private static int authenticateUdp(Socket tcp, DatagramSocket udp, int port, String identity)
      throws IOException {
    sendUdp(udp, port, -1, identity);
    var result = readTcpMap(tcp);
    assertEquals("SUCCESS", result.getString("result"));
    int routingId = result.getInteger("routing");
    assertTrue(routingId >= 0);
    return routingId;
  }

  private static void exchangeUdp(DatagramSocket udp, int port, int routingId, String proof)
      throws IOException {
    udp.setSoTimeout(IO_TIMEOUT);
    sendUdp(udp, port, routingId, proof);
    assertEquals(proof, readUdp(udp).getString("proof"));
  }

  private static void sendUdp(DatagramSocket udp, int port, int routingId, String proof)
      throws IOException {
    var request = DataUtility.newZeroMap().putInteger("u", routingId);
    request.putZeroMap("d", DataUtility.newZeroMap().putString("proof", proof));
    byte[] bytes = encode(request, false);
    udp.send(new DatagramPacket(bytes, bytes.length, new InetSocketAddress(HOST, port)));
  }

  private static ZeroMap readUdp(DatagramSocket udp) throws IOException {
    var packet = new DatagramPacket(new byte[4096], 4096);
    udp.receive(packet);
    byte[] bytes = Arrays.copyOf(packet.getData(), packet.getLength());
    assertFalse(CodecUtility.decodeFirstHeaderByte(bytes[0]).hasLengthPrefixed());
    return (ZeroMap) new BinaryPacketDecoder().decode(bytes);
  }

  /**
   * Authenticates a unique Stream Player rather than only establishing its physical ReliableConnection.
   * The fixture's existing udp-auth prefix means login even without a Datagram listener.
   * @param socket connected reliable peer
   * @param label unique fixture label
   * @param provider expected actual provider ID
   * @param datagramPort expected advertised companion port, or minus one
   * @return the authenticated fixture identity
   * @throws IOException if the handshake fails
   */
  private static String loginStreamPlayer(Socket socket, String label, String provider,
      int datagramPort) throws IOException {
    String identity = "udp-auth-" + label + "-" + UUID.randomUUID();
    socket.getOutputStream().write(encode(DataUtility.newZeroMap().putString("proof", identity), true));
    var reply = readTcpMap(socket);
    assertEquals(identity, reply.getString("proof"));
    assertEquals(provider, reply.getString("route"));
    assertEquals(datagramPort, reply.getInteger("datagramPort"));
    return identity;
  }

  private static void exchangeTcp(Socket socket, String proof, String route) throws IOException {
    socket.getOutputStream().write(encode(DataUtility.newZeroMap().putString("proof", proof), true));
    var reply = readTcpMap(socket);
    assertEquals(proof, reply.getString("proof"));
    assertEquals(route, reply.getString("route"));
  }

  private static ZeroMap readTcpMap(Socket socket) throws IOException {
    var input = new DataInputStream(socket.getInputStream());
    var header = CodecUtility.decodeFirstHeaderByte(input.readByte());
    assertTrue(header.hasLengthPrefixed());
    assertFalse(header.isBigSized());
    int size = input.readUnsignedShort();
    assertTrue(size > 0 && size < 4096);
    byte[] bytes = input.readNBytes(size);
    assertEquals(size, bytes.length);
    return (ZeroMap) new BinaryPacketDecoder().decode(header, bytes);
  }

  private static void exchangeWebSocket(int port, String proof) throws Exception {
    exchangeWebSocket(port, proof, false);
  }

  private static void exchangeWebSocket(int port, String proof, boolean fragmented) throws Exception {
    var replies = new AtomicInteger();
    var reply = new CompletableFuture<byte[]>();
    var closeCode = new CompletableFuture<Integer>();
    var pong = new CompletableFuture<byte[]>();
    var fragments = new ByteArrayOutputStream();
    var listener = new WebSocket.Listener() {
      @Override
      public void onOpen(WebSocket socket) {
        socket.request(1);
      }

      @Override
      public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer bytes, boolean last) {
        byte[] part = new byte[bytes.remaining()];
        bytes.get(part);
        fragments.writeBytes(part);
        if (last) {
          replies.incrementAndGet();
          reply.complete(fragments.toByteArray());
          fragments.reset();
        }
        socket.request(1);
        return null;
      }

      @Override
      public CompletionStage<?> onPong(WebSocket socket, ByteBuffer bytes) {
        byte[] part = new byte[bytes.remaining()];
        bytes.get(part);
        pong.complete(part);
        socket.request(1);
        return null;
      }

      @Override
      public void onError(WebSocket socket, Throwable cause) {
        reply.completeExceptionally(cause);
        closeCode.completeExceptionally(cause);
      }

      @Override
      public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
        closeCode.complete(code);
        reply.completeExceptionally(new IOException("WebSocket closed before reply: " + code));
        return null;
      }
    };
    try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()) {
      var web = client.newWebSocketBuilder()
          .buildAsync(URI.create("ws://" + HOST + ":" + port + "/ws"), listener)
          .get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      try {
        byte[] request = encode(DataUtility.newMsgMap().putString("proof", proof), false);
        if (fragmented) {
          int split = request.length / 2;
          web.sendBinary(ByteBuffer.wrap(request, 0, split), false).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
          byte[] ping = {17, 29};
          web.sendPing(ByteBuffer.wrap(ping)).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
          assertEquals(ByteBuffer.wrap(ping), ByteBuffer.wrap(pong.get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS)));
          assertThrows(TimeoutException.class, () -> reply.get(FUTURE_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS));
          web.sendBinary(ByteBuffer.wrap(request, split, request.length - split), true)
              .get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        } else {
          web.sendBinary(ByteBuffer.wrap(request), true).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        }
        byte[] bytes = reply.get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertFalse(CodecUtility.decodeFirstHeaderByte(bytes[0]).hasLengthPrefixed());
        var data = (MsgPackMap) new BinaryPacketDecoder().decode(bytes);
        assertEquals(proof, data.getString("proof"));
        assertEquals("websocket", data.getString("route"));
        assertEquals("netty-websocket", data.getString("messageProvider"));
        // Both normal and raw fixture configuration must use the same provider.
        if (fragmented) {
          web.sendBinary(ByteBuffer.allocate(0), true).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
          assertEquals(1002, closeCode.get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
        }
        assertEquals(1, replies.get());
      } finally {
        web.abort();
      }
    }
  }

  /** A rejected frame closes the physical socket without a binary application response. */
  private static void verifyRejectedWebSocketPayload(int port, boolean text, int expectedCode) throws Exception {
    var close = new CompletableFuture<Integer>();
    var replies = new AtomicInteger();
    var listener = new WebSocket.Listener() {
      @Override
      public void onOpen(WebSocket socket) {
        socket.request(1);
      }

      @Override
      public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer bytes, boolean last) {
        replies.incrementAndGet();
        socket.request(1);
        return null;
      }

      @Override
      public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
        close.complete(code);
        return null;
      }

      @Override
      public void onError(WebSocket socket, Throwable cause) {
        close.completeExceptionally(cause);
      }
    };
    try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()) {
      var web = client.newWebSocketBuilder()
          .buildAsync(URI.create("ws://" + HOST + ":" + port + "/ws"), listener)
          .get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
      try {
        if (text) {
          web.sendText("invalid packet", true).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        } else {
          web.sendBinary(ByteBuffer.allocate(0), true).get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        }
        assertEquals(expectedCode, close.get(SHORTEST_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(0, replies.get());
      } finally {
        web.abort();
      }
    }
  }

  private static void verifyUnknownUdpRejected(Child child, int port) throws Exception {
    var request = DataUtility.newZeroMap().putInteger("u", -1);
    request.putZeroMap("d", DataUtility.newZeroMap().putString("proof", "udp-probe"));
    byte[] bytes = encode(request, false);
    try (var udp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
      udp.send(new DatagramPacket(bytes, bytes.length, new InetSocketAddress(HOST, port)));
      child.awaitLine("CONFIGURED_TRANSPORT_UDP_REJECTED_UNKNOWN");
    }
  }

  private static byte[] encode(DataCollection value, boolean lengthPrefixed) {
    var packet = new Packet();
    packet.hasLengthPrefixed(lengthPrefixed);
    packet.setDataType(value.getType());
    packet.setData(value.toBinaries());
    return new BinaryPacketEncoder().encode(packet).getData();
  }

  /**
   * Selects a source port different from the destination before attempting any connection.
   * A loopback socket can otherwise connect to itself when an ephemeral source port equals
   * a closed listener port. Only source selection is repeated; connection failures are not retried.
   *
   * @param destinationPort the listener port under test
   * @return the bound, unconnected socket owned by the caller
   * @throws IOException if a distinct source port cannot be selected
   */
  private static Socket bindDistinctSource(int destinationPort) throws IOException {
    for (int attempt = 0; attempt < PORT_SELECTION_ATTEMPTS; attempt++) {
      var socket = new Socket();
      boolean selected = false;
      try {
        socket.bind(new InetSocketAddress(HOST, 0));
        selected = socket.getLocalPort() != destinationPort;
        if (selected) {
          return socket;
        }
      } finally {
        if (!selected) {
          socket.close();
        }
      }
    }
    throw new IOException("Could not select a distinct loopback source port for " + destinationPort);
  }

  private static Socket connect(int port) throws IOException {
    var socket = bindDistinctSource(port);
    try {
      socket.setSoTimeout(IO_TIMEOUT);
      socket.connect(new InetSocketAddress(HOST, port), IO_TIMEOUT);
      return socket;
    } catch (IOException failure) {
      socket.close();
      throw failure;
    }
  }

  private static void assertPeerClosed(Socket socket) throws IOException {
    try {
      assertEquals(-1, socket.getInputStream().read());
    } catch (SocketException reset) {
      // Reset is also a terminal TCP close; a timeout is not.
      assertNotNull(reset.getMessage());
    }
  }

  private static void assertClosed(int port) {
    assertThrows(ConnectException.class, () -> {
      try (var unexpected = connect(port)) {
        throw new AssertionError(
            "Listener is still accepting: " + unexpected.getRemoteSocketAddress()
                + " from " + unexpected.getLocalSocketAddress());
      }
    });
  }

  private static void verifyOccupiedListener(ServerSocket occupied) throws IOException {
    occupied.setSoTimeout(IO_TIMEOUT);
    try (var client = connect(occupied.getLocalPort()); var accepted = occupied.accept()) {
      accepted.setSoTimeout(IO_TIMEOUT);
      client.getOutputStream().write(42);
      assertEquals(42, accepted.getInputStream().read());
    }
  }

  private Path writeConfiguration(Ports ports, int secondCapacity) throws IOException {
    String second = secondCapacity == 0 ? "" : """
        <Transport name="second" provider="nio-tcp" port="%d">
          <Property name="max-connections">%d</Property>
        </Transport>
        """.formatted(ports.secondStream(), secondCapacity);
    return Files.writeString(Files.createTempFile(directory, "fixture-", ".xml"), """
        <Server schemaVersion="2">
          <Properties><Property name="profile">default</Property></Properties>
          <Network><Transports>
            <Transport name="game" provider="nio-tcp" port="%d"/>
            %s
            <Transport name="motion" provider="nio-udp" port="%d" depends-on="%s"/>
            <Transport name="web" provider="netty-websocket" port="%d"/>
          </Transports></Network>
          <Services><Service name="rest" provider="jetty-http" port="%d" enabled="false"/></Services>
        </Server>
        """.formatted(ports.tcp(), second, ports.udp(), secondCapacity == 0 ? "game" : "game,second",
            ports.websocket(), ports.http()));
  }

  /** Real WSS startup fails closed with a missing key, then rebinds and exchanges a trusted binary message. */
  @Test
  void messageTlsRequiresKeyAndRebindsWithTrustedCertificate() throws Exception {
    var ports = Ports.allocate();
    var keyFile = directory.resolve("localhost-fixture.jks");
    try (var key = getClass().getResourceAsStream("/websocket/localhost-test.jks")) {
      assertNotNull(key);
      Files.copy(key, keyFile);
    }
    var xml = writeConfiguration(ports, 0);
    try (var invalid = launchWithVmOptions(ports, xml, true, List.of(),
        List.of("-Dkeystore.file.path=" + directory.resolve("missing-fixture.jks")),
        "--transport.web.property.ssl= true ")) {
      invalid.expectFailure("Unable to initialize WebSocket TLS");
    }
    assertClosed(ports.websocket());
    assertClosed(ports.tcp());
    var store = KeyStore.getInstance("JKS");
    try (var stream = Files.newInputStream(keyFile)) {
      store.load(stream, "changeit".toCharArray());
    }
    var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    trust.init(store);
    var context = SSLContext.getInstance("TLS");
    context.init(null, trust.getTrustManagers(), null);
    try (var child = launchWithVmOptions(ports, xml, true, List.of(),
             List.of("-Dkeystore.file.path=" + keyFile), "--transport.web.property.ssl= true ");
         var client = HttpClient.newBuilder().sslContext(context).build()) {
      child.awaitAutomaticStreamCapacity();
      try (var peer = new MixedWebPeer(client, URI.create("wss://localhost:" + ports.websocket() + "/ws"), true)) {
        peer.exchange("ws-data-trusted-tls", false);
      }
      child.drain();
      child.stop();
    }
  }

  private Child launch(Ports ports, Path xml, String... extras) throws Exception {
    return launch(ports, xml, false, extras);
  }

  private Child launch(Ports ports, Path xml, boolean verbose, String... extras) throws Exception {
    return launch(ports, xml, verbose, List.of(), extras);
  }

  private Child launch(Ports ports, Path xml, boolean verbose, List<Path> externalJars,
                       String... extras) throws Exception {
    return launchWithVmOptions(ports, xml, verbose, externalJars, List.of(), extras);
  }

  /**
   * Launches the isolated application fixture with explicit JVM-only options.
   *
   * @param ports reserved fixture ports
   * @param xml configuration XML
   * @param verbose whether to enable informational logs
   * @param externalJars independently compiled providers
   * @param vmOptions JVM arguments, before the application entry point
   * @param extras application arguments
   * @return owned child process
   * @throws Exception if launch preparation fails
   */
  private Child launchWithVmOptions(Ports ports, Path xml, boolean verbose,
                                     List<Path> externalJars, List<String> vmOptions,
                                     String... extras) throws Exception {
    Path runDirectory = Files.createTempDirectory(directory, "launcher-run-");
    Path classes = runDirectory.resolve("fixture-classes");
    // Prevent intentionally invalid bootstrap test components from entering real scanning.
    for (Class<?> fixture : List.of(ConfiguredTransportApplication.class,
        ConfiguredTransportEcho.class, ConfiguredTransportDatagram.class,
        ConfiguredTransportRecovery.class, ConfiguredTransportCommandPolicy.class,
        ConfiguredTransportOrderedCommand.class, ConfiguredTransportExtensions.class,
        ConfiguredTransportExtensions.CustomPlayer.class, ConfiguredTransportExtensions.CustomRoom.class)) {
      String resource = fixture.getName().replace('.', '/') + ".class";
      Path target = classes.resolve(resource);
      Files.createDirectories(target.getParent());
      try (var bytes = fixture.getClassLoader().getResourceAsStream(resource)) {
        assertNotNull(bytes);
        Files.copy(bytes, target);
      }
    }
    // Named startup assertions inspect the real effective configuration at INFO.
    // Keep the high-volume traffic fixtures at error level.
    Path loggingConfiguration = classes.resolve("log4j2.xml");
    Files.writeString(loggingConfiguration, """
        <Configuration status="off">
          <Appenders><Console name="Probe" target="SYSTEM_OUT">
            <PatternLayout pattern="%m%n%throwable"/>
          </Console></Appenders>
          <Loggers><Root level="FIXTURE_LOG_LEVEL"><AppenderRef ref="Probe"/></Root></Loggers>
        </Configuration>
        """.replace("FIXTURE_LOG_LEVEL", verbose ? "info" : "error"));
    Path testClasses = Path.of(getClass().getProtectionDomain().getCodeSource()
        .getLocation().toURI()).toAbsolutePath().normalize();
    String original = System.getProperty("surefire.test.class.path",
        System.getProperty("java.class.path"));
    List<String> classpath = new ArrayList<>();
    classpath.add(classes.toAbsolutePath().toString());
    externalJars.forEach(path -> classpath.add(path.toAbsolutePath().toString()));
    for (String entry : original.split(Pattern.quote(File.pathSeparator))) {
      Path path = Path.of(entry).toAbsolutePath().normalize();
      if (!path.equals(testClasses)) {
        classpath.add(path.toString());
      }
    }
    var arguments = new ArrayList<>(vmOptions);
    arguments.addAll(List.of("-Djava.awt.headless=true",
        "-Dlog4j.configurationFile=" + loggingConfiguration.toUri(), "-cp",
        String.join(File.pathSeparator, classpath), ConfiguredTransportApplication.class.getName(),
        "--profile=default", "--server-address=" + HOST,
        "--packet-compression-threshold-bytes=0"));
    if (Arrays.stream(extras).noneMatch(value -> value.startsWith("--max-connections-per-ip="))) {
      arguments.add("--max-connections-per-ip=16");
    }

    Path selected = xml == null ? writeConfiguration(ports, 0) : xml;
    arguments.add("--config=" + selected.toAbsolutePath());
    arguments.addAll(List.of(extras));
    Path args = runDirectory.resolve("launcher.args");
    Files.writeString(args, String.join("\n", arguments.stream()
        .map(ConfiguredTransportLauncherTest::quote).toList()) + "\n");
    Path java = Path.of(System.getProperty("java.home"), "bin", "java");
    if (!Files.isRegularFile(java)) {
      java = java.resolveSibling("java.exe");
    }
    Path output = runDirectory.resolve("launcher.log");
    var builder = new ProcessBuilder(java.toString(), "@" + args.toAbsolutePath())
        .directory(runDirectory.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
    if (vmOptions.stream().anyMatch(value -> value.startsWith("-Dkeystore.file.path="))) {
      // Isolated fixture credential, never inherit a deployment password for this test path.
      builder.environment().put("TENIO_KEYSTORE_PASSWORD", "changeit");
    }
    var process = builder.start();
    return new Child(process, output);
  }

  private static String quote(String value) {
    return "\"" + value.replace("\\", "/").replace("\"", "\\\"") + "\"";
  }

  private static ServerSocket reserveTcp(int port) throws IOException {
    var socket = new ServerSocket();
    try {
      socket.bind(new InetSocketAddress(HOST, port));
      return socket;
    } catch (IOException failure) {
      socket.close();
      throw failure;
    }
  }

  /**
   * Carries {@code tcp}, {@code websocket}, {@code secondStream}, {@code udp}, {@code http} for {@code
   * ConfiguredTransportLauncherTest}.
   */
  private record Ports(int tcp, int websocket, int secondStream, int udp, int http) {
    private static Ports allocate() throws IOException {
      try (var tcp = reserveTcp(0); var web = reserveTcp(0); var secondStream = reserveTcp(0);
           var http = reserveTcp(0); var udp = new DatagramSocket(0, InetAddress.getByName(HOST))) {
        int udpPort = udp.getLocalPort();
        // Keep TCP and UDP numeric ports distinct, even though the OS supports sharing them.
        if (udpPort != tcp.getLocalPort() && udpPort != web.getLocalPort()
            && udpPort != secondStream.getLocalPort() && udpPort != http.getLocalPort()) {
          return new Ports(tcp.getLocalPort(), web.getLocalPort(), secondStream.getLocalPort(),
              udpPort, http.getLocalPort());
        }
        for (int attempt = 0; attempt < PORT_SELECTION_ATTEMPTS; attempt++) {
          try (var replacement = new DatagramSocket(0, InetAddress.getByName(HOST))) {
            if (replacement.getLocalPort() != tcp.getLocalPort()
                && replacement.getLocalPort() != web.getLocalPort()
                && replacement.getLocalPort() != secondStream.getLocalPort()
                && replacement.getLocalPort() != http.getLocalPort()) {
              return new Ports(tcp.getLocalPort(), web.getLocalPort(), secondStream.getLocalPort(),
                  replacement.getLocalPort(), http.getLocalPort());
            }
          }
        }
        throw new IOException("Could not allocate distinct loopback fixture ports");
      }
    }
  }

  /**
   * Test child used by {@code ConfiguredTransportLauncherTest}, with {@code log}, {@code awaitLine}, {@code drain}
   * operations.
   */
  private static final class Child implements AutoCloseable {
    private final Process process;
    private final Path output;
    private final BufferedWriter control;

    private Child(Process process, Path output) {
      this.process = process;
      this.output = output;
      control = new BufferedWriter(
          new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
    }

    private String log() throws IOException {
      return new String(Files.readAllBytes(output), StandardCharsets.UTF_8);
    }

    /** Checks the exact automatic listener capacity against the actual child startup inputs. */
    private void awaitAutomaticStreamCapacity() throws Exception {
      var marker = Pattern.compile("CONFIGURED_TRANSPORT_CAPACITY_INPUTS=(\\d+):(\\d+)");
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
      do {
        var match = marker.matcher(log());
        if (match.find()) {
          long players = Long.parseLong(match.group(1));
          long admissions = Long.parseLong(match.group(2));
          assertTrue(players > 0 && admissions > 0);
          long expected = Math.min(65_535, players + admissions);
          awaitLine(READY + "named-stream:nio-tcp:" + expected);
          return;
        }
        if (!process.isAlive()) {
          break;
        }
        Thread.sleep(LONG_RETRY_PAUSE_MILLISECONDS);
      } while (System.nanoTime() - deadline < 0);
      throw new AssertionError("Missing automatic capacity inputs\n" + log());
    }

    private void awaitLine(String line) throws Exception {
      awaitLineAfter(line, 0);
    }

    private void awaitLineAfter(String line, int offset) throws Exception {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
      do {
        var current = log();
        if (current.length() >= offset && current.substring(offset).lines().anyMatch(line::equals)) {
          return;
        }
        if (!process.isAlive()) {
          break;
        }
        Thread.sleep(LONG_RETRY_PAUSE_MILLISECONDS);
      } while (System.nanoTime() - deadline < 0);
      throw new AssertionError("Missing launcher marker " + line + "\n" + log());
    }

    private void releaseAdmission() throws IOException {
      control.write("RELEASE_ADMISSION\n");
      control.flush();
    }

    private void releaseGameplay() throws IOException {
      control.write("RELEASE_GAMEPLAY\n");
      control.flush();
    }

    private void drain() throws Exception {
      int offset = log().length();
      control.write("DRAIN\n");
      control.flush();
      awaitLineAfter("CONFIGURED_TRANSPORT_CONNECTIONS_DRAINED", offset);
    }

    private void awaitTwoConnections() throws Exception {
      control.write("AWAIT_TWO_CONNECTIONS\n");
      control.flush();
      awaitLine("CONFIGURED_TRANSPORT_TWO_CONNECTIONS");
    }

    private void stop() throws Exception {
      control.write("STOP\n");
      control.flush();
      assertTrue(process.waitFor(TIMEOUT, TimeUnit.SECONDS), log());
      assertEquals(0, process.exitValue(), log());
      awaitLine(STOPPED);
    }

    private void expectFailure(String diagnostic) throws Exception {
      assertTrue(process.waitFor(TIMEOUT, TimeUnit.SECONDS), log());
      assertNotEquals(0, process.exitValue(), log());
      assertTrue(log().contains(diagnostic), log());
      assertFalse(log().contains(READY), log());
    }

    @Override
    public void close() throws IOException {
      if (process.isAlive()) {
        process.destroyForcibly();
        try {
          if (!process.waitFor(5, TimeUnit.SECONDS)) {
            throw new IOException("Owned launcher child did not exit");
          }
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new IOException("Interrupted closing owned launcher child", interrupted);
        }
      }
      control.close();
    }
  }
}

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

package com.tenio.core.network.netty;

import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoderImpl;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoderImpl;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.configuration.SocketConfigurationType;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.staging.LocalStagingPilot;
import com.tenio.core.transport.staging.StagedPlayerEndpoint;
import com.tenio.core.transport.staging.StreamPacketEndpoint;
import io.netty.channel.Channel;
import io.netty.channel.EventLoopGroup;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Exercises netty web socket integration behavior through {@code testRealJdkClientFragmentationPingAndClose}, {@code
 * testFailedBindCleansUpAndAllowsRestart}, {@code legacyWebSocketCarriesMessagePackAcrossLocalTcpPilotStop} and
 * related scenarios.
 */
class NettyWebSocketIntegrationTest {

    /**
     * Creates a test instance for JUnit.
     */
    NettyWebSocketIntegrationTest() {
    }

    private NettyWebSocket service(int port) {
        return service(port, mock(EventManager.class));
    }

    private NettyWebSocket service(int port, EventManager events) {
        var service = NettyWebSocketImpl.newInstance(events);
        service.setWebSocketConfiguration(new SocketConfiguration("websocket", SocketConfigurationType.WEB_SOCKET, port, 0));
        service.setServerAddress("127.0.0.1");
        service.setProducerWorkerSize(1);
        service.setConsumerWorkerSize(1);
        service.setConnectionManager(mock(HistoricalWebSocketConnections.class));
        service.setPacketDecoder(mock(BinaryPacketDecoder.class));
        service.setConnectionFilter(new DefaultConnectionFilter());
        service.setNetworkReaderStatistic(mock(NetworkReaderStatistic.class));
        service.initialize();
        return service;
    }

    @SuppressWarnings("unchecked")
    private List<Channel> listeners(NettyWebSocket service) throws Exception {
        var owner = NettyWebSocketImpl.class.getDeclaredField("listener");
        owner.setAccessible(true);
        Object listener = owner.get(service);
        var field = listener.getClass().getDeclaredField("serverWebSockets");
        field.setAccessible(true);
        return (List<Channel>) field.get(listener);
    }

    /**
     * Tests real jdk client fragmentation ping and close.
     *
     * @param tls fixture tls
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void testRealJdkClientFragmentationPingAndClose(boolean tls) throws Exception {
        var oldPath = System.getProperty("keystore.file.path");
        var oldPassword = System.getProperty("keystore.file.password");
        var keyPath = Path.of(getClass().getResource("/websocket/localhost-test.jks").toURI());
        System.setProperty("keystore.file.path", keyPath.toString());
        System.setProperty("keystore.file.password", "changeit");
        var events = mock(EventManager.class);
        var service = service(0, events);
        Connection admittedConnection = mock(ConnectionContext.class);
        var connections = mock(HistoricalWebSocketConnections.class);
        var decoder = mock(BinaryPacketDecoder.class);
        var message = mock(DataCollection.class);
        var delivered = new CompletableFuture<Void>();
        when(connections.getConnectionByWebSocket(any())).thenReturn(admittedConnection);
        when(admittedConnection.isActivated()).thenReturn(true);
        when(admittedConnection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
        when(decoder.decode(any(byte[].class))).thenReturn(message);
        doAnswer(invocation -> {
            delivered.complete(null);
            return true;
        }).when(events).emit(ServerEvent.CONNECTION_READ_MESSAGE, admittedConnection, message);
        service.setConnectionManager(connections);
        service.setPacketDecoder(decoder);
        service.setUsingSsl(tls);
        try {
            service.start();
            service.activate();
            service.activate();
            assertEquals(1, listeners(service).size());
            var address = (InetSocketAddress) listeners(service).getFirst().localAddress();
            assertEquals("127.0.0.1", address.getAddress().getHostAddress());
            var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5));
            if (tls) {
                var keys = KeyStore.getInstance("JKS");
                try (var stream = Files.newInputStream(keyPath)) {
                    keys.load(stream, "changeit".toCharArray());
                }
                var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                trust.init(keys);
                var context = SSLContext.getInstance("TLS");
                context.init(null, trust.getTrustManagers(), null);
                builder.sslContext(context);
            }
            try (var client = builder.build()) {
                if (tls) {
                    var wrongHost = URI.create("wss://127.0.0.1:" + address.getPort() + "/ws");
                    assertThrows(ExecutionException.class, () -> client.newWebSocketBuilder().buildAsync(wrongHost, new WebSocket.Listener() {}).get(5, TimeUnit.SECONDS));
                    try (var untrusted = HttpClient.newHttpClient()) {
                        var uri = URI.create("wss://localhost:" + address.getPort() + "/ws");
                        assertThrows(ExecutionException.class, () -> untrusted.newWebSocketBuilder().buildAsync(uri, new WebSocket.Listener() {}).get(5, TimeUnit.SECONDS));
                    }
                }
                var pong = new CompletableFuture<ByteBuffer>();
                var close = new CompletableFuture<Integer>();
                var listener = new WebSocket.Listener() {

                    @Override
                    public void onOpen(WebSocket socket) {
                        socket.request(1);
                    }

                    @Override
                    public CompletionStage<?> onPong(WebSocket socket, ByteBuffer data) {
                        var copy = ByteBuffer.allocate(data.remaining()).put(data).flip();
                        pong.complete(copy);
                        socket.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
                        close.complete(status);
                        return null;
                    }

                    @Override
                    public void onError(WebSocket socket, Throwable cause) {
                        delivered.completeExceptionally(cause);
                        pong.completeExceptionally(cause);
                        close.completeExceptionally(cause);
                    }
                };
                var uri = URI.create((tls ? "wss" : "ws") + "://localhost:" + address.getPort() + "/ws");
                var socket = client.newWebSocketBuilder().buildAsync(uri, listener).get(5, TimeUnit.SECONDS);
                try {
                    socket.sendBinary(ByteBuffer.wrap(new byte[]{1, 2}), false).get(5, TimeUnit.SECONDS);
                    socket.sendPing(ByteBuffer.wrap(new byte[]{42})).get(5, TimeUnit.SECONDS);
                    assertEquals(42, pong.get(5, TimeUnit.SECONDS).get());
                    assertFalse(delivered.isDone());
                    socket.sendBinary(ByteBuffer.wrap(new byte[]{3, 4}), true).get(5, TimeUnit.SECONDS);
                    delivered.get(5, TimeUnit.SECONDS);
                    verify(decoder).decode(new byte[]{1, 2, 3, 4});
                    socket.sendClose(1000, "finished").get(5, TimeUnit.SECONDS);
                    assertEquals(1000, close.get(5, TimeUnit.SECONDS));
                } finally {
                    socket.abort();
                }
            }
        } finally {
            assertTimeoutPreemptively(Duration.ofSeconds(5), service::shutdown);
            restore("keystore.file.path", oldPath);
            restore("keystore.file.password", oldPassword);
        }
    }

    /**
     * Tests failed bind cleans up and allows restart.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void testFailedBindCleansUpAndAllowsRestart() throws Exception {
        try (var occupied = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            var service = service(occupied.getLocalPort());
            try {
                service.start();
                assertThrows(IllegalStateException.class, service::activate);
                var owner = NettyWebSocketImpl.class.getDeclaredField("listener");
                owner.setAccessible(true);
                Object listener = owner.get(service);
                var field = listener.getClass().getDeclaredField("webSocketWorkers");
                field.setAccessible(true);
                assertTrue(((EventLoopGroup) field.get(listener)).isTerminated());
                service.setWebSocketConfiguration(new SocketConfiguration("websocket", SocketConfigurationType.WEB_SOCKET, 0, 0));
                service.start();
                service.activate();
                assertEquals(1, listeners(service).size());
            } finally {
                assertTimeoutPreemptively(Duration.ofSeconds(5), service::shutdown);
            }
        }
    }

    /**
     * Tests legacy web socket carries message pack across local tcp pilot stop.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void legacyWebSocketCarriesMessagePackAcrossLocalTcpPilotStop() throws Exception {
        var events = mock(EventManager.class);
        var service = service(0, events);
        Connection admittedConnection = mock(ConnectionContext.class);
        var connections = mock(HistoricalWebSocketConnections.class);
        var received = new LinkedBlockingQueue<DataCollection>();
        when(connections.getConnectionByWebSocket(any())).thenReturn(admittedConnection);
        when(admittedConnection.isActivated()).thenReturn(true);
        when(admittedConnection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
        doAnswer(call -> {
            received.add(call.getArgument(2));
            return true;
        }).when(events).emit(eq(ServerEvent.CONNECTION_READ_MESSAGE), eq(admittedConnection), any(DataCollection.class));
        service.setConnectionManager(connections);
        service.setPacketDecoder(new BinaryPacketDecoderImpl());
        service.setUsingSsl(false);

        try (var application = Executors.newSingleThreadExecutor();
             var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var plan = new LocalStagingPilot.Plan(new StagedPlayerEndpoint.Settings(
                true, 0, 1, 16, 64 * 1024), StreamPacketEndpoint.DrainPolicy.defaults());
            var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan, application,
                (connection, player) -> bytes -> { }, ignored -> { });
            service.start();
            service.activate();
            var address = (InetSocketAddress) listeners(service).getFirst().localAddress();
            var uri = URI.create("ws://127.0.0.1:" + address.getPort() + "/ws");
            var connection = client.newWebSocketBuilder().buildAsync(uri, new WebSocket.Listener() {
                @Override
                public void onOpen(WebSocket socket) {
                    socket.request(1);
                }
            }).get(5, TimeUnit.SECONDS);
            try {
                assertMessagePack(connection, received, "before");
                pilot.start().toCompletableFuture().get(5, TimeUnit.SECONDS);
                assertEquals(LocalStagingPilot.State.READY, pilot.snapshot().state());
                assertMessagePack(connection, received, "during");
                pilot.stop().toCompletableFuture().get(5, TimeUnit.SECONDS);
                assertMessagePack(connection, received, "after");
            } finally {
                connection.abort();
                pilot.stop().toCompletableFuture().get(5, TimeUnit.SECONDS);
            }
        } finally {
            assertTimeoutPreemptively(Duration.ofSeconds(5), service::shutdown);
        }
    }

    private static void assertMessagePack(WebSocket connection,
            LinkedBlockingQueue<DataCollection> received, String payload) throws Exception {
        var expected = DataUtility.newMsgMap().putString("name", payload);
        var packet = PacketImpl.newInstance();
        packet.hasLengthPrefixed(false);
        packet.setDataType(expected.getType());
        packet.setData(expected.toBinaries());
        var encoded = new BinaryPacketEncoderImpl().encode(packet);
        connection.sendBinary(ByteBuffer.wrap(encoded.getData()), true).get(5, TimeUnit.SECONDS);
        var delivered = received.poll(5, TimeUnit.SECONDS);
        assertNotNull(delivered, "message did not reach admittedConnection");
        assertEquals(expected.getType(), delivered.getType());
        assertArrayEquals(expected.toBinaries(), delivered.toBinaries());
    }

    private void restore(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }
}

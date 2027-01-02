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

package com.tenio.core.architecture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.admin.PerformanceHistory;
import com.tenio.core.api.ServerApi;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.datagram.policy.DefaultDatagramPacketPolicy;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.cluster.ClusterClient;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.bootstrap.annotation.Setting;
import com.tenio.core.command.client.CommandDispatcher;
import com.tenio.core.command.client.ExecutionMode;
import com.tenio.core.configuration.HttpServiceConfiguration;
import com.tenio.core.entity.Channel;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.discovery.RoomDirectory;
import com.tenio.core.entity.discovery.RoomSummarySource;
import com.tenio.core.entity.discovery.implement.DefaultRoomDirectory;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.internal.ConnectionOwnership;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.replication.ReplicatedState;
import com.tenio.core.entity.replication.StateReplication;
import com.tenio.core.entity.replication.implement.DefaultReplicatedState;
import com.tenio.core.entity.replication.implement.DefaultStateReplication;
import com.tenio.core.entity.setting.InitialRoomSetting;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomCredentialValidatedStrategy;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomPlayerSlotGeneratedStrategy;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.handler.event.EventPlayerConnectionReplacing;
import com.tenio.core.handler.event.EventPlayerLogin;
import com.tenio.core.handler.event.EventPlayerRequestRejected;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.http.HttpService;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.http.response.ApiResponse;
import com.tenio.core.http.response.NoContent;
import com.tenio.core.network.Network;
import com.tenio.core.network.StreamEndpoint;
import com.tenio.core.network.codec.encoder.StreamPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.outbound.ConnectionResponse;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.jetty.JettyHttp;
import com.tenio.core.recovery.DefaultRecoveryManager;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.DrainableTransportConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.channel.TransportDrainDeadlineException;
import com.tenio.core.transport.netty.NettyWebSocketServer;
import com.tenio.core.transport.nio.NioDatagramServer;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.protocol.ReliablePacketStream;
import com.tenio.core.transport.staging.StreamPacketEndpoint;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Modifier;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import com.tenio.core.network.entity.connection.DatagramConnection;
import java.net.SocketAddress;

/**
 * Verifies the independently packaged reactor modules and logical/physical API separation.
 */
class ModuleBoundaryTest {

    /**
     * Creates a test instance for JUnit.
     */
    ModuleBoundaryTest() {
    }

    private static final Path REACTOR = findReactor();

    private static Path findReactor() {
        Path current = Path.of("").toAbsolutePath().normalize();
        if (Files.isRegularFile(current.resolve("tenio-api/pom.xml"))) {
            return current;
        }
        Path parent = current.getParent();
        if (parent != null && Files.isRegularFile(parent.resolve("tenio-api/pom.xml"))) {
            return parent;
        }
        throw new IllegalStateException("Start verification from the repository root or tenio-runtime module");
    }

    private static Path main(String module) {
        return modulePath(module).resolve("src/main/java/com/tenio/core");
    }

    private static Path modulePath(String module) {
        return module.startsWith("tenio-transport-")
                ? REACTOR.resolve("tenio-transport").resolve(module) : REACTOR.resolve(module);
    }


    /**
     * Confirms every application policy is available without the runtime implementation,
     * and framework-owned channel and packet values are concrete.
     */
    @Test
    void applicationExtensionContractsLiveInApi() {
        var apiOrigin = Player.class.getProtectionDomain().getCodeSource().getLocation();
        for (Class<?> contract : List.of(Player.class, Room.class, ConnectionFilter.class,
                ClientCommandPolicy.class, DatagramPacketPolicy.class, OutboundQueuePolicy.class,
                BinaryPacketCompressor.class, BinaryPacketEncryptor.class, ClusterClient.class)) {
            assertTrue(contract.isInterface(), contract.getName());
            assertEquals(apiOrigin, contract.getProtectionDomain().getCodeSource().getLocation());
        }
        for (Class<?> value : List.of(Channel.class, Packet.class)) {
            assertTrue(Modifier.isFinal(value.getModifiers()), value.getName());
            assertEquals(apiOrigin, value.getProtectionDomain().getCodeSource().getLocation());
        }
        assertFalse(OutboundQueue.class.isInterface());
        assertFalse(Network.class.isInterface());
    }

    /**
     * Tests connection exposes metadata but not ownership mutation.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void connectionExposesMetadataButNotOwnershipMutation() throws Exception {
        for (String name : List.of("associate", "transition", "touch", "putAttribute", "removeAttribute", "attributes", "lastActivity", "close")) {
            assertFalse(Arrays.stream(PlayerIncarnation.class.getMethods()).anyMatch(method -> method.getName().equals(name)));
        }
        assertTrue(Modifier.isFinal(PlayerIncarnation.class.getModifiers()));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.tenio.core.entity.internal.DefaultPlayerIncarnation"));
        for (String retired : List.of("com.tenio.core.server.core.ConnectionLifecycleImpl",
                "com.tenio.core.network.ingress.BaseIoHandler",
                "com.tenio.core.network.ingress.implement.AbstractIoHandler",
                "com.tenio.core.network.ingress.implement.DatagramIoHandlerImpl")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(retired));
        }

        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.tenio.core.transport.session.Session"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.tenio.core.transport.session.DefaultSession"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.tenio.core.transport.session.SessionRegistry"));
    }

    /**
     * Tests public response and physical dispatch contracts are distinct.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void publicResponseAndPhysicalDispatchContractsAreDistinct() throws Exception {
        for (String name : List.of("setRecipientConnection", "setRecipientConnections", "writeThenClose",
                "getRecipientReliableConnections", "getRecipientDatagramConnections",
                "getRecipientSocketConnections", "getRecipientWebSocketConnections", "getNonConnectionRecipientPlayers")) {
            assertFalse(Arrays.stream(Response.class.getMethods()).anyMatch(method -> method.getName().equals(name)));
        }
        for (String name : List.of("setRecipientPlayer", "setRecipientPlayers", "setRecipientSession",
                "setRecipientSessions", "getRecipientSessions")) {
            assertFalse(Arrays.stream(ConnectionResponse.class.getMethods())
                    .anyMatch(method -> method.getName().equals(name)));
        }
        assertEquals(Response.class, Response.class.getMethod("setRecipientPlayer", Player.class).getReturnType());
        for (String removed : List.of("setRecipientSession", "setRecipientSessions", "getRecipientSessions",
                "prioritizedUdp", "onlyUdp")) {
            assertFalse(Arrays.stream(Response.class.getMethods()).anyMatch(method -> method.getName().equals(removed)));
        }
        assertEquals(ConnectionResponse.class,
                ConnectionResponse.class.getMethod("setRecipientConnection", ReliableConnection.class).getReturnType());
        assertNotNull(Network.class.getMethod("write", OutboundDispatch.class, boolean.class));
        assertNotNull(OutboundDispatch.class.getMethod("getRecipientReliableConnections"));
        assertThrows(NoSuchMethodException.class,
                () -> OutboundDispatch.class.getMethod("getRecipientSocketConnections"));
        assertThrows(NoSuchMethodException.class,
                () -> OutboundDispatch.class.getMethod("getRecipientWebSocketConnections"));
        assertThrows(NoSuchMethodException.class,
                () -> Network.class.getMethod("write", Response.class, boolean.class));
        assertFalse(Response.class.isAssignableFrom(OutboundDispatch.class));
        assertEquals(Response.class, AbstractHandler.class.getDeclaredMethod("response").getReturnType());
        assertEquals(ConnectionResponse.class,
                AbstractHandler.class.getDeclaredMethod("connectionResponse").getReturnType());
        assertTrue(DrainableStreamTransportProvider.class.isAssignableFrom(NioTcpStreamTransportProvider.class));
        assertNotNull(DrainableTransportConnection.class.getMethod("beginDrain", Duration.class));
        assertTrue(SocketTimeoutException.class.isAssignableFrom(TransportDrainDeadlineException.class));
        for (String oldType : List.of("com.tenio.core.transport.nio.StagedTcpPacketEndpoint",
                "com.tenio.core.transport.nio.StreamPacketEndpoint",
                "com.tenio.core.network.define.TransportType",
                "com.tenio.core.network.LocalStagedTcp",
                "com.tenio.core.transport.staging.StagedTcpPacketEndpoint",
                "com.tenio.core.transport.legacy.protocol.LegacyTcpPacketEncoder",
                "com.tenio.core.transport.nio.StagedPlayerEndpoint", "com.tenio.core.transport.nio.LocalStagingPilot",
                "com.tenio.core.transport.nio.StagedDrainDeadlineException",
                "com.tenio.core.transport.session.StagedPlayerDirectory",
                "com.tenio.core.transport.protocol.LegacyTcpPacketEncoder",
                "com.tenio.core.transport.protocol.OutboundQueueDispatcher",
                "com.tenio.core.transport.protocol.StreamPacketFramer",
                "com.tenio.core.transport.legacy.protocol.StreamPacketFramer",
                "com.tenio.core.transport.legacy.protocol.OutboundQueueDispatcher",
                "com.tenio.core.bootstrap.annotation.Asynchronous")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(oldType));
        }
    }

    /**
     * Tests initial module candidates compile on isolated classpaths.
     *
     * @param temp temporary directory supplied by JUnit
     * @throws IOException if the fixture operation fails
     */
    @Test
    void initialModuleCandidatesCompileOnIsolatedClasspaths(@TempDir Path temp) throws IOException {
        assertProviderNeutralSources();
        for (String module : List.of("tenio-api", "tenio-runtime", "tenio-transport-spi",
                "tenio-transport-nio", "tenio-transport-websocket", "tenio-http", "tenio-cluster")) {
            var misplacedDefaults = files(main(module), "Default");
            assertTrue(misplacedDefaults.isEmpty(),
                    () -> "Default implementations belong to Services: " + misplacedDefaults);
        }
        Path empty = Files.createDirectory(temp.resolve("empty"));
        Path api = Files.createDirectory(temp.resolve("api"));
        Path connection = Files.createDirectory(temp.resolve("connection"));
        Path spi = Files.createDirectory(temp.resolve("spi"));
        Path nio = Files.createDirectory(temp.resolve("nio"));
        Path protocol = Files.createDirectory(temp.resolve("protocol"));
        Path staging = Files.createDirectory(temp.resolve("staging"));

        Path foundation;
        // Resolve paths with URL-to-URI semantics (including Windows drives and spaces).
        try {
            foundation = Path.of(DataCollection.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        } catch (URISyntaxException failure) {
            throw new IOException("Cannot resolve TenIO Foundation artifact", failure);
        }
        compile("public API", files(main("tenio-api"), ""), foundation, empty, api);
        Path extension = temp.resolve("ApplicationPolicies.java");
        Files.writeString(extension, """
                import com.tenio.core.bootstrap.annotation.Component;
                import com.tenio.core.command.client.ClientCommandPolicy;
                import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
                import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
                import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
                import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
                import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
                import com.tenio.core.network.security.filter.ConnectionFilter;
                @Component
                final class ApplicationPolicies implements ConnectionFilter {
                    public void addBannedAddress(String address) {}
                    public void removeBannedAddress(String address) {}
                    public String[] getBannedAddresses() { return new String[0]; }
                    public ConnectionEstablishedResult validateAndAddAddress(String address) {
                        return ConnectionEstablishedResult.SUCCESS;
                    }
                    public void removeAddress(String address) {}
                    public void configureMaxConnectionsPerIp(int maximum) {}
                    ClientCommandPolicy command = message -> null;
                    DatagramPacketPolicy datagram = message ->
                            new DatagramPacketPolicy.DecodedDatagram(null, message);
                    OutboundQueuePolicy outbound = (queue, packet, exceeded) ->
                            exceeded ? OutboundQueuePolicy.Decision.REJECT : OutboundQueuePolicy.Decision.ACCEPT;
                    BinaryPacketCompressor compressor;
                    BinaryPacketEncryptor encryptor;
                }
                """);
        compile("application policies on API-only classpath", List.of(extension),
                String.join(File.pathSeparator, api.toString(), foundation.toString()), empty,
                Files.createDirectory(temp.resolve("application")));
        String serviceClasspath = String.join(File.pathSeparator, api.toString(), foundation.toString());
        compile("services without runtime or transport providers", files(main("tenio-services"), ""),
                serviceClasspath, empty, connection);

        List<Path> spiSources = new ArrayList<>();
        for (String part : List.of("api", "capability", "channel", "configuration")) {
            spiSources.addAll(files(main("tenio-transport-spi").resolve("transport").resolve(part), ""));
        }
        compile("transport SPI", spiSources, empty, empty, spi);
        compile("NIO provider", files(main("tenio-transport-nio").resolve("transport/nio"), ""), spi, empty, nio);
        compile("stream protocol", files(main("tenio-runtime").resolve("transport/protocol"), ""), spi, empty, protocol);
        String stagingClasspath = String.join(File.pathSeparator,
                api.toString(), foundation.toString(), connection.toString(), spi.toString(), protocol.toString());
        compile("staging orchestration", files(main("tenio-runtime").resolve("transport/staging"), ""),
                stagingClasspath, empty, staging);

        Path websocket = Files.createDirectory(temp.resolve("websocket"));
        Path http = Files.createDirectory(temp.resolve("http"));
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        String external = Arrays.stream(classpath.split(
                        Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().normalize())
                .filter(entry -> Files.isRegularFile(entry) && entry.toString().endsWith(".jar"))
                .filter(entry -> !entry.startsWith(REACTOR))
                .map(Path::toString)
                .collect(Collectors.joining(File.pathSeparator));
        // No runtime classes or source path may satisfy a dependency of either listener.
        compile("WebSocket listener and connection adapter",
                files(main("tenio-transport-websocket"), ""),
                String.join(File.pathSeparator, spi.toString(), external), empty, websocket);
        compile("HTTP listener and servlet mapping", files(main("tenio-http"), ""),
                String.join(File.pathSeparator, api.toString(), foundation.toString(), external), empty, http);
    }

    /**
     * Compiles the public application examples using the same framework dependencies as an application.
     *
     * @param temp temporary directory supplied by JUnit
     * @throws IOException if the fixture operation fails
     */
    @Test
    void publicApplicationExamplesCompile(@TempDir Path temp) throws IOException {
        Path examples = REACTOR.resolve("docs/examples");
        List<Path> sources = files(examples, "");
        for (String required : List.of("ApplicationFeatures.java", "ReadyCommand.java", "SnapshotRecovery.java")) {
            assertTrue(sources.contains(examples.resolve(required)), () -> "Missing example: " + required);
        }
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Path testClasses = REACTOR.resolve("tenio-runtime/target/test-classes");
        String applicationClasspath = Arrays.stream(classpath.split(
                        Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().normalize())
                .filter(entry -> !entry.equals(testClasses))
                .map(Path::toString)
                .collect(Collectors.joining(File.pathSeparator));
        Path empty = Files.createDirectory(temp.resolve("empty"));
        Path output = Files.createDirectory(temp.resolve("examples"));
        compile("public application examples", sources, applicationClasspath, empty, output);
    }

    /**
     * Confirms the reactor puts each representative type in its owning module output.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void classesLoadFromSeparateReactorOutputs() throws Exception {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.tenio.core.manager.Manager"));
        var moduleTypes = Map.of(
                "tenio-foundation", DataCollection.class,
                "tenio-api", Player.class,
                "tenio-services", PlayerIncarnationRegistry.class,
                "tenio-transport-spi", DrainableTransportConnection.class,
                "tenio-transport-nio", NioTcpStreamTransportProvider.class,
                "tenio-transport-websocket", NettyWebSocketServer.class,
                "tenio-http", JettyHttp.class,
                "tenio-runtime", Network.class);
        assertEquals(Player.class.getProtectionDomain().getCodeSource().getLocation(),
                EventHandler.class.getProtectionDomain().getCodeSource().getLocation());
        assertEquals(Player.class.getProtectionDomain().getCodeSource().getLocation(),
                Setting.class.getProtectionDomain().getCodeSource().getLocation());
        for (var entry : moduleTypes.entrySet()) {
            Path origin = Path.of(entry.getValue().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toAbsolutePath().normalize();
            Path target = modulePath(entry.getKey()).resolve("target");
            assertTrue(origin.startsWith(target), () -> entry.getKey() + " loaded outside its module output");
        }
        Path datagramOrigin = Path.of(NioDatagramServer.class
                .getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        assertTrue(datagramOrigin.startsWith(modulePath("tenio-transport-nio").resolve("target")));
        for (Class<?> internal : List.of(StreamEndpoint.class, StreamPacketEndpoint.class,
                StreamPacketEncoder.class, ReliablePacketStream.class,
                ManagedConnection.class)) {
            assertTrue(Path.of(internal.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-runtime").resolve("target")));
        }
        for (Class<?> httpType : List.of(HttpServiceConfiguration.class, HttpService.class,
                HttpServiceProvider.class, JettyHttp.class, ApiResponse.class, NoContent.class)) {
            assertTrue(Path.of(httpType.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-http").resolve("target")),
                    () -> httpType.getName() + " loaded outside the HTTP module output");
        }
        for (Class<?> contract : List.of(Player.class,
                Room.class, Channel.class,
                ReliableConnection.class,
                ServerApi.class, Response.class, ConnectionResponse.class,
                InitialRoomSetting.class,
                RecoveryManager.class, RecoveryPolicy.class,
                EventPlayerLogin.class,
                EventPlayerConnectionReplacing.class,
                EventPlayerRequestRejected.class, PlayerRequestRejectionReason.class,
                ReplicatedState.class,
                StateReplication.class,
                RoomDirectory.class,
                ExecutionMode.class,
                ClientCommand.class)) {
            assertTrue(Path.of(contract.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-api").resolve("target")));
        }
        for (Class<?> service : List.of(DefaultPlayer.class,
                DefaultRoomCredentialValidatedStrategy.class,
                DefaultRoomPlayerSlotGeneratedStrategy.class,
                DefaultConnectionFilter.class,
                DefaultDatagramPacketPolicy.class,
                DefaultOutboundQueuePolicy.class,
                OutboundQueue.class,
                DefaultRoom.class,
                ConnectionOwnership.class,
                PlayerOwnership.class,
                DefaultRecoveryManager.class,
                DefaultStateReplication.class,
                DefaultReplicatedState.class,
                DefaultRoomDirectory.class,
                CommandDispatcher.class,
                PerformanceHistory.class)) {
            assertTrue(Path.of(service.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-services").resolve("target")));
        }
        // Preserve the actual Maven-resolved test classpath locally so the post-package
        // standalone check can replace every reactor output with its exact JAR.
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        String absoluteClasspath = Arrays.stream(classpath.split(
                        Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().normalize().toString())
                .collect(Collectors.joining(File.pathSeparator));
        Path receipt = REACTOR.resolve("tenio-runtime/target/standalone-test-classpath.txt");
        Files.writeString(receipt, absoluteClasspath, StandardCharsets.UTF_8);
    }

    /**
     * Verifies that application recovery and server operations use public contracts, not concrete services.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void publicServerOperationsAndRecoveryUseContracts() throws Exception {
        assertTrue(RecoveryManager.class.isInterface());
        assertTrue(RecoveryManager.class
                .isAssignableFrom(DefaultRecoveryManager.class));
        assertEquals(RecoveryManager.class,
                ServerApi.class.getMethod("getRecoveryManager").getReturnType());
        assertEquals(InitialRoomSetting.class,
                InitialRoomSetting.Builder.class.getMethod("build").getReturnType());
        assertTrue(EventPlayerConnectionReplacing.class.isInterface());
        byte[] bytes = {1, 2};
        var message = new RecoveryManager.Message(
                1L, DataType.values()[0], bytes, 0L);
        bytes[0] = 9;
        assertEquals(2, message.byteSize());
        assertEquals(1, message.bytes()[0]);
        message.bytes()[0] = 9;
        assertEquals(1, message.bytes()[0]);
    }

    /**
     * Exercises the separated service contracts without initializing a game runtime.
     */
    @Test
    void publicServiceContractsWorkWithoutRuntimeBootstrap() {
        var schema = Map.of("ready", new ReplicatedState.Definition(
                ReplicatedState.Type.BOOLEAN,
                ReplicatedState.Visibility.OWNER, true, 1));
        try (StateReplication replication =
                     new DefaultStateReplication(3, 1024, 3)) {
            var state = replication.createPlayer("alice", schema);
            var owner = new ReplicatedState.Audience("alice", false, false);
            var outsider = new ReplicatedState.Audience("bob", false, false);
            try (var subscription = state.subscribe("alice")) {
                assertEquals(0, subscription.snapshot(owner).revision());
                assertEquals(1, state.updateClient(owner, Map.of("ready", true), 0));
                assertEquals(Boolean.TRUE, subscription.poll(owner).values().get("ready"));
                assertTrue(state.snapshot(outsider).values().isEmpty());
            }
            replication.removePlayer("alice");
            assertEquals(null, replication.player("alice"));
        }
        try (RoomDirectory directory =
                     new DefaultRoomDirectory(Set.of(), 2, 2)) {
            var room = new RoomSummarySource() {
                @Override public long getId() { return 1; }
                @Override public String getName() { return "Lobby"; }
                @Override public int getMaxParticipants() { return 4; }
                @Override public int getSnapshotParticipantCount() { return 1; }
                @Override public boolean isActivated() { return true; }
            };
            try (var subscription = directory.subscribe("alice", "lobby")) {
                directory.publish(room, "lobby", "test", "ready", Map.of());
                var page = directory.query(RoomDirectory.Query.group("lobby"));
                assertEquals(1, page.total());
                assertEquals(3, page.rooms().getFirst().availableSlots());
                assertEquals(RoomDirectory.Kind.ADD, subscription.poll().kind());
                directory.remove(1);
                assertEquals(RoomDirectory.Kind.REMOVE, subscription.poll().kind());
            }
        }
    }

    /**
     * Verifies that consumer contracts load without the provider-specific connection I/O surface.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void publicEntitiesAndConnectionOwnStableContracts() throws Exception {
        for (String method : List.of("fetchSocketChannel", "fetchWebSocketChannel", "fetchMessageConnection", "fetchDatagramChannel",
                "fetchOutboundQueue", "configureConnectionManager", "enqueueInbound",
                "getPacketReadState", "attachReliableStreamRegistration",
                "setName", "setAssociatedToPlayer", "transitionAssociatedState",
                "associatePlayer", "beginPlayerAssociationClose", "prepareForReplacement",
                "markCloseAfterPendingWrite", "tryQueueInitialConnectionRequest",
                "setDatagramRemoteAddress", "setLastReadTime", "setLastReliableReadTime",
                "setLastWriteTime", "addReadBytes", "addWrittenBytes", "increaseReadMessages",
                "addDroppedPackets", "configureMaxIdleTimeInSeconds", "activate", "remove")) {
            assertFalse(Arrays.stream(ReliableConnection.class.getMethods())
                    .anyMatch(candidate -> candidate.getName().equals(method)), method);
        }
        assertEquals(TransportKind.class, ReliableConnection.class.getMethod("getTransportKind").getReturnType());
        assertEquals(Set.of("UNKNOWN", "STREAM", "MESSAGE", "DATAGRAM"),
                Arrays.stream(TransportKind.values()).map(Enum::name).collect(Collectors.toSet()));
        for (String retired : List.of("getTransportType", "isTcp", "isWebSocket", "containsUdp",
                "isStagedTcp", "hasManagedStream", "getUdpConveyId", "getSocketRemoteAddress")) {
            assertFalse(Arrays.stream(ReliableConnection.class.getMethods())
                    .anyMatch(method -> method.getName().equals(retired)), retired);
        }
        assertThrows(NoSuchMethodException.class, () -> Player.class
                .getMethod("setConnection", ReliableConnection.class));
        assertThrows(NoSuchMethodException.class, () -> Player.class
                .getMethod("compareAndSetIncarnation", PlayerIncarnation.class, PlayerIncarnation.class));
        assertFalse(Arrays.stream(Room.class.getMethods())
                .anyMatch(method -> method.getName().equals("configureMembership")));
        assertEquals(DatagramConnection.class, ManagedConnection.class
                .getMethod("attachDatagram", DatagramSender.class, int.class, SocketAddress.class).getReturnType());
        ReliableConnection connection = new ManagedConnection();
        assertTrue(connection instanceof ManagedConnection);
        assertTrue(connection == ManagedConnection.require(connection));
        ReliableConnection metadataOnly = Mockito.mock(ReliableConnection.class);
        assertThrows(IllegalArgumentException.class,
                () -> ManagedConnection.require(metadataOnly));
    }

    /**
     * Rejects metadata-only implementations before publishing a connection or connection owner.
     */
    @Test
    void ownershipRequiresManagedCapabilitiesBeforeMutation() {
        var connection = new ManagedConnection();
        var context = ManagedConnection.require(connection);
        var metadataPlayer = Mockito.mock(Player.class);
        Mockito.when(metadataPlayer.getIdentity()).thenReturn("metadata-only");
        assertThrows(IllegalArgumentException.class, () -> context.associatePlayer(metadataPlayer));
        assertTrue(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.NONE));
        var manager = new PlayerLifecycleManager();
        assertThrows(IllegalArgumentException.class, () -> manager.login(metadataPlayer, null, null));
        assertTrue(manager.find("metadata-only").isEmpty());
        var player = new DefaultPlayer("managed");
        ReliableConnection metadataConnection = Mockito.mock(ReliableConnection.class);
        assertThrows(IllegalArgumentException.class, () -> player.setConnection(metadataConnection));
        assertTrue(player.getConnection().isEmpty());
        assertTrue(context.associatePlayer(player));
        assertTrue(player.getConnection().orElseThrow() == connection);
        assertTrue(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE));
        assertTrue(PlayerOwnership.require(player) == player);
        assertTrue(ConnectionOwnership.require(connection) == connection);
        manager.shutdown(List.of(player));
    }

    /**
     * Verifies the actual Maven-resolved classpath excludes the retired shared artifact and deferred providers.
     */
    @Test
    void noDeferredNettyProtocolsOnRuntimeClasspath() {
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        assertFalse(Arrays.stream(classpath.split(Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).getFileName().toString().toLowerCase(Locale.ROOT))
                .anyMatch(name -> name.startsWith("tenio-common-")), "Retired Common artifact on runtime classpath");
        var resolved = Arrays.stream(classpath.split(
                        Pattern.quote(File.pathSeparator)))
                .map(entry -> Path.of(entry).getFileName().toString().toLowerCase(Locale.ROOT))
                .filter(name -> name.startsWith("netty-")).toList();
        assertTrue(resolved.stream().anyMatch(name -> name.startsWith("netty-codec-http-")));
        assertTrue(resolved.stream().anyMatch(name -> name.startsWith("netty-transport-")));
        for (String name : resolved) {
            assertFalse(name.startsWith("netty-all-") || name.contains("quic")
                    || name.contains("http3") || name.contains("webtransport"), name);
        }
    }

    /**
     * Enforces neutral transport vocabulary and network-channel ownership in published source modules.
     *
     * @throws IOException if a source file cannot be inspected
     */
    private static void assertProviderNeutralSources() throws IOException {
        var providerNames = Pattern.compile(
                "(?i:\\b(?:tcp|udp|websocket|web[_ -]socket|quic|webtransport|kcp|netty)\\b)"
                        + "|(?:TCP|UDP|Tcp|Udp|WebSocket|webSocket|WebTransport|webTransport|Netty|Quic|Kcp)"
                        + "|(?:QUIC(?!K)|KCP)|\\b(?:tcp|udp|quic|kcp|netty|websocket|webtransport)(?=[A-Z_])");
        var nativeChannels = Pattern.compile("java\\.nio\\.channels\\.(?:SocketChannel|ServerSocketChannel|"
                + "DatagramChannel|SelectionKey|Selector|CancelledKeyException)\\b");
        for (String module : List.of("tenio-api", "tenio-services", "tenio-runtime", "tenio-transport-spi")) {
            for (Path source : files(main(module), "")) {
                String content = Files.readString(source, StandardCharsets.UTF_8);
                var providerMatch = providerNames.matcher(content);
                assertFalse(providerMatch.find(), () -> "Provider-specific terminology in " + source);
                assertFalse(nativeChannels.matcher(content).find(), () -> "Native network channel in " + source);
            }
        }
    }

    private static List<Path> files(Path directory, String prefix) throws IOException {
        try (var paths = Files.walk(directory)) {
            return paths.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().startsWith(prefix)
                            && path.getFileName().toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
    }

    private static void compile(String name, List<Path> sources, Path classpath, Path emptySourcePath,
            Path output) throws IOException {
        compile(name, sources, classpath.toString(), emptySourcePath, output);
    }

    private static void compile(String name, List<Path> sources, String classpath, Path emptySourcePath,
            Path output) throws IOException {
        assertFalse(sources.isEmpty(), "No source files selected for " + name);
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "A JDK is required for architecture verification");
        var diagnostics = new StringWriter();
        try (var manager = compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            var units = manager.getJavaFileObjectsFromPaths(sources);
            var options = List.of("-source", "21", "-target", "21", "-proc:none",
                    "-classpath", classpath, "-sourcepath", emptySourcePath.toString(),
                    "-d", output.toString());
            boolean success = Boolean.TRUE.equals(
                    compiler.getTask(diagnostics, manager, null, options, null, units).call());
            assertTrue(success, () -> name + " crossed its dependency boundary:\n" + diagnostics);
        }
    }
}

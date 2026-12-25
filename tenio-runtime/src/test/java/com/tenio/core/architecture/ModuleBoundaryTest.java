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

import com.tenio.core.api.session.Session;
import com.tenio.core.handler.AbstractHandler;
import com.tenio.core.network.Network;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.outbound.ConnectionResponse;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.DrainableTransportConnection;
import com.tenio.core.transport.channel.TransportDrainDeadlineException;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;

import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the independently packaged reactor modules and logical/physical API separation.
 */
class ModuleBoundaryTest {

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

    @Test
    void sessionExposesMetadataButNotOwnershipMutation() throws Exception {
        for (String name : List.of("associate", "transition", "touch")) {
            assertFalse(Arrays.stream(Session.class.getMethods()).anyMatch(method -> method.getName().equals(name)));
        }
        assertNotNull(Session.class.getMethod("putAttribute", String.class, String.class));
        assertNotNull(Session.class.getMethod("removeAttribute", String.class));
        assertFalse(Modifier.isPublic(Class.forName("com.tenio.core.session.internal.DefaultSession").getModifiers()));
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.tenio.core.transport.session.Session"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.tenio.core.transport.session.DefaultSession"));
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("com.tenio.core.transport.session.SessionRegistry"));
    }

    @Test
    void publicResponseAndPhysicalDispatchContractsAreDistinct() throws Exception {
        for (String name : List.of("setRecipientConnection", "setRecipientConnections", "writeThenClose",
                "getRecipientSocketConnections", "getRecipientDatagramConnections",
                "getRecipientWebSocketConnections", "getNonConnectionRecipientPlayers")) {
            assertFalse(Arrays.stream(Response.class.getMethods()).anyMatch(method -> method.getName().equals(name)));
        }
        for (String name : List.of("setRecipientPlayer", "setRecipientPlayers", "setRecipientSession",
                "setRecipientSessions", "getRecipientSessions")) {
            assertFalse(Arrays.stream(ConnectionResponse.class.getMethods())
                    .anyMatch(method -> method.getName().equals(name)));
        }
        assertEquals(Response.class, Response.class.getMethod("setRecipientSession", Session.class).getReturnType());
        assertEquals(ConnectionResponse.class,
                ConnectionResponse.class.getMethod("setRecipientConnection", Connection.class).getReturnType());
        assertNotNull(Network.class.getMethod("write", OutboundDispatch.class, boolean.class));
        assertThrows(NoSuchMethodException.class,
                () -> Network.class.getMethod("write", Response.class, boolean.class));
        assertFalse(Response.class.isAssignableFrom(OutboundDispatch.class));
        assertEquals(Response.class, AbstractHandler.class.getDeclaredMethod("response").getReturnType());
        assertEquals(ConnectionResponse.class,
                AbstractHandler.class.getDeclaredMethod("connectionResponse").getReturnType());
        assertTrue(DrainableStreamTransportProvider.class.isAssignableFrom(NioTcpStreamTransportProvider.class));
        assertNotNull(DrainableTransportConnection.class.getMethod("beginDrain", java.time.Duration.class));
        assertTrue(java.net.SocketTimeoutException.class.isAssignableFrom(TransportDrainDeadlineException.class));
        for (String oldType : List.of("com.tenio.core.transport.nio.StagedTcpPacketEndpoint",
                "com.tenio.core.transport.nio.StagedPlayerEndpoint", "com.tenio.core.transport.nio.LocalStagingPilot",
                "com.tenio.core.transport.nio.StagedDrainDeadlineException",
                "com.tenio.core.transport.session.StagedPlayerDirectory",
                "com.tenio.core.transport.protocol.LegacyTcpPacketEncoder",
                "com.tenio.core.transport.protocol.OutboundQueueDispatcher",
                "com.tenio.core.transport.protocol.StreamPacketFramer")) {
            assertThrows(ClassNotFoundException.class, () -> Class.forName(oldType));
        }
    }

    @Test
    void initialModuleCandidatesCompileOnIsolatedClasspaths(@TempDir Path temp) throws IOException {
        Path empty = Files.createDirectory(temp.resolve("empty"));
        Path api = Files.createDirectory(temp.resolve("api"));
        Path session = Files.createDirectory(temp.resolve("session"));
        Path spi = Files.createDirectory(temp.resolve("spi"));
        Path nio = Files.createDirectory(temp.resolve("nio"));
        Path protocol = Files.createDirectory(temp.resolve("protocol"));
        Path staging = Files.createDirectory(temp.resolve("staging"));

        Path common;
        // Resolve paths with URL-to-URI semantics (including Windows drives and spaces).
        try {
            common = Path.of(com.tenio.common.data.DataCollection.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        } catch (java.net.URISyntaxException failure) {
            throw new IOException("Cannot resolve TenIO Common artifact", failure);
        }
        compile("public API", files(main("tenio-api"), ""), common, empty, api);
        String serviceClasspath = String.join(java.io.File.pathSeparator, api.toString(), common.toString());
        compile("services without runtime or transport providers", files(main("tenio-services"), ""),
                serviceClasspath, empty, session);

        List<Path> spiSources = new ArrayList<>();
        for (String part : List.of("api", "capability", "channel", "configuration")) {
            spiSources.addAll(files(main("tenio-transport-spi").resolve("transport").resolve(part), ""));
        }
        compile("transport SPI", spiSources, empty, empty, spi);
        compile("NIO provider", files(main("tenio-transport-nio").resolve("transport/nio"), ""), spi, empty, nio);
        compile("stream protocol", files(main("tenio-runtime").resolve("transport/protocol"), ""), spi, empty, protocol);
        String stagingClasspath = String.join(java.io.File.pathSeparator,
                api.toString(), common.toString(), session.toString(), spi.toString(), protocol.toString());
        compile("staging orchestration", files(main("tenio-runtime").resolve("transport/staging"), ""),
                stagingClasspath, empty, staging);

        Path websocket = Files.createDirectory(temp.resolve("websocket"));
        Path http = Files.createDirectory(temp.resolve("http"));
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        String external = Arrays.stream(classpath.split(
                        java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().normalize())
                .filter(entry -> Files.isRegularFile(entry) && entry.toString().endsWith(".jar"))
                .filter(entry -> !entry.startsWith(REACTOR))
                .map(Path::toString)
                .collect(java.util.stream.Collectors.joining(java.io.File.pathSeparator));
        // No runtime classes or source path may satisfy a dependency of either listener.
        compile("WebSocket listener and connection adapter",
                files(main("tenio-transport-websocket"), ""),
                String.join(java.io.File.pathSeparator, spi.toString(), external), empty, websocket);
        compile("HTTP listener and servlet mapping", files(main("tenio-http"), ""),
                external, empty, http);
    }

    /**
     * Compiles the public application examples using the same framework dependencies as an application.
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
                        java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().normalize())
                .filter(entry -> !entry.equals(testClasses))
                .map(Path::toString)
                .collect(java.util.stream.Collectors.joining(java.io.File.pathSeparator));
        Path empty = Files.createDirectory(temp.resolve("empty"));
        Path output = Files.createDirectory(temp.resolve("examples"));
        compile("public application examples", sources, applicationClasspath, empty, output);
    }

    /**
     * Confirms the reactor puts each representative type in its owning module output.
     */
    @Test
    void classesLoadFromSeparateReactorOutputs() throws Exception {
        var moduleTypes = java.util.Map.of(
                "tenio-api", Session.class,
                "tenio-services", com.tenio.core.session.internal.SessionRegistry.class,
                "tenio-transport-spi", DrainableTransportConnection.class,
                "tenio-transport-nio", NioTcpStreamTransportProvider.class,
                "tenio-transport-websocket", com.tenio.core.transport.netty.NettyWebSocketServer.class,
                "tenio-http", com.tenio.core.network.jetty.engine.JettyHttpServer.class,
                "tenio-runtime", Network.class);
        for (var entry : moduleTypes.entrySet()) {
            Path origin = Path.of(entry.getValue().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toAbsolutePath().normalize();
            Path target = modulePath(entry.getKey()).resolve("target");
            assertTrue(origin.startsWith(target), () -> entry.getKey() + " loaded outside its module output");
        }
        Path datagramOrigin = Path.of(com.tenio.core.transport.nio.NioDatagramServer.class
                .getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath().normalize();
        assertTrue(datagramOrigin.startsWith(modulePath("tenio-transport-nio").resolve("target")));
        for (Class<?> internal : List.of(com.tenio.core.transport.protocol.ReliablePacketStream.class,
                com.tenio.core.transport.staging.LocalStagingPilot.class,
                com.tenio.core.network.entity.connection.internal.ConnectionContext.class)) {
            assertTrue(Path.of(internal.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-runtime").resolve("target")));
        }
        for (Class<?> contract : List.of(com.tenio.core.entity.Player.class,
                com.tenio.core.entity.Room.class, com.tenio.core.entity.Channel.class,
                com.tenio.core.entity.RoomMembership.class, Connection.class,
                com.tenio.core.api.ServerApi.class, Response.class, ConnectionResponse.class,
                com.tenio.core.entity.setting.InitialRoomSetting.class,
                com.tenio.core.entity.setting.strategy.implement.DefaultRoomCredentialValidatedStrategy.class,
                com.tenio.core.entity.setting.strategy.implement.DefaultRoomPlayerSlotGeneratedStrategy.class,
                com.tenio.core.recovery.RecoveryManager.class, com.tenio.core.recovery.RecoveryPolicy.class,
                com.tenio.core.handler.event.EventPlayerLogin.class,
                com.tenio.core.handler.event.EventPlayerConnectionReplacing.class,
                com.tenio.core.entity.replication.ReplicatedState.class,
                com.tenio.core.entity.replication.StateReplication.class,
                com.tenio.core.entity.discovery.RoomDirectory.class,
                com.tenio.core.command.client.ExecutionMode.class,
                com.tenio.core.bootstrap.annotation.ClientCommand.class)) {
            assertTrue(Path.of(contract.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-api").resolve("target")));
        }
        for (Class<?> service : List.of(com.tenio.core.entity.implement.DefaultPlayer.class,
                com.tenio.core.entity.implement.DefaultRoom.class,
                com.tenio.core.entity.internal.ConnectionOwnership.class,
                com.tenio.core.entity.internal.PlayerOwnership.class,
                com.tenio.core.recovery.DefaultRecoveryManager.class,
                com.tenio.core.entity.replication.implement.DefaultStateReplication.class,
                com.tenio.core.entity.replication.implement.DefaultReplicatedState.class,
                com.tenio.core.entity.discovery.implement.DefaultRoomDirectory.class,
                com.tenio.core.command.client.CommandDispatcher.class,
                com.tenio.core.admin.PerformanceHistory.class)) {
            assertTrue(Path.of(service.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize().startsWith(modulePath("tenio-services").resolve("target")));
        }
        // Preserve the actual Maven-resolved test classpath locally so the post-package
        // standalone check can replace every reactor output with its exact JAR.
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        String absoluteClasspath = Arrays.stream(classpath.split(
                        java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .map(entry -> Path.of(entry).toAbsolutePath().normalize().toString())
                .collect(java.util.stream.Collectors.joining(java.io.File.pathSeparator));
        Path receipt = REACTOR.resolve("tenio-runtime/target/standalone-test-classpath.txt");
        Files.writeString(receipt, absoluteClasspath, StandardCharsets.UTF_8);
    }

    /**
     * Verifies that application recovery and server operations use public contracts, not concrete services.
     */
    @Test
    void publicServerOperationsAndRecoveryUseContracts() throws Exception {
        assertTrue(com.tenio.core.recovery.RecoveryManager.class.isInterface());
        assertTrue(com.tenio.core.recovery.RecoveryManager.class
                .isAssignableFrom(com.tenio.core.recovery.DefaultRecoveryManager.class));
        assertEquals(com.tenio.core.recovery.RecoveryManager.class,
                com.tenio.core.api.ServerApi.class.getMethod("getRecoveryManager").getReturnType());
        assertEquals(com.tenio.core.entity.setting.InitialRoomSetting.class,
                com.tenio.core.entity.setting.InitialRoomSetting.Builder.class.getMethod("build").getReturnType());
        assertTrue(com.tenio.core.handler.event.EventPlayerConnectionReplacing.class.isInterface());
        byte[] bytes = {1, 2};
        var message = new com.tenio.core.recovery.RecoveryManager.Message(
                1L, com.tenio.common.data.DataType.values()[0], bytes, 0L);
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
        var schema = java.util.Map.of("ready", new com.tenio.core.entity.replication.ReplicatedState.Definition(
                com.tenio.core.entity.replication.ReplicatedState.Type.BOOLEAN,
                com.tenio.core.entity.replication.ReplicatedState.Visibility.OWNER, true, 1));
        try (com.tenio.core.entity.replication.StateReplication replication =
                     new com.tenio.core.entity.replication.implement.DefaultStateReplication(3, 1024, 3)) {
            var state = replication.createPlayer("alice", schema);
            var owner = new com.tenio.core.entity.replication.ReplicatedState.Audience("alice", false, false);
            var outsider = new com.tenio.core.entity.replication.ReplicatedState.Audience("bob", false, false);
            try (var subscription = state.subscribe("alice")) {
                assertEquals(0, subscription.snapshot(owner).revision());
                assertEquals(1, state.updateClient(owner, java.util.Map.of("ready", true), 0));
                assertEquals(Boolean.TRUE, subscription.poll(owner).values().get("ready"));
                assertTrue(state.snapshot(outsider).values().isEmpty());
            }
            replication.removePlayer("alice");
            assertEquals(null, replication.player("alice"));
        }
        try (com.tenio.core.entity.discovery.RoomDirectory directory =
                     new com.tenio.core.entity.discovery.implement.DefaultRoomDirectory(java.util.Set.of(), 2, 2)) {
            var room = new com.tenio.core.entity.discovery.RoomSummarySource() {
                @Override public long getId() { return 1; }
                @Override public String getName() { return "Lobby"; }
                @Override public int getMaxParticipants() { return 4; }
                @Override public int getSnapshotParticipantCount() { return 1; }
                @Override public boolean isActivated() { return true; }
            };
            try (var subscription = directory.subscribe("alice", "lobby")) {
                directory.publish(room, "lobby", "test", "ready", java.util.Map.of());
                var page = directory.query(com.tenio.core.entity.discovery.RoomDirectory.Query.group("lobby"));
                assertEquals(1, page.total());
                assertEquals(3, page.rooms().getFirst().availableSlots());
                assertEquals(com.tenio.core.entity.discovery.RoomDirectory.Kind.ADD, subscription.poll().kind());
                directory.remove(1);
                assertEquals(com.tenio.core.entity.discovery.RoomDirectory.Kind.REMOVE, subscription.poll().kind());
            }
        }
    }

    /**
     * Verifies that consumer contracts load without the provider-specific connection I/O surface.
     */
    @Test
    void publicEntitiesAndConnectionOwnStableContracts() throws Exception {
        for (String method : List.of("fetchSocketChannel", "fetchWebSocketChannel", "fetchDatagramChannel",
                "fetchOutboundQueue", "configureConnectionManager", "enqueueInbound",
                "getPacketReadState", "attachReliableStreamRegistration",
                "setName", "setAssociatedToPlayer", "transitionAssociatedState",
                "associatePlayer", "beginPlayerAssociationClose", "prepareForReplacement",
                "markCloseAfterPendingWrite", "tryQueueInitialConnectionRequest",
                "setDatagramRemoteAddress", "setLastReadTime", "setLastReliableReadTime",
                "setLastWriteTime", "addReadBytes", "addWrittenBytes", "increaseReadMessages",
                "addDroppedPackets", "configureMaxIdleTimeInSeconds", "activate", "remove")) {
            assertFalse(Arrays.stream(Connection.class.getMethods())
                    .anyMatch(candidate -> candidate.getName().equals(method)), method);
        }
        assertThrows(NoSuchMethodException.class, () -> com.tenio.core.entity.Player.class
                .getMethod("setConnection", Connection.class));
        assertThrows(NoSuchMethodException.class, () -> com.tenio.core.entity.Player.class
                .getMethod("compareAndSetSession", Session.class, Session.class));
        assertNotNull(com.tenio.core.entity.Room.class.getMethod("configureMembership",
                com.tenio.core.entity.RoomMembership.class));
        assertTrue(com.tenio.core.entity.RoomMembership.class.isAssignableFrom(
                com.tenio.core.entity.manager.PlayerManager.class));
        assertEquals(com.tenio.core.transport.channel.DatagramSender.class,
                com.tenio.core.network.entity.connection.internal.ConnectionContext.class
                        .getMethod("fetchDatagramChannel").getReturnType());
        Connection connection = com.tenio.core.network.entity.connection.implement.ConnectionImpl.newInstance();
        assertTrue(connection instanceof com.tenio.core.network.entity.connection.internal.ConnectionContext);
        assertTrue(connection == com.tenio.core.network.entity.connection.internal.ConnectionContext.require(connection));
        Connection metadataOnly = org.mockito.Mockito.mock(Connection.class);
        assertThrows(IllegalArgumentException.class,
                () -> com.tenio.core.network.entity.connection.internal.ConnectionContext.require(metadataOnly));
    }

    /**
     * Rejects metadata-only implementations before publishing a connection or session owner.
     */
    @Test
    void ownershipRequiresManagedCapabilitiesBeforeMutation() {
        var connection = com.tenio.core.network.entity.connection.implement.ConnectionImpl.newInstance();
        var context = com.tenio.core.network.entity.connection.internal.ConnectionContext.require(connection);
        var metadataPlayer = org.mockito.Mockito.mock(com.tenio.core.entity.Player.class);
        org.mockito.Mockito.when(metadataPlayer.getIdentity()).thenReturn("metadata-only");
        assertThrows(IllegalArgumentException.class, () -> context.associatePlayer(metadataPlayer));
        assertTrue(connection.isAssociatedToPlayer(Connection.AssociatedState.NONE));
        var manager = new com.tenio.core.server.session.SessionManager();
        assertThrows(IllegalArgumentException.class, () -> manager.login(metadataPlayer, null, null));
        assertTrue(manager.find("metadata-only").isEmpty());
        var player = new com.tenio.core.entity.implement.DefaultPlayer("managed");
        Connection metadataConnection = org.mockito.Mockito.mock(Connection.class);
        assertThrows(IllegalArgumentException.class, () -> player.setConnection(metadataConnection));
        assertTrue(player.getConnection().isEmpty());
        assertTrue(context.associatePlayer(player));
        assertTrue(player.getConnection().orElseThrow() == connection);
        assertTrue(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE));
        assertTrue(com.tenio.core.entity.internal.PlayerOwnership.require(player) == player);
        assertTrue(com.tenio.core.entity.internal.ConnectionOwnership.require(connection) == connection);
        manager.shutdown();
    }

    /**
     * Verifies the actual Maven-resolved classpath excludes modules deferred to 2.1.0.
     */
    @Test
    void noDeferredNettyProtocolsOnRuntimeClasspath() {
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var resolved = Arrays.stream(classpath.split(
                        java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .map(entry -> Path.of(entry).getFileName().toString().toLowerCase(Locale.ROOT))
                .filter(name -> name.startsWith("netty-")).toList();
        assertTrue(resolved.stream().anyMatch(name -> name.startsWith("netty-codec-http-")));
        assertTrue(resolved.stream().anyMatch(name -> name.startsWith("netty-transport-")));
        for (String name : resolved) {
            assertFalse(name.startsWith("netty-all-") || name.contains("quic")
                    || name.contains("http3") || name.contains("webtransport"), name);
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

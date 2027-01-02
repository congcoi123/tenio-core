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

import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.configuration.HttpServiceConfiguration;
import com.tenio.core.http.HttpService;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.http.HttpServiceProviders;
import com.tenio.core.http.response.ApiResponse;
import com.tenio.core.http.response.NoContent;
import com.tenio.core.network.jetty.JettyHttpProvider;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import com.tenio.common.data.DataCollection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.implement.DefaultRoom;
import com.tenio.core.entity.internal.ConnectionOwnership;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.handler.event.EventPlayerConnectionReplacing;
import com.tenio.core.handler.event.EventConnectionEstablishedResult;
import com.tenio.core.handler.event.EventPlayerRequestRejected;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.handler.event.EventWriteMessageToConnection;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.service.admission.BoundedAdmission;
import com.tenio.core.network.Network;
import com.tenio.core.network.StreamEndpoint;
import com.tenio.core.network.codec.encoder.StreamPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.ConnectionResponse;
import com.tenio.core.network.entity.outbound.Response;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.jetty.JettyHttp;
import com.tenio.core.network.ingress.implement.StreamIngress;
import com.tenio.core.recovery.DefaultRecoveryManager;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.server.Server;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import com.tenio.core.transport.api.TransportProvider;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.configuration.TransportConfigurationSchemas;
import com.tenio.core.transport.netty.NettyMessageListenerProvider;
import com.tenio.core.transport.netty.NettyWebSocketServer;
import com.tenio.core.transport.nio.NioDatagramListenerProvider;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.protocol.ReliablePacketStream;
import com.tenio.core.transport.staging.StreamPacketEndpoint;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.DatagramConnection;
import com.tenio.core.network.entity.connection.StreamConnection;
import com.tenio.core.network.entity.connection.MessageConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection.DatagramRoute;
import java.util.stream.Collectors;

/**
 * Executes selected real standalone subprocess tests against the exact packaged runtime and leaves.
 *
 * @since 2.0.0
 */
public final class PackagedStandaloneGate {

    /**
     * Expected number of packaged standalone acceptance checks.
     */
    private static final long EXPECTED_TESTS = 18L;

    private PackagedStandaloneGate() {
    }

    /**
     * Confirms that framework classes load from the selected reactor JARs and runs standalone
     * launch, profile selection, existing transports and cross-transport recovery tests.
     *
     * @param args repository root and candidate Maven version
     * @throws Exception if artifact origin or standalone execution cannot be established
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("Expected reactor root and version");
        }
        Path reactor = Path.of(args[0]).toAbsolutePath().normalize();
        String version = args[1];
        var origins = Map.of(
                "tenio-foundation", DataCollection.class,
                "tenio-api", Player.class,
                "tenio-services", PlayerIncarnationRegistry.class,
                "tenio-transport-spi", TransportProvider.class,
                "tenio-transport-nio", NioTcpStreamTransportProvider.class,
                "tenio-transport-websocket", NettyWebSocketServer.class,
                "tenio-http", JettyHttp.class,
                "tenio-runtime", Network.class);
        for (var entry : origins.entrySet()) {
            Path module = entry.getKey().startsWith("tenio-transport-")
                    ? reactor.resolve("tenio-transport").resolve(entry.getKey()) : reactor.resolve(entry.getKey());
            Path expected = module.resolve("target")
                    .resolve(entry.getKey() + "-" + version + ".jar").toRealPath();
            Path actual = Path.of(entry.getValue().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toRealPath();
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Wrong packaged module origin: " + entry.getKey());
            }
        }

        var factories = TransportProviders.discover(
                PackagedStandaloneGate.class.getClassLoader());
        var nio = TransportProviders.requireDrainableStream(factories, "nio-tcp");
        if (factories.providers().size() != 1
                || !nio.getClass().equals(NioTcpStreamTransportProvider.class)) {
            throw new IllegalStateException("Packaged Core stream provider discovery failed");
        }
        var datagrams = TransportProviders.discoverDatagrams(
                PackagedStandaloneGate.class.getClassLoader());
        if (!datagrams.keySet().equals(Set.of("nio-udp"))
                || datagrams.get("nio-udp").getClass()
                    != NioDatagramListenerProvider.class) {
            throw new IllegalStateException("Packaged Core datagram provider discovery failed");
        }
        var messages = TransportProviders.discoverMessages(PackagedStandaloneGate.class.getClassLoader());
        if (!messages.keySet().equals(Set.of("netty-websocket"))
                || messages.get("netty-websocket").getClass() != NettyMessageListenerProvider.class
                || !NettyMessageListenerProvider.class.getProtectionDomain().getCodeSource().getLocation()
                    .equals(NettyWebSocketServer.class.getProtectionDomain().getCodeSource().getLocation())) {
            throw new IllegalStateException("Packaged Core message provider discovery failed");
        }
        Path nioJar = reactor.resolve("tenio-transport/tenio-transport-nio/target")
                .resolve("tenio-transport-nio-" + version + ".jar").toRealPath();
        Path datagramOrigin = Path.of(datagrams.get("nio-udp").getClass().getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toRealPath();
        if (!nioJar.equals(datagramOrigin)) {
            throw new IllegalStateException("Datagram provider loaded outside its module JAR");
        }
        var schemas = TransportConfigurationSchemas.discover(
                PackagedStandaloneGate.class.getClassLoader());
        var schemaModules = Map.of("nio-tcp", "tenio-transport-nio", "nio-udp", "tenio-transport-nio",
                "netty-websocket", "tenio-transport-websocket");
        if (!schemas.keySet().equals(schemaModules.keySet())) {
            throw new IllegalStateException("Missing, additional or ambiguous packaged transport schemas");
        }
        for (var entry : schemaModules.entrySet()) {
            Path expected = reactor.resolve("tenio-transport").resolve(entry.getValue()).resolve("target")
                    .resolve(entry.getValue() + "-" + version + ".jar").toRealPath();
            Path actual = Path.of(schemas.get(entry.getKey()).getClass().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toRealPath();
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Packaged schema loaded from wrong artifact: " + entry.getKey());
            }
        }

        Path runtimeJar = reactor.resolve("tenio-runtime/target/tenio-runtime-" + version + ".jar").toRealPath();
        if (!runtimeJar.equals(Path.of(StreamIngress.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).toRealPath())
                || Arrays.stream(ManagedConnection.class.getMethods()).anyMatch(method ->
                    Set.of("configureSocketChannel", "fetchSocketChannel", "fectchSocketSelectionKey",
                        "attachReliableStreamRegistration").contains(method.getName()))
                || Arrays.stream(ConnectionManager.class.getMethods()).anyMatch(method ->
                    Set.of("createSocketConnection", "getConnectionBySocket", "removeConnectionBySocket")
                        .contains(method.getName()))) {
            throw new IllegalStateException("Native stream bridge still reachable from packaged runtime");
        }
        try (var jar = new JarFile(runtimeJar.toFile())) {
            if (jar.stream().anyMatch(entry -> (entry.getName().startsWith("com/tenio/core/network/netty/")
                    || entry.getName().startsWith("com/tenio/core/handler/event/EventSocketConnectionRefused")
                    || entry.getName().startsWith("com/tenio/core/handler/event/EventMessageConnectionRefused")
                    || entry.getName().startsWith("com/tenio/core/handler/event/EventWebSocketConnectionRefused")
                    || entry.getName().startsWith("com/tenio/core/transport/legacy/LegacyTransportAdapter")
                    || entry.getName().startsWith("com/tenio/core/transport/legacy/ServiceLegacyTransportAdapter"))
                    && entry.getName().endsWith(".class"))) {
                throw new IllegalStateException("Retired message bridge still packaged");
            }
            if (jar.getJarEntry("com/tenio/core/network/utility/SocketUtility.class") != null
                    || jar.stream().anyMatch(entry -> entry.getName()
                        .startsWith("com/tenio/core/network/zero/fixture/"))) {
                throw new IllegalStateException("Historical native socket fixture still packaged");
            }
            for (String engine : List.of("ZeroSocket", "ZeroSocketImpl",
                    "engine/ZeroAcceptor", "engine/ZeroReader", "engine/ZeroWriter", "engine/ZeroEngine",
                    "engine/acceptor/AcceptorHandler", "engine/implement/AbstractZeroEngine",
                    "engine/implement/ZeroAcceptorImpl", "engine/implement/ZeroReaderImpl",
                    "engine/implement/ZeroWriterImpl", "engine/listener/ZeroReaderListener",
                    "engine/manager/ConnectionTicketsQueueManager", "engine/reader/SocketReaderHandler",
                    "engine/reader/DatagramReaderHandler", "engine/writer/WriterHandler",
                    "engine/writer/implement/AbstractWriterHandler", "engine/writer/implement/SocketWriterHandler",
                    "engine/writer/implement/DatagramWriterHandler", "handler/SocketIoHandler",
                    "handler/implement/SocketIoHandlerImpl")) {
                if (jar.getJarEntry("com/tenio/core/network/zero/" + engine + ".class") != null) {
                    throw new IllegalStateException("Retired socket engine still packaged: " + engine);
                }
            }
        }
        try (var jar = new JarFile(runtimeJar.toFile())) {
            for (String fixture : List.of("transport/staging/LocalStagingPilot", "transport/staging/StagedPlayerEndpoint",
                    "transport/staging/StagedPlayerDirectory", "network/configuration/SocketConfiguration",
                    "network/configuration/SocketConfigurationType",
                    "network/entity/connection/implement/SlowQueueWarning",
                    "network/entity/connection/implement/HistoricalOutboundWarnings")) {
                if (jar.getJarEntry("com/tenio/core/" + fixture + ".class") != null) {
                    throw new IllegalStateException("Historical fixture escaped into runtime: " + fixture);
                }
            }
        }
        for (Class<?> internal : List.of(ReliablePacketStream.class, StreamPacketEndpoint.class,
                ManagedConnection.class, OutboundDispatch.class,
                Class.forName("com.tenio.core.network.OutboundRouter"))) {
            Path actual = Path.of(internal.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
            if (!runtimeJar.equals(actual)) {
                throw new IllegalStateException("Runtime package loaded outside its JAR: " + internal.getName());
            }
        }
        if (Player.class.getClassLoader().getResource("com/tenio/core/manager/Manager.class") != null) {
            throw new IllegalStateException("Retired Manager marker still packaged");
        }
        var entityOrigins = Map.ofEntries(
                Map.entry(Player.class, "tenio-api"),
                Map.entry(Room.class, "tenio-api"),
                Map.entry(Connection.class, "tenio-api"),
                Map.entry(ReliableConnection.class, "tenio-api"),
                Map.entry(StreamConnection.class, "tenio-api"),
                Map.entry(MessageConnection.class, "tenio-api"),
                Map.entry(DatagramConnection.class, "tenio-api"),
                Map.entry(DatagramRoute.class, "tenio-runtime"),
                Map.entry(ServerApi.class, "tenio-api"),
                Map.entry(Response.class, "tenio-api"),
                Map.entry(EventPlayerConnectionReplacing.class, "tenio-api"),
                Map.entry(EventConnectionEstablishedResult.class, "tenio-api"),
                Map.entry(EventPlayerRequestRejected.class, "tenio-api"),
                Map.entry(PlayerRequestRejectionReason.class, "tenio-api"),
                Map.entry(ConnectionAdmission.class, "tenio-api"),
                Map.entry(EventWriteMessageToConnection.class, "tenio-api"),
                Map.entry(ConnectionRefusal.class, "tenio-api"),
                Map.entry(Packet.class, "tenio-api"),
                Map.entry(BoundedAdmission.class, "tenio-services"),
                Map.entry(RecoveryManager.class, "tenio-api"),
                Map.entry(DefaultRecoveryManager.class, "tenio-services"),
                Map.entry(DefaultPlayer.class, "tenio-services"),
                Map.entry(DefaultRoom.class, "tenio-services"),
                Map.entry(PlayerOwnership.class, "tenio-services"),
                Map.entry(ConnectionOwnership.class, "tenio-services"));
        for (var entry : entityOrigins.entrySet()) {
            Path expected = reactor.resolve(entry.getValue() + "/target/" + entry.getValue()
                    + "-" + version + ".jar").toRealPath();
            Path actual = Path.of(entry.getKey().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toRealPath();
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Wrong packaged entity origin: " + entry.getKey().getName());
            }
        }
        for (String retired : List.of("com.tenio.core.api.session.Session",
                "com.tenio.core.server.session.SessionManager",
                "com.tenio.core.session.internal.SessionRegistry",
                "com.tenio.core.session.internal.DefaultSession")) {
            try {
                Class.forName(retired);
                throw new IllegalStateException("Retired lifecycle type: " + retired);
            } catch (ClassNotFoundException expected) {
                // The old public lifecycle and implementation types are absent.
            }
        }
        if (Arrays.stream(Player.class.getMethods()).anyMatch(method ->
                Set.of("getSession", "getIncarnation", "compareAndSetIncarnation").contains(method.getName()))
                || Arrays.stream(Response.class.getMethods()).anyMatch(method ->
                Set.of("setRecipientSession", "setRecipientSessions", "getRecipientSessions",
                        "prioritizedUdp", "onlyUdp").contains(method.getName()))
                || Arrays.stream(ConnectionResponse.class.getMethods()).anyMatch(method ->
                Set.of("prioritizedUdp", "onlyUdp").contains(method.getName()))
                || Response.class.getMethod("route", DeliveryRoute.class).getReturnType() != Response.class
                || ConnectionResponse.class.getMethod("route", DeliveryRoute.class).getReturnType()
                    != ConnectionResponse.class
                || PlayerIncarnation.class.getProtectionDomain().getCodeSource().getLocation()
                    .equals(Player.class.getProtectionDomain().getCodeSource().getLocation())) {
            throw new IllegalStateException("Unexpected packaged Player lifecycle or route API");
        }

        if (ReliableConnection.class.getMethod("hasReliableRoute").getReturnType() != boolean.class
                || !Connection.class.isAssignableFrom(ReliableConnection.class)
                || !ReliableConnection.class.isAssignableFrom(StreamConnection.class)
                || !ReliableConnection.class.isAssignableFrom(MessageConnection.class)
                || !Connection.class.isAssignableFrom(DatagramConnection.class)
                || ReliableConnection.class.isAssignableFrom(DatagramConnection.class)
                || !Set.of("getId", "getTransportKind", "getRemoteAddress", "isActivated").equals(
                    Arrays.stream(Connection.class.getDeclaredMethods()).map(method -> method.getName())
                        .collect(Collectors.toSet()))
                || Arrays.stream(ReliableConnection.class.getMethods()).anyMatch(method ->
                    Set.of("hasDatagramRoute", "hasDatagramAssociation", "getDatagramConveyId",
                        "getDatagramRemoteAddress", "isStream", "isMessage").contains(method.getName()))
                || Arrays.stream(OutboundDispatch.class.getMethods()).anyMatch(method ->
                    Set.of("getRecipientSocketConnections", "getRecipientWebSocketConnections")
                        .contains(method.getName()))) {
            throw new IllegalStateException("Unexpected packaged outbound ownership API");
        }
        OutboundDispatch.class.getMethod("getRecipientReliableConnections");
        OutboundDispatch.class.getMethod("getRecipientDatagramConnections");

        Path apiJar = reactor.resolve("tenio-api/target/tenio-api-" + version + ".jar").toRealPath();
        if (!apiJar.equals(Path.of(TransportKind.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).toRealPath())
                || ReliableConnection.class.getMethod("getTransportKind").getReturnType() != TransportKind.class
                || Packet.class.getMethod("getTransportKind").getReturnType() != TransportKind.class
                || !Set.of(TransportKind.values()).equals(Set.of(TransportKind.UNKNOWN, TransportKind.STREAM,
                    TransportKind.MESSAGE, TransportKind.DATAGRAM))
                || Arrays.stream(ReliableConnection.class.getMethods()).anyMatch(method ->
                    Set.of("getTransportType", "isTcp", "isWebSocket", "containsUdp", "isStagedTcp",
                        "hasManagedStream", "getUdpConveyId", "getSocketRemoteAddress").contains(method.getName()))
                || Arrays.stream(Packet.class.getMethods()).anyMatch(method ->
                    Set.of("getTransportType", "setTransportType", "isTcp", "isUdp").contains(method.getName()))) {
            throw new IllegalStateException("Packaged application metadata is not provider neutral");
        }
        for (Class<?> implementation : List.of(StreamEndpoint.class, StreamPacketEncoder.class,
                StreamPacketEndpoint.class)) {
            if (!runtimeJar.equals(Path.of(implementation.getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toRealPath())) {
                throw new IllegalStateException("Stream implementation loaded outside runtime: "
                        + implementation.getName());
            }
        }
        Path httpJar = reactor.resolve("tenio-http/target/tenio-http-" + version + ".jar").toRealPath();
        for (Class<?> httpType : List.of(HttpServiceConfiguration.class, HttpService.class,
                HttpServiceProvider.class, HttpServiceProviders.class, JettyHttpProvider.class,
                JettyHttp.class, ApiResponse.class, NoContent.class)) {
            if (!httpJar.equals(Path.of(httpType.getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toRealPath())) {
                throw new IllegalStateException("HTTP implementation loaded outside HTTP module: "
                        + httpType.getName());
            }
        }
        var httpProviders = HttpServiceProviders.discover(PackagedStandaloneGate.class.getClassLoader());
        if (!httpProviders.keySet().equals(Set.of("jetty-http"))
                || httpProviders.get("jetty-http").getClass() != JettyHttpProvider.class) {
            throw new IllegalStateException("Packaged HTTP provider discovery failed");
        }
        for (String retired : List.of("com.tenio.core.network.jetty.engine.JettyHttpServer",
                "com.tenio.core.exception.EmptyDatagramChannelsException",
                "com.tenio.core.exception.OutboundQueueFullException",
                "com.tenio.core.exception.OutboundQueuePolicyViolationException",
                "com.tenio.core.network.define.RestMethod",
                "com.tenio.core.service.ServiceListener",
                "com.tenio.core.utility.ExceptionUtility",
                "com.tenio.core.utility.entity.Triple",
                "com.tenio.core.transport.protocol.GenerationFencedReliablePacketWriter",
                "com.tenio.core.transport.protocol.ReliableStreamPacketWriter",
                "com.tenio.core.transport.lifecycle.ManagedTransportEndpoint",
                "com.tenio.core.transport.nio.NioTcpTransportProvider",
                "com.tenio.core.transport.nio.NioTcpTransportConnection",
                "com.tenio.core.transport.api.ProviderClientConnection",
                "com.tenio.core.transport.api.TransportRegistry",
                "com.tenio.core.transport.api.TransportConnectionRegistry",
                "com.tenio.core.transport.api.DatagramListenerProviders",
                "com.tenio.core.transport.api.MessageListenerProviders",
                "com.tenio.core.transport.channel.MessageListener",
                "com.tenio.core.transport.netty.NettyClientConnectionBridge",
                "com.tenio.core.network.jetty.response.ApiResponse",
                "com.tenio.core.network.jetty.response.NoContent",
                "com.tenio.core.network.define.TransportType",
                "com.tenio.core.network.LocalStagedTcp",
                "com.tenio.core.transport.staging.StagedTcpPacketEndpoint",
                "com.tenio.core.transport.legacy.protocol.LegacyTcpPacketEncoder",
                "com.tenio.core.scheduler.task.AutoScanAliveMainConnectionTask")) {
            try {
                Class.forName(retired);
                throw new IllegalStateException("Retired metadata/stream name still packaged: " + retired);
            } catch (ClassNotFoundException expected) {
                // No compatibility alias is part of 2.0.
            }
        }

        if (Arrays.stream(Server.class.getMethods()).anyMatch(method ->
                method.getName().equals("openLocalStreamPilot"))) {
            throw new IllegalStateException("Application-facing pilot opener still exists");
        }
        for (String retired : List.of("com.tenio.core.configuration.legacy.TcpTransportSelection",
                "com.tenio.core.configuration.legacy.LocalStreamPilotSettings",
                "com.tenio.core.configuration.legacy.ConfiguredNioTcpSettings",
                "com.tenio.core.configuration.legacy.LegacyProviderConfigurationType",
                "com.tenio.core.transport.configuration.TcpTransportSelection",
                "com.tenio.core.transport.configuration.LocalStreamPilotSettings",
                "com.tenio.core.transport.configuration.ConfiguredNioTcpSettings")) {
            try {
                Class.forName(retired);
                throw new IllegalStateException("Raw fixture compatibility type still in SPI: " + retired);
            } catch (ClassNotFoundException expected) {
                // Retired in all published artifacts.
            }
        }

        for (var key : List.of("socket-reader", "tcp-transport-selection", "websocket-producer")) {
            if (CoreConfigurationType.getByValue(key) != null) {
                throw new IllegalStateException("Raw provider scalar leaked into general configuration: " + key);
            }
        }

        var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "namedDefaultStartsNioTcpWebSocketAndUdp"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "namedStreamBindCollisionRollsBackOtherEndpoints"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "multipleNamedStreamsIsolateRoutesCapsAndRollback"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "namedDatagramCompanionUsesExactSecondStreamAndRejectsUnpairedPlayers"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "namedTopologySharesDatagramAndIsolatesMultipleMessageListeners"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "messageOnlyTopologySupportsDatagramCompanion"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "boundedVirtualAdmissionRejectsSaturationAndReusesCapacity"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "eventAndCommandRoutesSerializeRealPlayerInputsExactlyOnce"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "configuredPrimaryUsesNormalPortAndAuthenticatedUdp"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "configuredPrimarySupportsIndependentUdpReadersAndChannels"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "replacementSupportsStandaloneHttpDuringExtendedMixedTraffic"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "recoverySwitchesBetweenWebSocketAndSecondTcpWithoutLosingLogicalState"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "independentStreamProviderJarSupportsRealConnectionAndRebind"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "independentDatagramProviderJarSupportsAuthenticatedCompanionAndRebind"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "independentMessageProviderJarSupportsRealConnectionAndRebind"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "namedMessageProviderRecoversAcrossStreamAndMessage"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "namedProvidersShareConnectionRefusalEvent"),
                        selectMethod(ApplicationLauncherProfilesTest.class,
                                "xmlSelectionExcludesComponentsForOtherProfiles"))
                .build();
        var listener = new SummaryGeneratingListener();
        LauncherFactory.create().execute(request, listener);
        var summary = listener.getSummary();
        if (summary.getTestsFoundCount() != EXPECTED_TESTS
                || summary.getTestsSucceededCount() != EXPECTED_TESTS
                || summary.getTestsFailedCount() != 0
                || summary.getTestsSkippedCount() != 0
                || summary.getTestsAbortedCount() != 0
                || !summary.getFailures().isEmpty()) {
            summary.printFailuresTo(new PrintWriter(System.err, true));
            throw new IllegalStateException("Packaged standalone verification did not pass all selected tests");
        }
        System.out.println("PACKAGED_STANDALONE_PASSED modules=8 tests=18 playerLifecycle=merged"
                + " deliveryRoute=capability outboundOwner=exact nativeStreamBridge=retired transportKind=capability namedStartup=independent"
                + " providerOptions=isolated namedStreamTopology=verified scopedDatagram=verified messageDatagram=verified multiListenerTopology=verified boundedAdmission=verified sharedExecution=verified");
    }
}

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
        return REACTOR.resolve(module).resolve("src/main/java/com/tenio/core");
    }

    @Test
    void logicalSessionExposesMetadataButNotOwnershipMutation() throws Exception {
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
                () -> Class.forName("com.tenio.core.transport.session.LogicalSessionRegistry"));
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

        compile("logical API", files(main("tenio-api").resolve("api/session"), ""), empty, empty, api);
        compile("session service", files(main("tenio-services").resolve("session/internal"), ""), api, empty, session);

        List<Path> spiSources = new ArrayList<>();
        for (String part : List.of("api", "capability", "channel", "configuration")) {
            spiSources.addAll(files(main("tenio-transport-spi").resolve("transport").resolve(part), ""));
        }
        compile("transport SPI", spiSources, empty, empty, spi);
        compile("NIO provider", files(main("tenio-transport-nio").resolve("transport/nio"), ""), spi, empty, nio);
        compile("stream protocol", files(main("tenio-protocol").resolve("transport/protocol"), ""), spi, empty, protocol);
        String stagingClasspath = String.join(java.io.File.pathSeparator,
                api.toString(), session.toString(), spi.toString(), protocol.toString());
        compile("staging orchestration", files(main("tenio-transport-staging").resolve("transport/staging"), ""),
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
                "tenio-services", com.tenio.core.session.internal.LogicalSessionRegistry.class,
                "tenio-transport-spi", DrainableTransportConnection.class,
                "tenio-transport-nio", NioTcpStreamTransportProvider.class,
                "tenio-protocol", com.tenio.core.transport.protocol.ReliablePacketStream.class,
                "tenio-transport-staging", com.tenio.core.transport.staging.LocalStagingPilot.class,
                "tenio-transport-websocket", com.tenio.core.transport.netty.NettyWebSocketServer.class,
                "tenio-http", com.tenio.core.network.jetty.engine.JettyHttpServer.class,
                "tenio-runtime", Network.class);
        for (var entry : moduleTypes.entrySet()) {
            Path origin = Path.of(entry.getValue().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toAbsolutePath().normalize();
            Path target = REACTOR.resolve(entry.getKey()).resolve("target");
            assertTrue(origin.startsWith(target), () -> entry.getKey() + " loaded outside its module output");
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

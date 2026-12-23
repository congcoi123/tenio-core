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

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod;

import com.tenio.core.api.session.Session;
import com.tenio.core.network.Network;
import com.tenio.core.session.internal.LogicalSessionRegistry;
import com.tenio.core.transport.api.TransportProvider;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.protocol.ReliablePacketStream;
import com.tenio.core.transport.staging.LocalStagingPilot;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.Map;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

/**
 * Executes selected real standalone subprocess tests against the exact packaged runtime and leaves.
 *
 * @since 2.0.0
 */
public final class PackagedStandaloneGate {

    private static final long EXPECTED_TESTS = 4L;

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
                "tenio-api", Session.class,
                "tenio-services", LogicalSessionRegistry.class,
                "tenio-transport-spi", TransportProvider.class,
                "tenio-transport-nio", NioTcpStreamTransportProvider.class,
                "tenio-protocol", ReliablePacketStream.class,
                "tenio-transport-staging", LocalStagingPilot.class,
                "tenio-transport-websocket", com.tenio.core.transport.netty.NettyWebSocketServer.class,
                "tenio-http", com.tenio.core.network.jetty.engine.JettyHttpServer.class,
                "tenio-runtime", Network.class);
        for (var entry : origins.entrySet()) {
            Path expected = reactor.resolve(entry.getKey()).resolve("target")
                    .resolve(entry.getKey() + "-" + version + ".jar").toRealPath();
            Path actual = Path.of(entry.getValue().getProtectionDomain().getCodeSource()
                    .getLocation().toURI()).toRealPath();
            if (!expected.equals(actual)) {
                throw new IllegalStateException("Wrong packaged module origin: " + entry.getKey());
            }
        }

        var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "omittedSelectionStartsLegacyTcpWebSocketAndUdp"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "replacementSupportsStandaloneHttpDuringExtendedMixedTraffic"),
                        selectMethod(ConfiguredTransportLauncherTest.class,
                                "recoverySwitchesBetweenWebSocketAndStagedTcpWithoutLosingLogicalState"),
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
        System.out.println("PACKAGED_STANDALONE_PASSED modules=9 tests=4");
    }
}

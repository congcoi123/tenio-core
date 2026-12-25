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

package com.tenio.core.configuration.legacy;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Raw unversioned fixture selector; named provider startup does not use this class. Both private test modes are
 * loopback-only; replacement is restricted to a dedicated local test configuration.
 *
 * @since 2.0.0
 */
public final class TcpTransportSelection {
    /** Default NIO TCP transport selection when a TCP endpoint is configured. */
    public static final String NIO_DEFAULT = "nio-default";
    /** Historical raw primary-capacity selector retained only for migration fixtures. */
    public static final String NIO_PRIMARY = "nio-primary";
    private static final Pattern PRIMARY = Pattern.compile("nio-primary:([1-9][0-9]{0,4})");
    private static final Pattern STAGED = Pattern.compile(
            "(nio-with-local-staged|local-staged-replacement):([1-9][0-9]{0,4}):([1-9][0-9]?)");
    private final LocalStreamPilotSettings localStaged;
    private final boolean replacement;
    private final int primaryCapacity;

    private TcpTransportSelection(LocalStreamPilotSettings localStaged, boolean replacement, int primaryCapacity) {
        this.localStaged = localStaged;
        this.replacement = replacement;
        this.primaryCapacity = primaryCapacity;
    }

    /**
     * Parses a single complete startup setting. An omitted setting selects NIO by default.
     * A staged selection requires an explicit fixed port and connection limit.
     *
     * @param value configuration value, or null when omitted
     * @return validated immutable selection
     */
    public static TcpTransportSelection parse(String value) {
        if (value == null || NIO_DEFAULT.equals(value.strip())) {
            return new TcpTransportSelection(null, false, 0);
        }
        var primary = PRIMARY.matcher(value.strip());
        if (primary.matches()) {
            int limit = Integer.parseInt(primary.group(1));
            if (limit > ConfiguredNioTcpSettings.MAX_CONNECTIONS) {
                throw new IllegalArgumentException("Invalid configured NIO TCP connection limit");
            }
            return new TcpTransportSelection(null, false, limit);
        }
        var match = STAGED.matcher(value.strip());
        if (!match.matches()) {
            throw new IllegalArgumentException(
                    "tcp-transport-selection must be nio-default, nio-primary:<limit>, "
                            + "nio-with-local-staged:<port>:<limit> or local-staged-replacement:<port>:<limit>");
        }
        int port = Integer.parseInt(match.group(2));
        int limit = Integer.parseInt(match.group(3));
        return new TcpTransportSelection(new LocalStreamPilotSettings(port, limit),
                "local-staged-replacement".equals(match.group(1)), 0);
    }

    /**
     * Rejects ambiguous listener assignment without binding a socket.
     * Primary TCP must remain configured for this companion-only selection.
     *
     * @param primaryTcpConfigured whether the normal TCP endpoint is configured
     * @param listenerPorts all configured listener ports
     */
    public void validateListeners(boolean primaryTcpConfigured, int... listenerPorts) {
        if (localStaged == null) {
            return;
        }
        if (replacement) {
            throw new IllegalArgumentException("Use replacement-specific listener validation");
        }
        if (!primaryTcpConfigured) {
            throw new IllegalArgumentException("Local staged TCP requires a configured primary TCP");
        }
        for (int port : listenerPorts) {
            if (port == localStaged.port()) {
                throw new IllegalArgumentException(
                        "Local staged TCP port conflicts with a configured listener");
            }
        }
    }

    /**
     * Validates the isolated replacement mode. The configured TCP endpoint provides
     * the precise port but is not instantiated as its ordinary listener. This overload
     * validates the TCP-only case; UDP requires the complete configuration below.
     *
     * @param serverAddress configured server address
     * @param primaryTcpPort configured TCP port or zero if absent
     * @param udpConfigured whether UDP is configured
     * @param httpConfigured whether HTTP is configured
     * @param webSocketPort configured WebSocket port or minus one if absent
     */
    public void validateReplacement(String serverAddress, int primaryTcpPort,
            boolean udpConfigured, boolean httpConfigured, int webSocketPort) {
        if (!replacement) {
            throw new IllegalArgumentException("Expected local staged replacement mode");
        }
        if (!"127.0.0.1".equals(serverAddress)) {
            throw new IllegalArgumentException(
                    "Local staged replacement requires server-address=127.0.0.1");
        }
        if (primaryTcpPort != localStaged.port()) {
            throw new IllegalArgumentException(
                    "Local staged replacement must match the configured TCP port");
        }
        if (udpConfigured || httpConfigured) {
            throw new IllegalArgumentException("Local staged replacement requires UDP and HTTP disabled");
        }
        if (webSocketPort == 0 || webSocketPort < -1 || webSocketPort > 65_535) {
            throw new IllegalArgumentException(
                    "Local staged replacement requires a fixed WebSocket port");
        }
        if (webSocketPort == localStaged.port()) {
            throw new IllegalArgumentException("Local staged replacement conflicts with WebSocket port");
        }
    }

    /**
     * Validates replacement with an optional independent local UDP reader.
     * The local UDP service is deliberately a single exclusive channel and reader.
     *
     * @param serverAddress configured server address
     * @param primaryTcpPort configured TCP port or zero if absent
     * @param udpPort configured UDP port or minus one if absent
     * @param udpCacheSize configured UDP channel count
     * @param readerWorkers configured socket reader worker count
     * @param readerBufferBytes maximum encoded UDP payload accepted by the reader
     * @param httpConfigured whether HTTP is configured
     * @param webSocketPort configured WebSocket port or minus one if absent
     */
    public void validateReplacementWithUdp(String serverAddress, int primaryTcpPort,
            int udpPort, int udpCacheSize, int readerWorkers, int readerBufferBytes,
            boolean httpConfigured, int webSocketPort) {
        if (httpConfigured) {
            throw new IllegalArgumentException("Local staged replacement requires HTTP disabled");
        }
        validateReplacementListeners(serverAddress, primaryTcpPort, udpPort, udpCacheSize,
                readerWorkers, readerBufferBytes, -1, webSocketPort);
    }

    /**
     * Validates all explicitly configured private replacement listeners. Absent optional
     * listeners use -1; present listeners must use distinct fixed ports on IPv4 loopback.
     *
     * @param serverAddress configured server address
     * @param primaryTcpPort configured TCP port or zero if absent
     * @param udpPort configured UDP port or minus one if absent
     * @param udpCacheSize configured UDP channel count
     * @param readerWorkers configured socket reader worker count
     * @param readerBufferBytes maximum encoded UDP payload
     * @param httpPort configured standalone HTTP port or minus one if absent
     * @param webSocketPort configured WebSocket port or minus one if absent
     */
    public void validateReplacementListeners(String serverAddress, int primaryTcpPort,
            int udpPort, int udpCacheSize, int readerWorkers, int readerBufferBytes,
            int httpPort, int webSocketPort) {
        validateReplacement(serverAddress, primaryTcpPort, false, false, webSocketPort);
        if (httpPort != -1 && (httpPort < 1 || httpPort > 65_535 || httpPort == primaryTcpPort
                || httpPort == udpPort || httpPort == webSocketPort)) {
            throw new IllegalArgumentException(
                    "Local staged replacement requires a distinct fixed HTTP port");
        }
        if (udpPort == -1) {
            return;
        }
        if (udpPort < 1 || udpPort > 65_535 || udpPort == primaryTcpPort || udpPort == webSocketPort) {
            throw new IllegalArgumentException(
                    "Local staged replacement requires a distinct fixed UDP port");
        }
        if (udpCacheSize != 1 || readerWorkers != 1) {
            throw new IllegalArgumentException(
                    "Local staged replacement UDP requires cache-size=1 and socket-reader=1");
        }
        if (readerBufferBytes < 1 || readerBufferBytes > 65_507) {
            throw new IllegalArgumentException(
                    "Local staged replacement UDP requires socket-reader-buffer-size=1..65507");
        }
    }

    /**
     * Indicates whether an explicit primary connection limit was supplied.
     *
     * @return true for an explicitly configured primary limit
     */
    public boolean usesConfiguredNio() {
        return primaryCapacity > 0;
    }

    /**
     * Reports the physical connection limit of the configured NIO listener.
     *
     * @return configured physical route limit, or zero when using the default or private replacement
     */
    public int primaryCapacity() {
        return primaryCapacity;
    }

    /**
     * Whether the configured primary TCP listener must be suppressed for a local test.
     *
     * @return true only for isolated replacement
     */
    public boolean replacesPrimaryTcp() {
        return replacement;
    }

    /**
     * Returns the selected mode name for startup diagnostics.
     *
     * @return the selected TCP startup mode
     */
    public String modeName() {
        if (usesConfiguredNio()) {
            return NIO_PRIMARY;
        }
        if (replacement) {
            return "local-staged-replacement";
        }
        return localStaged == null ? NIO_DEFAULT : "nio-with-local-staged";
    }

    /**
     * Returns local staging settings only when explicitly selected.
     *
     * @return empty when no local listener is selected
     */
    public Optional<LocalStreamPilotSettings> localStaged() {
        return Optional.ofNullable(localStaged);
    }
}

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

package com.tenio.core.transport.configuration;

/**
 * Explicit local Core TCP staging settings. The route remains loopback-only.
 * Existing application/session/IP limits are independent and are not raised.
 *
 * @param port loopback port, or zero to bind an ephemeral port
 * @param maxConnections maximum simultaneous physical staged connections
 *
 * @since 2.0.0
 */
public record LocalStreamPilotSettings(int port, int maxConnections) {
    /** Conservative default used by the existing one-argument open API. */
    public static final int DEFAULT_CONNECTIONS = 8;
    /** Hard upper bound for a single explicitly selected local pilot. */
    public static final int MAX_CONNECTIONS = 64;
    /** Fixed per-route input queue limit in chunks. */
    public static final int MAX_INPUT_CHUNKS = 24;
    /** Fixed per-route input queue limit in bytes. */
    public static final int MAX_INPUT_BYTES = 64 * 1024;
    private static final long TRANSPORT_ALLOWANCE_BYTES = 528L * 1024;
    private static final long MAX_ACCOUNTED_TRANSPORT_BYTES = 48L * 1024 * 1024;

    /** Validates settings before constructing the listener or its executor. */
    public LocalStreamPilotSettings {
        if (port < 0 || port > 65_535 || maxConnections < 1 || maxConnections > MAX_CONNECTIONS
                || accountedBytes(maxConnections) > MAX_ACCOUNTED_TRANSPORT_BYTES) {
            throw new IllegalArgumentException("Invalid local stream pilot bounds");
        }
    }

    /**
     * Preserves the original local pilot's limits.
     *
     * @param port loopback port
     * @return default settings for the requested port
     */
    public static LocalStreamPilotSettings defaults(int port) {
        return new LocalStreamPilotSettings(port, DEFAULT_CONNECTIONS);
    }

    /**
     * The input and transport payload allowance across the configured routes.
     * This excludes application queues, object overhead, executors and operating-system
     * socket buffers; it is an estimate, not a process memory cap.
     *
     * @return estimated accounted transport buffer bytes
     */
    public long accountedTransportBytes() {
        return accountedBytes(maxConnections);
    }

    private static long accountedBytes(int routes) {
        return routes * (MAX_INPUT_BYTES + TRANSPORT_ALLOWANCE_BYTES);
    }
}

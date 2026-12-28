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

import java.util.Map;
import java.util.Objects;

/**
 * Transport-neutral configuration for creating a listening server.
 *
 * @param bindAddress local interface address used for binding
 * @param port listener port; zero requests an available port
 * @param options transport-specific configuration options, copied defensively
 * @since 2.0.0
 */
public record TransportServerConfig(String bindAddress, int port, Map<String, String> options) {

    /**
     * Highest valid configured listener port.
     */
    private static final int MAX_PORT = 65535;

    /**
     * Validates the bind endpoint and makes an immutable copy of provider options.
     */
    public TransportServerConfig {
        bindAddress = Objects.requireNonNull(bindAddress, "bindAddress").trim();
        if (bindAddress.isEmpty()) {
            throw new IllegalArgumentException("Bind address cannot be blank");
        }
        if (port < 0 || port > MAX_PORT) {
            throw new IllegalArgumentException("Port must be between 0 and 65535");
        }
        options = Map.copyOf(Objects.requireNonNull(options, "options"));
    }

    /**
     * Creates configuration for a server using the wildcard bind address.
     *
     * @param port local port, where zero requests an ephemeral port
     * @return server configuration
     */
    public static TransportServerConfig onPort(int port) {
        return new TransportServerConfig("0.0.0.0", port, Map.of());
    }
}

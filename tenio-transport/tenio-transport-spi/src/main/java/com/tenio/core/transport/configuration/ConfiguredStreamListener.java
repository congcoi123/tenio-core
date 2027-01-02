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

import com.tenio.core.transport.api.DrainableStreamTransportProvider;

import java.net.InetSocketAddress;
import java.util.Objects;

/**
 * A validated, provider-selected reliable stream listener. The capacity bounds
 * Core admission independently of provider-specific socket resources.
 *
 * @param provider       discovered implementation with bounded graceful drain
 * @param config         observed bind request and canonical provider-owned attributes
 * @param maxConnections maximum admitted physical routes
 * @since 2.0.0
 */
public record ConfiguredStreamListener(DrainableStreamTransportProvider provider,
                                       TransportServerConfig config, int maxConnections) {

    /**
     * Default bound on admitted connections.
     */
    public static final int DEFAULT_CONNECTIONS = 2048;

    /**
     * Maximum supported configured admission bound.
     */
    public static final int MAX_CONNECTIONS = 65_535;

    /**
     * Validates the configured listener without constructing a transport server.
     */
    public ConfiguredStreamListener {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(config, "config");
        var capabilities = Objects.requireNonNull(provider.capabilities(), "provider capabilities");
        if (config.port() == 0 || new InetSocketAddress(config.bindAddress(), config.port()).isUnresolved()
            || maxConnections < 1 || maxConnections > MAX_CONNECTIONS
            || !capabilities.reliableOrderedStream()
            || !capabilities.bidirectionalStreams()
            || capabilities.multipleStreams()
            || capabilities.unidirectionalStreams()
            || capabilities.unreliableDatagrams()) {
            throw new IllegalArgumentException("Invalid configured single-stream listener");
        }
    }
}

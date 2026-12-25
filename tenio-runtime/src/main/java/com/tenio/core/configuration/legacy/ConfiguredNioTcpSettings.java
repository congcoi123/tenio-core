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

import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.Map;
import java.util.Objects;

/**
 * Legacy raw XML adapter for the configured stream listener. Named providers do not use this type.
 * Socket buffers are OS requests; actual buffer sizes are platform dependent.
 *
 * @param bindAddress configured game listener address
 * @param port fixed configured TCP port
 * @param maxConnections maximum admitted physical routes, independent of player limits
 * @param acceptorBufferBytes requested listening socket receive buffer
 * @param readerBufferBytes requested connected socket receive buffer
 * @param writerBufferBytes requested connected socket send buffer
 * @since 2.0.0
 */
public record ConfiguredNioTcpSettings(String bindAddress, int port, int maxConnections,
                                       int acceptorBufferBytes, int readerBufferBytes, int writerBufferBytes) {
    /** Default configured primary physical connection capacity. */
    public static final int DEFAULT_CONNECTIONS = 2048;
    /** Maximum explicitly configured physical route count. */
    public static final int MAX_CONNECTIONS = 65535;
    /** Maximum configurable socket buffer request. */
    public static final int MAX_BUFFER_BYTES = 1024 * 1024;

    /** Validates the primary endpoint and resource bounds without opening it. */
    public ConfiguredNioTcpSettings {
        Objects.requireNonNull(bindAddress, "bindAddress");
        if (bindAddress.isBlank() || bindAddress.chars().anyMatch(Character::isWhitespace)
                || port < 1 || port > 65535 || maxConnections < 1 || maxConnections > MAX_CONNECTIONS
                || !validBuffer(acceptorBufferBytes) || !validBuffer(readerBufferBytes)
                || !validBuffer(writerBufferBytes)) {
            throw new IllegalArgumentException("Invalid configured NIO TCP listener or buffer limits");
        }
    }

    private static boolean validBuffer(int bytes) {
        return bytes > 0 && bytes <= MAX_BUFFER_BYTES;
    }

    /**
     * Converts the validated listener settings to the provider configuration.
     *
     * @return provider settings for the exact configured TCP socket
     */
    public TransportServerConfig transportConfig() {
        return new TransportServerConfig(bindAddress, port, Map.of(
                "acceptor-buffer-size", Integer.toString(acceptorBufferBytes),
                "reader-buffer-size", Integer.toString(readerBufferBytes),
                "writer-buffer-size", Integer.toString(writerBufferBytes)));
    }
}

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

import com.tenio.core.transport.api.DatagramListenerProvider;

import java.net.InetSocketAddress;
import java.util.Objects;

/**
 * Validated connectionless listener plan carried from parsing to startup.
 *
 * @param provider        discovered factory
 * @param config          normalized endpoint options
 * @param maxPayloadBytes requested receive bound
 * @since 2.0.0
 */
public record ConfiguredDatagramListener(DatagramListenerProvider provider,
                                         TransportServerConfig config, int maxPayloadBytes) {

    /**
     * Validates the exact endpoint and provider-specific options without binding.
     *
     * @param provider        discovered factory
     * @param config          normalized endpoint options
     * @param maxPayloadBytes receive limit
     */
    public ConfiguredDatagramListener {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(config, "config");
        if (config.port() < 1 || new InetSocketAddress(config.bindAddress(), config.port()).isUnresolved()
            || maxPayloadBytes < 1) {
            throw new IllegalArgumentException("Invalid datagram listener endpoint or receive limit");
        }
        provider.validate(config, maxPayloadBytes);
    }
}

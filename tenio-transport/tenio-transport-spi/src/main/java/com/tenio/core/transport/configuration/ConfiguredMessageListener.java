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

import com.tenio.core.transport.api.MessageListenerProvider;

import java.net.InetSocketAddress;
import java.util.Objects;

/**
 * Validated reliable message listener plan carried from parsing to startup.
 *
 * @param provider discovered message provider
 * @param config   normalized endpoint options
 * @since 2.0.0
 */
public record ConfiguredMessageListener(MessageListenerProvider provider, TransportServerConfig config) {

    /**
     * Validates the exact endpoint and provider options before allocating resources.
     *
     * @param provider discovered message provider
     * @param config   normalized endpoint options
     */
    public ConfiguredMessageListener {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(config, "config");
        if (config.port() < 1 || new InetSocketAddress(config.bindAddress(), config.port()).isUnresolved()) {
            throw new IllegalArgumentException("Invalid message listener endpoint");
        }
        provider.validate(config);
    }
}

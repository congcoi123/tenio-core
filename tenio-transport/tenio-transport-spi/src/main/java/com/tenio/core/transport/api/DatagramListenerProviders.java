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

package com.tenio.core.transport.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;

/**
 * Discovers connectionless listener factories without opening resources.
 *
 * @since 2.0.0
 */
public final class DatagramListenerProviders {
    private DatagramListenerProviders() {
    }

    /**
     * Discovers factories and rejects duplicate or malformed identifiers.
     * @param loader application class loader
     * @return immutable provider registry
     */
    public static Map<String, DatagramListenerProvider> discover(ClassLoader loader) {
        var providers = new LinkedHashMap<String, DatagramListenerProvider>();
        for (var provider : ServiceLoader.load(DatagramListenerProvider.class,
                Objects.requireNonNull(loader, "loader"))) {
            if (provider.id() == null || !provider.id().matches("[a-z][a-z0-9-]*")) {
                throw new IllegalArgumentException("Invalid datagram provider identifier");
            }
            if (providers.putIfAbsent(provider.id(), provider) != null) {
                throw new IllegalArgumentException("Duplicate datagram provider: " + provider.id());
            }
        }
        return Map.copyOf(providers);
    }
}

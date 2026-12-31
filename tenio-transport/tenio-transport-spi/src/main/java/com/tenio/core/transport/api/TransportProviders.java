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

import java.util.Objects;
import java.util.ServiceLoader;

/**
 * Discovers transport factories from the application class loader without binding listeners.
 * Duplicate provider identities are rejected by the registry before startup.
 *
 * @since 2.0.0
 */
public final class TransportProviders {

    private TransportProviders() {
    }

    /**
     * Registers all visible provider services. Provider construction must be side-effect free.
     *
     * @param loader application class loader
     * @return registry containing discovered provider factories
     * @throws IllegalArgumentException if two providers declare the same identifier
     */
    public static TransportRegistry discover(ClassLoader loader) {
        var registry = new TransportProviderRegistry();
        for (var provider : ServiceLoader.load(TransportProvider.class,
                Objects.requireNonNull(loader, "loader"))) {
            if (provider.id() == null || !provider.id().matches("[a-z][a-z0-9-]*")) {
                throw new IllegalArgumentException("Invalid transport provider identifier");
            }
            registry.register(provider);
        }
        return registry;
    }

    /**
     * Resolves the stream provider required by a configured listener. The caller does
     * not instantiate or name a provider implementation class.
     *
     * @param registry available provider factories
     * @param identifier requested provider identity
     * @return explicitly selected drainable stream provider
     * @throws IllegalArgumentException if the provider is missing or incompatible
     */
    public static DrainableStreamTransportProvider requireDrainableStream(
            TransportRegistry registry, String identifier) {
        var provider = registry.find(identifier).orElseThrow(() ->
                new IllegalArgumentException("Transport provider not installed: " + identifier));
        if (!(provider instanceof DrainableStreamTransportProvider stream)
                || !stream.capabilities().reliableOrderedStream()
                || !stream.capabilities().bidirectionalStreams()) {
            throw new IllegalArgumentException("Provider does not implement drainable byte streams: "
                    + identifier);
        }
        return stream;
    }
}

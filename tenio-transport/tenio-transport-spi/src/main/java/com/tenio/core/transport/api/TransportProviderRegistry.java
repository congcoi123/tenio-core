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

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe registry with deterministic enumeration and no replacement semantics.
 *
 * @since 2.0.0
 */
public final class TransportProviderRegistry {

    private final ConcurrentMap<String, TransportProvider> providers;

    /**
     * Creates an empty transport provider registry with no active registrations.
     */
    public TransportProviderRegistry() {
        this.providers = new ConcurrentHashMap<>();
    }

    /**
     * Registers a provider. Duplicate IDs are rejected; providers are never
     * silently replaced.
     *
     * @param provider provider to register
     */
    public void register(TransportProvider provider) {
        Objects.requireNonNull(provider, "provider");
        String id = Objects.requireNonNull(provider.id(), "provider id").trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Provider ID cannot be blank");
        }
        registerDiscovered(id, provider);
    }

    /** Registers an identity already validated by discovery, without retrieving it again. */
    void registerDiscovered(String id, TransportProvider provider) {
        Objects.requireNonNull(provider.capabilities(), "provider capabilities");
        if (providers.putIfAbsent(id, provider) != null) {
            throw new IllegalArgumentException("A transport provider is already registered: " + id);
        }
    }

    /**
     * Looks up a transport provider by its stable identifier.
     *
     * @param id provider identifier
     * @return matching provider, if registered
     */
    public Optional<TransportProvider> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(providers.get(id.trim()));
    }

    /**
     * Reports providers in deterministic identifier order.
     *
     * @return providers in deterministic identifier order
     */
    public Collection<TransportProvider> providers() {
        var ordered = new TreeMap<>(providers);
        return List.copyOf(ordered.values());
    }
}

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

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.regex.Pattern;

/**
 * Discovers configuration schemas without selecting a transport or opening a listener.
 * Duplicate provider identities are rejected, rather than choosing an arbitrary implementation.
 *
 * @since 2.0.0
 */
public final class TransportConfigurationSchemas {

    /** Canonical format shared by schema, option and companion identifiers. */
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9-]*");

    private TransportConfigurationSchemas() {
    }

    /**
     * Discovers schemas visible through the supplied application class loader.
     *
     * @param loader class loader used for service discovery
     * @return immutable index of discovered schemas
     */
    public static Map<String, TransportConfigurationSchema> discover(ClassLoader loader) {
        return index(ServiceLoader.load(TransportConfigurationSchema.class,
            Objects.requireNonNull(loader, "loader")));
    }

    /**
     * Builds a validated index from explicit schema implementations.
     *
     * @param schemas available schema implementations
     * @return immutable provider index
     * @throws IllegalArgumentException if provider IDs are malformed or duplicated
     */
    public static Map<String, TransportConfigurationSchema> index(
        Iterable<TransportConfigurationSchema> schemas) {
        var result = new HashMap<String, TransportConfigurationSchema>();
        for (var schema : schemas) {
            if (schema == null) {
                throw new IllegalArgumentException("Missing transport configuration schema");
            }
            String id = schema.id();
            if (id == null || !IDENTIFIER.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid transport schema identifier");
            }
            if (result.putIfAbsent(id, schema) != null) {
                throw new IllegalArgumentException(
                    "Duplicate transport configuration schema: " + id);
            }
            var options = schema.options();
            if (options == null) {
                throw new IllegalArgumentException("Missing transport option declarations: " + id);
            }
            var requiredPeer = schema.requiredPeerProvider();
            if (requiredPeer == null || requiredPeer.filter(peer -> !IDENTIFIER.matcher(peer).matches()
                    || peer.equals(id)).isPresent()) {
                throw new IllegalArgumentException(
                    "Invalid transport companion declaration: " + id);
            }
            for (var option : options.entrySet()) {
                if (option.getKey() == null || !IDENTIFIER.matcher(option.getKey()).matches()
                    || option.getValue() == null) {
                    throw new IllegalArgumentException(
                        "Invalid transport option declaration: " + id);
                }
            }
        }
        return Map.copyOf(result);
    }
}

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

package com.tenio.core.http;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * Discovers HTTP factories and rejects duplicate or malformed identifiers
 * before runtime configuration is activated.
 *
 * @since 2.0.0
 */
public final class HttpServiceProviders {

    private HttpServiceProviders() {
    }

    /**
     * Discovers factories using the application class loader.
     *
     * @param loader class loader supplying service implementations
     * @return immutable map of provider identifiers and their factories
     * @throws IllegalArgumentException if provider identifiers are invalid or duplicate
     */
    public static Map<String, HttpServiceProvider> discover(ClassLoader loader) {
        var providers = new LinkedHashMap<String, HttpServiceProvider>();
        for (var provider : ServiceLoader.load(HttpServiceProvider.class, loader)) {
            var id = provider.id();
            if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9_-]*")) {
                throw new IllegalArgumentException("Invalid HTTP provider identifier");
            }
            if (providers.putIfAbsent(id, provider) != null) {
                throw new IllegalArgumentException("Duplicate HTTP provider: " + id);
            }
        }
        return Map.copyOf(providers);
    }
}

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

package com.tenio.core.configuration;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.tenio.core.http.HttpServiceProvider;

/**
 * Identifies the validated HTTP servlet service independently of game listeners.
 *
 * @param name     unique service name
 * @param port     fixed HTTP port
 * @param provider stable provider identifier for diagnostics
 * @param factory  validated HTTP service factory
 * @since 2.0.0
 */
public record HttpServiceConfiguration(String name, int port, String provider,
                                       @JsonIgnore HttpServiceProvider factory) {

    /**
     * Highest valid HTTP listener port.
     */
    private static final int MAX_PORT = 65_535;

    /**
     * Rejects unnamed services, invalid ports and mismatched provider identities.
     */
    public HttpServiceConfiguration {
        if (name == null || name.isBlank() || port < 1 || port > MAX_PORT
            || provider == null || factory == null || !provider.equals(factory.id())) {
            throw new IllegalArgumentException("Expected a named HTTP service with a fixed port");
        }
    }
}

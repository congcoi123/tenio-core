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

package com.tenio.core.cluster;

import java.util.Objects;

/**
 * Encoded application request addressed to a case-sensitive cluster route.
 *
 * @param route   the application's exact route identifier
 * @param payload immutable bytes encoded by the application
 * @since 2.0.0
 */
public record ClusterRequest(String route, ClusterPayload payload) {

    /**
     * Creates a request without altering the route identifier.
     *
     * @param route   the application's exact route identifier
     * @param payload immutable bytes encoded by the application
     * @throws IllegalArgumentException if the route is blank or has leading or trailing whitespace
     * @throws NullPointerException     if either argument is null
     */
    public ClusterRequest {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(payload, "payload");
        if (route.isBlank() || !route.equals(route.strip())) {
            throw new IllegalArgumentException("Cluster route must be nonblank and have no surrounding whitespace");
        }
    }
}

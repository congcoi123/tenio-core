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

package com.tenio.core.network.entity.connection;

import com.tenio.core.network.define.TransportKind;

import java.net.SocketAddress;

/**
 * Common read-only identity and endpoint metadata for a physical communication path.
 * Reliable routes own login, recovery, closure and ordered delivery. Datagram routes
 * are authenticated companions, not independent Player lifecycles.
 *
 * @since 2.0.0
 */
public interface Connection {

    /**
     * Returns the locally unique connection identity (not a wire routing identifier).
     *
     * @return connection identity
     */
    long getId();

    /**
     * Returns the framing kind of this route.
     *
     * @return transport kind
     */
    TransportKind getTransportKind();

    /**
     * Returns the transport-observed peer address.
     *
     * @return resolved peer address, or null before a route is configured
     */
    SocketAddress getRemoteAddress();

    /**
     * Reports whether this route is active and has not been retired.
     *
     * @return whether the route is active
     */
    boolean isActivated();
}

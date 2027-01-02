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

package com.tenio.core.transport.channel;

import java.io.IOException;
import java.net.SocketAddress;
import java.nio.ByteBuffer;

/**
 * Shared datagram return route owned by the listening provider, never by a connection.
 *
 * @since 2.0.0
 */
public interface DatagramSender {

    /**
     * Reports whether this route can accept nonblocking sends.
     *
     * @return true while the bound route is available
     */
    boolean isAvailable();

    /**
     * Attempts one complete nonblocking datagram. No retry or fragmentation is implied.
     * The caller's buffer position and limit must remain unchanged.
     *
     * @param payload complete encoded packet
     * @param peer    authenticated destination
     * @return locally accepted byte count, or zero under pressure or after close
     * @throws IOException if sending fails
     */
    int send(ByteBuffer payload, SocketAddress peer) throws IOException;
}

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

package com.tenio.core.network.entity.connection.manager;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * Checks the physical peer addresses for the existing authenticated companion protocol.
 * No transport implementation or socket object is involved.
 *
 * @since 2.0.0
 */
public final class DatagramAssociationPolicy {
    private DatagramAssociationPolicy() {
    }

    /**
     * Checks the observed peer against the authenticated current connection.
     * @param connectionPeer current physical peer
     * @param candidate observed datagram peer
     * @return true for the same resolved address and nonzero destination port
     */
    public static boolean matchesPeer(SocketAddress connectionPeer, SocketAddress candidate) {
        return connectionPeer instanceof InetSocketAddress connection
                && candidate instanceof InetSocketAddress datagram
                && connection.getAddress() != null && datagram.getAddress() != null
                && connection.getAddress().equals(datagram.getAddress()) && datagram.getPort() > 0;
    }

    /**
     * Restricts a local pilot association to the same loopback interface.
     * @param connectionPeer current physical peer
     * @param candidate observed datagram peer
     * @return true for a matched loopback peer
     */
    public static boolean matchesLoopbackPeer(SocketAddress connectionPeer, SocketAddress candidate) {
        return connectionPeer instanceof InetSocketAddress connection
                && connection.getAddress() != null && connection.getAddress().isLoopbackAddress()
                && matchesPeer(connectionPeer, candidate);
    }
}

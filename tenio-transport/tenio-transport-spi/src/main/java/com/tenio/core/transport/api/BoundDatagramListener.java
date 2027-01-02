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

import com.tenio.core.transport.channel.DatagramSender;

import java.io.IOException;
import java.net.SocketAddress;

/**
 * Bound connectionless endpoint. The provider owns physical channels and workers.
 *
 * @since 2.0.0
 */
public interface BoundDatagramListener extends AutoCloseable {

    /**
     * Reports the actual bound address.
     *
     * @return observed address, while bound
     * @throws IOException if the address cannot be retrieved
     */
    SocketAddress localAddress() throws IOException;

    /**
     * Starts dispatch after the runtime's subscriptions are ready.
     */
    void activate();

    /**
     * Returns the number of bound physical channels for diagnostics.
     *
     * @return bound channel count
     */
    int channelCount();

    /**
     * Stops dispatch and releases the endpoint.
     *
     * @throws IOException if shutdown fails
     */
    @Override
    void close() throws IOException;

    /**
     * Observes complete datagrams without exposing provider socket types.
     *
     * @since 2.0.0
     */
    interface Listener {

        /**
         * Accounts for bytes received before filtering.
         *
         * @param bytes observed byte count
         */
        void received(int bytes);

        /**
         * Accounts for an oversized or capacity-rejected packet.
         */
        void dropped();

        /**
         * Delivers an owned complete packet and its shared return route.
         *
         * @param sender provider-owned return route
         * @param peer   observed remote address
         * @param bytes  complete packet
         */
        void packet(DatagramSender sender, SocketAddress peer, byte[] bytes);

        /**
         * Reports an ingress failure, without packet contents.
         *
         * @param failure observed exception
         */
        void failed(Exception failure);
    }
}

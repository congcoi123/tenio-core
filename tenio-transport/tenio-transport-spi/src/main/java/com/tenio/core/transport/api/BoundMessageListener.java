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

import java.io.IOException;
import java.net.SocketAddress;

/**
 * An inactive bound listener delivering complete ordered binary messages.
 *
 * @since 2.0.0
 */
public interface BoundMessageListener extends AutoCloseable {

    /**
     * Reports the actual listener address.
     *
     * @return bound address
     * @throws IOException if the address is unavailable
     */
    SocketAddress localAddress() throws IOException;

    /**
     * Activates physical acceptance and message dispatch.
     */
    void activate();

    /**
     * Stops acceptance, closes accepted connections and retires provider resources.
     *
     * @throws IOException if retirement fails
     */
    @Override
    void close() throws IOException;

    /**
     * Observes messages and closure in order for each physical connection. The provider
     * must not issue callbacks before activation, or after the final close notification.
     * Each received byte array is owned by the receiver and is never a partial frame.
     *
     * @since 2.0.0
     */
    interface Listener {

        /**
         * Delivers one complete binary message.
         *
         * @param connection stable physical connection facade
         * @param message    complete owned message
         */
        void received(ClientConnection connection, byte[] message);

        /**
         * Reports the terminal physical connection state exactly once for an observed connection.
         *
         * @param connection same physical facade
         * @param orderly    whether a peer explicitly requested orderly closure
         * @param cause      transport failure, or null if none
         */
        void closed(ClientConnection connection, boolean orderly, Throwable cause);
    }
}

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

/**
 * An authenticated discrete, unreliable return path associated with one exact
 * reliable connection. It borrows a shared listener and never owns Player login,
 * recovery, or listener shutdown. Retaining this object does not keep it alive.
 *
 * @since 2.0.0
 */
public interface DatagramConnection extends Connection {

    /**
     * Returns the server-issued routing identifier for this authenticated path.
     * This is the existing integer carried in Datagram packets, not the internal connection ID.
     *
     * @return the assigned nonnegative routing identifier
     */
    int getRoutingId();

    /**
     * Returns the exact reliable connection that owns this association.
     *
     * @return the owning reliable connection, even after retirement
     */
    ReliableConnection getReliableConnection();

    /**
     * Reports whether the current association has an available sender.
     * The result is advisory; retirement or congestion may invalidate a send.
     *
     * @return whether a Datagram send may be attempted
     */
    boolean isAvailable();
}

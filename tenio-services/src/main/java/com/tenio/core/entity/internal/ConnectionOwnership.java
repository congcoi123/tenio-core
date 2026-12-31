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

package com.tenio.core.entity.internal;

import com.tenio.core.network.entity.connection.ReliableConnection;

/**
 * Internal capability used by the default player and runtime to publish the physical
 * association. The same connection instance provides this capability; handlers
 * receive only the public ReliableConnection contract.
 *
 * @since 2.0.0
 */
public interface ConnectionOwnership extends ReliableConnection {

    /**
     * Requires a connection that supports framework-owned association publication.
     *
     * @param connection physical connection
     * @return the same connection with its ownership capability
     * @throws IllegalArgumentException if the connection supports metadata only
     */
    static ConnectionOwnership require(ReliableConnection connection) {
        if (connection instanceof ConnectionOwnership ownership) {
            return ownership;
        }
        throw new IllegalArgumentException("ReliableConnection has no association ownership capability");
    }

    /**
     * Sets value for the connection's name. It is usually assigned by the player's name if applicable.
     *
     * @param name the {@link String} name of connection
     */
    void setName(String name);

    /**
     * Sets connected state to the connection on the server (whether it is ready to associate to a
     * player).
     *
     * @param associatedState the {@link AssociatedState} instance
     * @since 0.5.0
     */
    void setAssociatedToPlayer(AssociatedState associatedState);
}

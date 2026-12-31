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

package com.tenio.core.handler.event;

import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.ReliableConnection;

/**
 * Reports successful reassociation of an existing Player with a fresh reliable connection.
 *
 * @param <P> player type
 */
@FunctionalInterface
public interface EventPlayerConnectionResumed<P extends Player> {

    /**
     * Called after a successful rebind. Application-managed recovery handlers deliver current
     * state here; token recovery has already finished its policy's snapshot/replay callback.
     * This event does not guarantee that the client received or applied any response.
     *
     * @param player     the original authenticated Player
     * @param connection the newly associated reliable connection
     * @see EventPlayerConnectionRetry
     */
    void onPlayerConnectionResumed(P player, ReliableConnection connection);
}

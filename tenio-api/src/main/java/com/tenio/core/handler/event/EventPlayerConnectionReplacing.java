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
import com.tenio.core.network.entity.outbound.ConnectionResponse;

/**
 * Pre-replacement notification for an active physical player connection.
 *
 * <p>The existing connection is fenced against normal player traffic before this
 * callback. The proposed replacement has not yet been associated; attachment can
 * still fail. This event is not a connection lifecycle transition and does
 * not indicate successful recovery or login.
 *
 * <p>Keep this callback for application-specific final messages, for example a
 * duplicate-login notice to the old client. Normal logical player responses must
 * not be used for this message, because they may resolve to the new connection.
 *
 * @param <P> game-facing player type
 * @since 2.0.0
 */
@FunctionalInterface
public interface EventPlayerConnectionReplacing<P extends Player> {

    /**
     * Gives the application an opportunity to notify the retiring physical connection.
     * Use {@link ConnectionResponse#writeThenClose()} for a final response that
     * must be delivered before the old route closes. The replacement attempt and
     * its result remain owned by the runtime.
     *
     * @param player                the existing authenticated player
     * @param oldConnection         fenced physical connection being retired
     * @param replacementConnection prospective new physical connection
     */
    void onPlayerConnectionReplacing(P player, ReliableConnection oldConnection, ReliableConnection replacementConnection);
}

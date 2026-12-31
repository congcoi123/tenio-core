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

import com.tenio.common.data.DataCollection;
import com.tenio.core.entity.Player;
import com.tenio.core.network.entity.connection.ReliableConnection;

import java.util.Optional;

/**
 * Authenticates an application-managed retry before ordinary new-Player admission.
 * When a recovery policy recognizes token-recovery credentials, the runtime validates its
 * token claim instead of invoking this event.
 *
 * @param <P> player type
 * @param <D> message data type
 */
@FunctionalInterface
public interface EventPlayerConnectionRetry<P extends Player, D extends DataCollection> {

    /**
     * Validates the application's reconnect credentials and identifies the existing registered Player.
     * Returning an empty value permits ordinary connection admission; its handler must reject a
     * failed explicit resume rather than create a new Player. Do not authorize by identity alone.
     *
     * @param connection the fresh reliable connection, not yet associated with the Player
     * @param message    the application handshake containing authentication or recovery intent
     * @return the authorized existing Player, or empty to continue ordinary admission
     * @see EventPlayerConnectionResumed
     * @since 0.5.0
     */
    Optional<P> onPlayerConnectionRetry(ReliableConnection connection, D message);
}

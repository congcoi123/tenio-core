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
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import java.util.Optional;

/**
 * Optional notification that an authenticated request was rejected before execution.
 * The framework retains the connection and does not send an automatic reply or retry the request.
 * An application may send a busy or rate-limit response using its own protocol.
 *
 * <p>The callback is synchronous and may run on a transport ingress thread when the Player
 * mailbox cannot accept work. It must return quickly, avoid blocking I/O and avoid mutating
 * state that requires a Player or Room execution lane. Synchronous replies addressed to the
 * Player are fenced to the original connection binding.
 *
 * @param <P> authenticated Player type
 * @since 2.0.0
 */
@FunctionalInterface
public interface EventPlayerRequestRejected<P extends Player> {

    /**
     * Notifies the application of an expected rejection; no rejected handler is invoked.
     *
     * @param player the authenticated sender
     * @param reason the admission or rate-limit reason
     * @param commandCode resolved command code, absent if rejected before envelope routing
     */
    void onPlayerRequestRejected(P player, PlayerRequestRejectionReason reason, Optional<Short> commandCode);
}

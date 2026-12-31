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
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Observes an attempt to obtain a Datagram companion, including admission-capacity refusal.
 *
 * @param <P> player type
 */
@FunctionalInterface
public interface EventAccessDatagramChannelRequestValidationResult<P extends Player> {

    /**
     * Observes an attempt to obtain a Datagram companion, including admission-capacity refusal.
     * <p>
     * A concurrency refusal occurs before authentication on the admitting transport thread.
     * Keep that callback short, nonblocking and thread-safe; there is no authenticated reply route.
     *
     * @param player  the resolved {@link Player}, or null for PLAYER_NOT_FOUND and
     *                REACHED_MAX_CONCURRENT_ADMISSIONS
     * @param datagram the exact authenticated companion on success, or {@code null} on refusal
     * @param result  the exact {@link AccessDatagramChannelResult}
     * @see EventAccessDatagramChannelRequestValidation
     * @since 2.0.0
     */
    void onAccessDatagramChannelRequestValidationResult(P player, DatagramConnection datagram,
            AccessDatagramChannelResult result);
}

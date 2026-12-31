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
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.network.entity.outbound.ConnectionResponse;

/**
 * Observes a connection establishment result, including address-policy and server-capacity refusals.
 * A successful result permits application login; it does not authenticate a Player.
 *
 * @param <D> message data type
 * @since 2.0.0
 */
@FunctionalInterface
public interface EventConnectionEstablishedResult<D extends DataCollection> {

    /**
     * Receives the result once for an establishment attempt. Use {@link ConnectionAdmission#isRefused()}
     * to identify every refusal. Only SUCCESS permits login. Address-policy refusals
     * ({@link ConnectionEstablishedResult#ADDRESS_BANNED} and
     * {@link ConnectionEstablishedResult#REACHED_MAX_CONNECTION_PER_IP}) happen before registration;
     * they expose peer metadata only, cannot send an application response, and close immediately.
     * For {@link ConnectionEstablishedResult#REACHED_MAX_PLAYERS} (registered Player capacity) or
     * {@link ConnectionEstablishedResult#REACHED_MAX_CONCURRENT_ADMISSIONS} (live admission tasks),
     * the registered connection may be used with {@link ConnectionResponse#writeThenClose()}
     * during this callback to hand the final reply and close to its reliable writer. Without a
     * final write the runtime closes the connection immediately after the callback. Delivery is
     * best-effort: a rejected or failed final write closes without guaranteeing a reply.
     * Do not use ordinary write() or defer a refusal response to a later task. A concurrency
     * refusal can run synchronously on the admitting transport thread; keep the callback short,
     * nonblocking and thread-safe. It must not authenticate a Player.
     *
     * @param admission the typed outcome
     * @see ConnectionResponse
     */
    void onConnectionEstablishedResult(ConnectionAdmission<D> admission);
}

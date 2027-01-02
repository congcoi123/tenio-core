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

import java.time.Duration;

/**
 * Physical stream connection which supports a bounded graceful drain.
 *
 * <p>Arming the drain pauses new reads but permits already admitted writes from the
 * caller's ordered writer. It arms a physical deadline even if application setup or
 * cleanup has not completed. The first valid drain request wins; another request
 * cannot extend the deadline. The caller follows with the normal drained close.
 * Expiry closes the physical connection with a
 * {@link com.tenio.core.transport.channel.TransportDrainDeadlineException}; it does not
 * cancel application cleanup or imply peer acknowledgement.
 *
 * @since 2.0.0
 */
public interface DrainableTransportConnection extends TransportConnection {

    /**
     * Arms the physical drain once, without blocking or closing the application executor.
     *
     * @param maximumWait positive drain duration, at most five seconds
     * @throws IllegalArgumentException if the duration is outside that interval
     * @throws NullPointerException     if the duration is null
     */
    void beginDrain(Duration maximumWait);
}

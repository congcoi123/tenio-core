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

package com.tenio.core.transport.channel;

import java.nio.channels.SelectionKey;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Exact, idempotent retirement token shared by selector and connection owners.
 *
 * @since 2.0.0
 */
public final class ReliableStreamRegistration {
    private final ReliableStreamConnectionLifecycle lifecycle;
    private final SelectionKey key;
    private final SelectorSocketChannelReliableStream stream;
    private final long generation;
    private final AtomicBoolean retired = new AtomicBoolean();

    /**
     * Captures one generation-fenced lifecycle registration.
     *
     * @param lifecycle owner of selector registrations
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @param generation positive generation fencing a registration or connection binding
     */
    public ReliableStreamRegistration(ReliableStreamConnectionLifecycle lifecycle,
            SelectionKey key, SelectorSocketChannelReliableStream stream, long generation) {
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle");
        this.key = Objects.requireNonNull(key, "key");
        this.stream = Objects.requireNonNull(stream, "stream");
        this.generation = generation;
    }

    /**
     * Retires this exact generation once. Does not close the underlying socket.
     *
     * @return true if the registration was still current and was retired
     */
    public boolean retire() {
        if (!retired.compareAndSet(false, true)) {
            return false;
        }
        return lifecycle.retire(key, stream, generation);
    }

    /**
     * Checks whether lifecycle ownership of the exact registration has ended.
     *
     * @return true if the handle no longer owns its registration
     */
    public boolean isRetired() {
        return retired.get() || !lifecycle.isRegistered(key, stream, generation);
    }
}

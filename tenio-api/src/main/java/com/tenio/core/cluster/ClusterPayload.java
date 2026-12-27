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

package com.tenio.core.cluster;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Immutable application bytes exchanged with a cluster peer.
 *
 * @since 2.0.0
 */
public final class ClusterPayload {

    private final byte[] bytes;

    /**
     * Copies the remaining bytes from the supplied buffer without advancing it.
     *
     * @param source buffer containing the encoded application payload
     * @throws NullPointerException if the buffer is null
     */
    public ClusterPayload(ByteBuffer source) {
        ByteBuffer view = Objects.requireNonNull(source, "source").duplicate();
        bytes = new byte[view.remaining()];
        view.get(bytes);
    }

    /**
     * Reports the encoded size for admission and accounting.
     *
     * @return the number of payload bytes
     */
    public int size() {
        return bytes.length;
    }

    /**
     * Opens a read-only view positioned at the first byte.
     * Each call returns an independent cursor over the immutable payload.
     *
     * @return a read-only buffer with all payload bytes remaining
     */
    public ByteBuffer bytes() {
        return ByteBuffer.wrap(bytes).asReadOnlyBuffer();
    }
}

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
import java.nio.ReadOnlyBufferException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Exercises the immutable payload and exact route used by the cluster request contract.
 */
final class ClusterRequestTest {

    /**
     * Creates a test instance for JUnit.
     */
    ClusterRequestTest() {
    }

    /**
     * Copies a direct buffer's selected range and keeps each read cursor independent.
     */
    @Test
    void payloadOwnsItsBytesAndUsesIndependentCursors() {
        ByteBuffer source = ByteBuffer.allocateDirect(4);
        source.put(new byte[] {1, 2, 3, 4}).position(1).limit(3);

        ClusterPayload payload = new ClusterPayload(source);

        assertEquals(1, source.position());
        assertEquals(3, source.limit());
        assertEquals(2, payload.size());
        source.put(1, (byte) 9);

        ByteBuffer first = payload.bytes();
        assertThrows(ReadOnlyBufferException.class, () -> first.put((byte) 8));
        assertEquals((byte) 2, first.get());
        byte[] bytes = new byte[2];
        payload.bytes().get(bytes);
        assertArrayEquals(new byte[] {2, 3}, bytes);
    }

    /**
     * Preserves case in a route and rejects ambiguous or missing values.
     */
    @Test
    void requestUsesAnExactNonblankRoute() {
        ClusterPayload payload = new ClusterPayload(ByteBuffer.allocate(0));
        ClusterRequest request = new ClusterRequest("border/View", payload);

        assertEquals("border/View", request.route());
        assertEquals(0, request.payload().size());
        assertSame(payload, request.payload());
        assertThrows(IllegalArgumentException.class, () -> new ClusterRequest(" ", payload));
        assertThrows(IllegalArgumentException.class, () -> new ClusterRequest(" border/View", payload));
        assertThrows(IllegalArgumentException.class, () -> new ClusterRequest("border/View ", payload));
        assertThrows(NullPointerException.class, () -> new ClusterRequest(null, payload));
        assertThrows(NullPointerException.class, () -> new ClusterRequest("border/View", null));
    }
}

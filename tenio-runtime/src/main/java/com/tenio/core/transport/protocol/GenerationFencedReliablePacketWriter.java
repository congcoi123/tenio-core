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

package com.tenio.core.transport.protocol;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.LongSupplier;

/**
 * Prevents a dispatcher tied to an obsolete Stream connection generation from
 * submitting additional writes after a replacement connection is published.
 * Writes already accepted by the delegate are allowed to finish on their
 * original connection and retain the delegate's completion semantics.
 *
 * @since 2.0.0
 */
public final class GenerationFencedReliablePacketWriter implements ReliablePacketWriter {

    private final ReliablePacketWriter delegate;
    private final LongSupplier currentGeneration;
    private final long expectedGeneration;

    /**
     * Wraps a physical writer so an obsolete logical generation cannot dispatch a write.
     *
     * @param delegate writer bound to one physical connection
     * @param currentGeneration supplies the currently published connection generation
     * @param expectedGeneration generation captured when this writer was created
     */
    public GenerationFencedReliablePacketWriter(ReliablePacketWriter delegate,
            LongSupplier currentGeneration, long expectedGeneration) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.currentGeneration = Objects.requireNonNull(currentGeneration, "currentGeneration");
        if (expectedGeneration < 0) {
            throw new IllegalArgumentException("expectedGeneration cannot be negative");
        }
        this.expectedGeneration = expectedGeneration;
    }

    @Override
    public CompletionStage<Void> write(ByteBuffer encodedPacket) {
        Objects.requireNonNull(encodedPacket, "encodedPacket");
        if (currentGeneration.getAsLong() != expectedGeneration) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Stream connection generation is no longer current"));
        }
        return delegate.write(encodedPacket);
    }
}

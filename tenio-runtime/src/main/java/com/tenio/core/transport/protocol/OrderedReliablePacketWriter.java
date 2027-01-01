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
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/

package com.tenio.core.transport.protocol;

import com.tenio.core.transport.channel.ReliableStream;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;

/**
 * Serializes packet writes and closes the stream only after accepted writes complete.
 *
 * @since 2.0.0
 */
public final class OrderedReliablePacketWriter implements ReliablePacketWriter {

    private final ReliableStream stream;
    private final int maxPackets;
    private final int maxBytes;
    private final boolean snapshotPackets;
    private int pendingPackets;
    private int pendingBytes;
    private CompletableFuture<Void> tail;
    private boolean closing;
    private CompletionStage<Void> closeResult;

    /**
     * Creates an ordered packet writer using the default bounded queue.
     *
     * @param stream exact reliable stream instance
     */
    public OrderedReliablePacketWriter(ReliableStream stream) {
        this(stream, Integer.MAX_VALUE, Integer.MAX_VALUE, false);
    }

    /**
     * Creates a writer with bounded admission and defensive copies of accepted packets.
     * Limits include the write in flight. Exhausted capacity rejects only the new write;
     * the caller must handle the refusal, not assume delivery.
     *
     * @param stream delegate
     * @param maxPackets maximum outstanding packets
     * @param maxBytes maximum outstanding packet bytes
     */
    public OrderedReliablePacketWriter(ReliableStream stream, int maxPackets, int maxBytes) {
        this(stream, maxPackets, maxBytes, true);
    }

    private OrderedReliablePacketWriter(ReliableStream stream, int maxPackets, int maxBytes,
                                      boolean snapshotPackets) {
        this.tail = CompletableFuture.completedFuture(null);
        this.stream = Objects.requireNonNull(stream, "stream");
        if (maxPackets < 1 || maxBytes < 1) {
            throw new IllegalArgumentException("Positive packet writer limits are required");
        }
        this.maxPackets = maxPackets;
        this.maxBytes = maxBytes;
        this.snapshotPackets = snapshotPackets;
    }

    /**
     * Reserves the write before calling the delegate. The returned stage exposes
     * completion, not cancellation of the underlying local write.
     */
    @Override
    public CompletionStage<Void> write(ByteBuffer encodedPacket) {
        Objects.requireNonNull(encodedPacket, "encodedPacket");
        CompletableFuture<Void> ready = new CompletableFuture<>();
        CompletionStage<Void> result;
        synchronized (this) {
            if (closing) {
                return CompletableFuture.failedStage(
                        new IllegalStateException("Writer is closing; packet was not accepted"));
            }
            int length = encodedPacket.remaining();
            if (snapshotPackets && (pendingPackets >= maxPackets || length > maxBytes - pendingBytes)) {
                return CompletableFuture.failedStage(
                        new RejectedExecutionException("Staged packet writer capacity exceeded"));
            }
            ByteBuffer view = encodedPacket.asReadOnlyBuffer();
            if (snapshotPackets) {
                view = ByteBuffer.allocate(length).put(view).flip().asReadOnlyBuffer();
                pendingPackets++;
                pendingBytes += length;
            }
            ByteBuffer packet = view;
            tail = tail.thenCompose(ignored -> ready)
                    .thenCompose(ignored -> Objects.requireNonNull(stream.write(packet), "stream.write result"));
            if (snapshotPackets) {
                tail = tail.whenComplete((ignored, failure) -> release(length));
            }
            result = tail.minimalCompletionStage();
        }
        // Publish the new tail before permitting any synchronous delegate callback.
        ready.complete(null);
        return result;
    }

    private synchronized void release(int length) {
        pendingPackets--;
        pendingBytes -= length;
    }

    /**
     * Rejects later writes and closes the stream after all previously accepted writes finish.
     *
     * @return shared completion of accepted writes and local stream closure
     */
    public CompletionStage<Void> closeAsync() {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        CompletionStage<Void> result;
        synchronized (this) {
            if (closeResult != null) {
                return closeResult;
            }
            closing = true;
            closeResult = tail.thenCompose(ignored -> ready)
                    .thenCompose(ignored -> Objects.requireNonNull(stream.closeAsync(),
                            "stream.closeAsync result"))
                    .minimalCompletionStage();
            result = closeResult;
        }
        ready.complete(null);
        return result;
    }
}

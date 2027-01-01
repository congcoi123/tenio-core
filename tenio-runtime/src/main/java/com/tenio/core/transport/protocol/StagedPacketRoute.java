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

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Owns one staged byte stream and its bounded application handoff.
 *
 * @since 2.0.0
 */
public final class StagedPacketRoute implements ReliablePacketWriter {
    /**
     * Maximum queued writes on one staging route.
     */
    private static final int MAX_PENDING_WRITES = 128;
    /**
     * Maximum queued write bytes on one staging route.
     */
    private static final int MAX_PENDING_WRITE_BYTES = 256 * 1024;
    private final ReliableStream stream;
    private final ReliablePacketStream packets;
    private final AtomicBoolean closing;
    private final CompletableFuture<Void> finished;
    private final CompletionStage<Void> endView;
    private final SerialPacketIngress ingress;

    /**
     * Attaches an exclusive listener. The owner supplies an asynchronous executor
     * that remains available until this route terminates. The consumer sees copied,
     * arbitrary stream chunks rather than framed packets.
     *
     * @param stream established stream; its owner must close it if attachment throws
     * @param executor application executor
     * @param consumer consumes bytes in order
     * @param maxChunks outstanding input chunk budget
     * @param maxBytes outstanding input byte budget
     */
    public StagedPacketRoute(ReliableStream stream, Executor executor, Consumer<byte[]> consumer,
            int maxChunks, int maxBytes) {
        this.closing = new AtomicBoolean();
        this.finished = new CompletableFuture<>();
        this.endView = finished.minimalCompletionStage();
        this.stream = Objects.requireNonNull(stream, "stream");
        ingress = new SerialPacketIngress(executor, consumer, maxChunks, maxBytes);
        packets = ReliablePacketStream.attachBounded(stream, this::accept, this::finishIngress,
                MAX_PENDING_WRITES, MAX_PENDING_WRITE_BYTES);
        ingress.termination().whenComplete((ignored, failure) -> {
            if (failure == null) {
                finished.complete(null);
            } else {
                closeAfterFailure(stream, failure);
            }
        });
    }

    private void accept(byte[] bytes) {
        try {
            ingress.submit(bytes);
        } catch (RuntimeException failure) {
            // No bytes can be skipped on an ordered stream.
            finishIngress(failure);
        }
    }

    private void finishIngress(Throwable cause) {
        closing.set(true);
        ingress.finish(cause);
    }

    private void closeAfterFailure(ReliableStream stream, Throwable primary) {
        // The ordered writer cannot drain a failed write tail. Ensure the physical
        // stream also receives a close request when application intake has failed.
        try {
            Objects.requireNonNull(stream.closeAsync(), "stream close stage")
                    .whenComplete((ignored, ignoredCloseFailure) -> finished.completeExceptionally(primary));
        } catch (RuntimeException ignoredCloseFailure) {
            finished.completeExceptionally(primary);
        }
    }

    @Override
    public CompletionStage<Void> write(ByteBuffer encodedPacket) {
        if (closing.get()) {
            return CompletableFuture.failedStage(new WriteAfterCloseException());
        }
        return packets.write(encodedPacket);
    }

    /**
     * Stops accepting new writes and drains accepted writes. Completion also waits
     * for the application ingress to finish, not just for the socket to close.
     *
     * @return the shared end result
     */
    public CompletionStage<Void> closeAsync() {
        if (closing.compareAndSet(false, true)) {
            try {
                packets.closeAsync().whenComplete((ignored, failure) -> finishWriterClose(failure));
            } catch (RuntimeException failure) {
                finishWriterClose(failure);
            }
        }
        return endView;
    }

    private void finishWriterClose(Throwable failure) {
        Throwable cause = failure;
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (!(cause instanceof WriteAfterCloseException)) {
            finishIngress(failure);
            return;
        }
        // A write was rejected before sending bytes because the physical stream was
        // closing. The failed writer tail cannot drain; use the actual socket close
        // outcome instead. Never count an orderly EOF as a failed retirement, and
        // never report success until the physical close and input callbacks finish.
        try {
            stream.closeAsync().whenComplete((ignored, closeFailure) -> finishIngress(closeFailure));
        } catch (RuntimeException closeFailure) {
            finishIngress(closeFailure);
        }
    }

    /**
     * Reports the shared result for orderly completion or a terminal failure.
     *
     * @return the shared result for orderly completion or a terminal failure
     */
    public CompletionStage<Void> termination() {
        return endView;
    }
}

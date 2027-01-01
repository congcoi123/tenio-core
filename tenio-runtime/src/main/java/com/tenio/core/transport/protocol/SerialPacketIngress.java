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

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Bounded, FIFO handoff from one physical stream to its application packet consumer.
 * The connection owner supplies an asynchronous executor and observes termination;
 * this queue owns neither the executor nor the stream.
 *
 * @since 2.0.0
 */
public final class SerialPacketIngress {
    private final Object lock;
    private final ArrayDeque<byte[]> pending;
    private final Executor executor;
    private final Consumer<byte[]> consumer;
    private final int maxChunks;
    private final int maxBytes;
    private final CompletableFuture<Void> ended;
    private final CompletionStage<Void> endView;
    private int acceptedChunks;
    private int acceptedBytes;
    private boolean scheduled;
    private boolean finishing;
    private boolean resultClaimed;
    private Throwable failure;

    /**
     * Creates the serial handoff. Both limits include an executing callback.
     *
     * @param executor application executor, which must live until termination completes
     * @param consumer consumes bytes in submit order, without concurrent calls
     * @param maxChunks maximum number of outstanding nonempty chunks
     * @param maxBytes maximum aggregate outstanding bytes
     */
    public SerialPacketIngress(Executor executor, Consumer<byte[]> consumer,
            int maxChunks, int maxBytes) {
        this.lock = new Object();
        this.pending = new ArrayDeque<>();
        this.ended = new CompletableFuture<>();
        this.endView = ended.minimalCompletionStage();
        this.executor = Objects.requireNonNull(executor, "executor");
        this.consumer = Objects.requireNonNull(consumer, "consumer");
        if (maxChunks < 1 || maxBytes < 1) {
            throw new IllegalArgumentException("Positive ingress limits are required");
        }
        this.maxChunks = maxChunks;
        this.maxBytes = maxBytes;
    }

    /**
     * Transfers ownership of one copied transport chunk. The caller must not mutate
     * the array after submission. Rejected capacity is not queued; the connection
     * owner must terminate the stream rather than silently skip any stream bytes.
     *
     * @param chunk transport chunk in stream order
     * @throws RejectedExecutionException if a limit is reached or scheduling is rejected
     * @throws IllegalStateException if the handoff is already finishing
     */
    public void submit(byte[] chunk) {
        Objects.requireNonNull(chunk, "chunk");
        boolean start;
        synchronized (lock) {
            if (finishing) {
                throw new IllegalStateException("Packet ingress is finishing");
            }
            if (chunk.length == 0) {
                return;
            }
            if (acceptedChunks >= maxChunks || chunk.length > maxBytes - acceptedBytes) {
                throw new RejectedExecutionException("Packet ingress capacity exceeded");
            }
            pending.addLast(chunk);
            acceptedChunks++;
            acceptedBytes += chunk.length;
            start = !scheduled;
            scheduled = true;
        }
        if (start) {
            try {
                executor.execute(this::drain);
            } catch (RuntimeException rejected) {
                boolean complete;
                Throwable outcome;
                synchronized (lock) {
                    scheduled = false;
                    stopWithFailure(rejected);
                    complete = claimResult();
                    outcome = failure;
                }
                publish(complete, outcome);
                throw rejected;
            }
        }
    }

    /**
     * Stops admission and lets the active callback finish. A normal stream EOF also
     * drains all accepted chunks. A failed stream discards queued chunks.
     *
     * @param cause null on orderly EOF, otherwise the stream failure
     * @return the shared outcome, completing after no further consumer call is possible
     */
    public CompletionStage<Void> finish(Throwable cause) {
        boolean complete;
        Throwable outcome;
        synchronized (lock) {
            if (resultClaimed) {
                return endView;
            }
            finishing = true;
            if (cause != null) {
                stopWithFailure(cause);
            }
            complete = claimResult();
            outcome = failure;
        }
        publish(complete, outcome);
        return endView;
    }

    /**
     * Reports an observation of EOF, failed intake, or application callback failure.
     *
     * @return an observation of EOF, failed intake, or application callback failure
     */
    public CompletionStage<Void> termination() {
        return endView;
    }

    private void drain() {
        while (true) {
            byte[] chunk;
            boolean complete = false;
            Throwable outcome = null;
            synchronized (lock) {
                chunk = pending.pollFirst();
                if (chunk == null) {
                    scheduled = false;
                    complete = claimResult();
                    outcome = failure;
                }
            }
            if (chunk == null) {
                publish(complete, outcome);
                return;
            }

            Throwable callbackFailure = null;
            try {
                consumer.accept(chunk);
            } catch (RuntimeException | Error cause) {
                callbackFailure = cause;
            }
            synchronized (lock) {
                acceptedChunks--;
                acceptedBytes -= chunk.length;
                if (callbackFailure != null) {
                    stopWithFailure(callbackFailure);
                }
            }
        }
    }

    private void stopWithFailure(Throwable cause) {
        finishing = true;
        if (failure == null) {
            failure = cause;
        }
        byte[] discarded;
        while ((discarded = pending.pollFirst()) != null) {
            acceptedChunks--;
            acceptedBytes -= discarded.length;
        }
    }

    private boolean claimResult() {
        if (finishing && !scheduled && !resultClaimed) {
            resultClaimed = true;
            return true;
        }
        return false;
    }

    private void publish(boolean complete, Throwable outcome) {
        if (complete) {
            if (outcome == null) {
                ended.complete(null);
            } else {
                ended.completeExceptionally(outcome);
            }
        }
    }
}

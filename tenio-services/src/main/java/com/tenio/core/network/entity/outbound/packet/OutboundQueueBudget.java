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

package com.tenio.core.network.entity.outbound.packet;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared logical workload budget for reliable connection queues, including their Datagram companions.
 * Each admitted packet is charged its serialized payload and an estimated fixed entry overhead.
 * This is a hard admission accounting limit, not a measurement of all JVM or native allocations.
 * No global queue lock or eager allocation is required.
 *
 * @since 2.0.0
 */
public final class OutboundQueueBudget {

    /** Fraction of the effective JVM heap used as the logical shared outbound budget. */
    private static final long HEAP_DIVISOR = 8;
    /** Upper automatic budget even when the JVM has a very large heap. */
    private static final long MAX_AUTO_BYTES = 256L * 1024 * 1024;
    /** Per-packet allowance prevents zero-length and tiny packets bypassing aggregate accounting. */
    private static final long ENTRY_OVERHEAD_BYTES = 128;

    private final long capacity;
    private final AtomicLong used;

    /**
     * Creates a shared budget, initially empty.
     *
     * @param capacity positive logical byte ceiling
     */
    public OutboundQueueBudget(long capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("Expected positive shared outbound capacity");
        }
        this.capacity = capacity;
        used = new AtomicLong();
    }

    /**
     * Returns the conservative automatic budget for an effective JVM heap.
     *
     * @param heapBytes positive effective maximum heap
     * @return bounded logical workload capacity
     */
    public static long capacityForHeap(long heapBytes) {
        if (heapBytes < 1) {
            throw new IllegalArgumentException("Expected positive effective heap");
        }
        return Math.max(1, Math.min(MAX_AUTO_BYTES, heapBytes / HEAP_DIVISOR));
    }

    /**
     * Returns the aggregate logical charge of one packet.
     *
     * @param payloadBytes serialized payload length
     * @return logical bytes including estimated entry overhead
     */
    public static long packetCharge(int payloadBytes) {
        if (payloadBytes < 0) {
            throw new IllegalArgumentException("Negative payload bytes");
        }
        return payloadBytes + ENTRY_OVERHEAD_BYTES;
    }

    /**
     * Reads the current aggregate workload reservation.
     *
     * @return reserved logical bytes, including in-flight queue heads
     */
    public long usedBytes() {
        return used.get();
    }

    /**
     * Reads the shared admission ceiling.
     *
     * @return immutable logical capacity in bytes
     */
    public long capacityBytes() {
        return capacity;
    }

    /**
     * Atomically admits additional logical bytes, or refuses without changing the reservation.
     *
     * @param bytes additional charge; nonpositive changes require no reservation
     * @return true when the charge is admitted
     */
    boolean reserve(long bytes) {
        if (bytes <= 0) {
            return true;
        }
        long current;
        do {
            current = used.get();
            if (bytes > capacity - current) {
                return false;
            }
        } while (!used.compareAndSet(current, current + bytes));
        return true;
    }

    /**
     * Returns a positive charge exactly once; nonpositive values are ignored.
     *
     * @param bytes logical charge to return
     */
    void release(long bytes) {
        if (bytes <= 0) {
            return;
        }
        long current;
        do {
            current = used.get();
            if (current < bytes) {
                throw new IllegalStateException("Shared outbound accounting underflow");
            }
        } while (!used.compareAndSet(current, current - bytes));
    }
}

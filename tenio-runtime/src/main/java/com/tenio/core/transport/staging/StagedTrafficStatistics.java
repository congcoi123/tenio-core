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

package com.tenio.core.transport.staging;

import com.tenio.core.transport.channel.WriteAfterCloseException;

/**
 * Bounded, endpoint-scoped statistics for the explicitly enabled staged listener.
 *
 * @since 2.0.0
 */
final class StagedTrafficStatistics {

    /**
     * Number of logarithmic callback latency buckets.
     */
    private static final int BUCKET_COUNT = Long.SIZE;

    /**
     * Divisor for computing the nearest-rank 99th percentile.
     */
    private static final int PERCENTILE_DIVISOR = 100;

    /**
     * Index of the saturated callback latency bucket.
     */
    private static final int LAST_BUCKET_INDEX = Long.SIZE - 1;

    private final long[] callbackBuckets;
    private long inputChunks;
    private long inputBytes;
    private long failedCallbacks;
    private long callbackMaxNanos;
    private long completedWrites;
    private long completedWriteBytes;
    private long rejectedClosingWrites;
    private long otherFailedWrites;

    /** Creates the bounded callback timing histogram. */
    StagedTrafficStatistics() {
        this.callbackBuckets = new long[BUCKET_COUNT];
    }

    synchronized void recordInput(int length, long elapsedNanos, boolean succeeded) {
        long nanos = Math.max(0, elapsedNanos);
        int bucket = nanos == 0 ? 0 : BUCKET_COUNT - Long.numberOfLeadingZeros(nanos);
        callbackBuckets[bucket]++;
        inputChunks++;
        inputBytes += length;
        callbackMaxNanos = Math.max(callbackMaxNanos, nanos);
        if (!succeeded) {
            failedCallbacks++;
        }
    }

    synchronized void recordWrite(int length, Throwable failure) {
        if (failure == null) {
            completedWrites++;
            completedWriteBytes += length;
        } else if (failure instanceof WriteAfterCloseException) {
            rejectedClosingWrites++;
        } else {
            otherFailedWrites++;
        }
    }

    synchronized StreamPacketEndpoint.TrafficSnapshot snapshot() {
        return new StreamPacketEndpoint.TrafficSnapshot(inputChunks, inputBytes, failedCallbacks,
                percentile99UpperNanos(), callbackMaxNanos, completedWrites, completedWriteBytes,
                rejectedClosingWrites, otherFailedWrites);
    }

    private long percentile99UpperNanos() {
        if (inputChunks == 0) {
            return 0;
        }
        long rank = inputChunks - inputChunks / PERCENTILE_DIVISOR;
        long covered = 0;
        for (int bucket = 0; bucket < callbackBuckets.length; bucket++) {
            covered += callbackBuckets[bucket];
            if (covered >= rank) {
                long upper = bucket == LAST_BUCKET_INDEX ? Long.MAX_VALUE : (1L << bucket) - 1;
                return Math.min(upper, callbackMaxNanos);
            }
        }
        return callbackMaxNanos;
    }
}

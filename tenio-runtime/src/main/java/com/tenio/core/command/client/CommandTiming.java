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

package com.tenio.core.command.client;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.LongAdder;

/**
 * Optional fixed-size duration histogram; never allocated for unmonitored dispatch.
 */
final class CommandTiming {

    /**
     * Number of logarithmic buckets for positive nanosecond durations.
     */
    private static final int BUCKET_COUNT = Long.SIZE;

    /**
     * Quantile used to estimate the command latency upper bound.
     */
    private static final double P95_QUANTILE = 0.95;

    /**
     * Highest logarithmic bucket index.
     */
    private static final int LAST_BUCKET_INDEX = Long.SIZE - 1;

    /**
     * First bucket whose upper bound cannot fit in a positive signed long.
     */
    private static final int SATURATED_BUCKET_INDEX = Long.SIZE - 2;

    private final LongAdder completed;
    private final LongAdder failures;
    private final LongAdder total;
    private final AtomicLong maximum;
    private final AtomicLongArray buckets;

    /** Creates empty counters and fixed duration histogram buckets. */
    CommandTiming() {
        this.completed = new LongAdder();
        this.failures = new LongAdder();
        this.total = new LongAdder();
        this.maximum = new AtomicLong();
        this.buckets = new AtomicLongArray(BUCKET_COUNT);
    }

    void record(long nanos, boolean successful) {
        long duration = Math.max(0, nanos);
        int bucket = duration == 0 ? 0 : LAST_BUCKET_INDEX - Long.numberOfLeadingZeros(duration);
        buckets.incrementAndGet(bucket);
        total.add(duration);
        maximum.accumulateAndGet(duration, Math::max);
        if (!successful) {
            failures.increment();
        }
        completed.increment();
    }

    ClientCommandManager.ExecutionStatistics snapshot(int outstanding) {
        long count = completed.sum();
        long target = (long) Math.ceil(count * P95_QUANTILE);
        long seen = 0, p95 = 0;
        if (count > 0) {
            for (int i = 0; i < buckets.length(); i++) {
                seen += buckets.get(i);
                if (seen >= target) {
                    p95 = i >= SATURATED_BUCKET_INDEX ? Long.MAX_VALUE : 1L << (i + 1);
                    break;
                }
            }
        }
        return new ClientCommandManager.ExecutionStatistics(
                count,
                failures.sum(),
                count == 0 ? 0 : total.sum() / count,
                p95,
                maximum.get(),
                outstanding);
    }
}

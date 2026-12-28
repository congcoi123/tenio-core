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

package com.tenio.core.network.entity.connection.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * Verifies rate-limited warnings for actual production outbound rejection.
 *
 * @since 2.0.0
 */
class OutboundRejectionWarningTest {

    /**
     * Creates the fixture.
     */
    OutboundRejectionWarningTest() {
    }

    /** The first rejection and the first one after the interval warn immediately. */
    @Test
    void firstAndNextIntervalWarningsAreAllowed() {
        var clock = new AtomicLong();
        var gate = new OutboundRejectionWarning(clock::get);
        assertTrue(gate.shouldWarn());
        assertFalse(gate.shouldWarn());
        clock.set(TimeUnit.SECONDS.toNanos(30) - 1);
        assertFalse(gate.shouldWarn());
        clock.incrementAndGet();
        assertTrue(gate.shouldWarn());
        assertFalse(gate.shouldWarn());
    }

    /**
     * Concurrent callers share one warning slot without dropping rejection accounting.
     *
     * @throws InterruptedException if a fixture thread is interrupted
     */
    @Test
    void concurrentCallsReserveOneSlot() throws InterruptedException {
        var gate = new OutboundRejectionWarning(() -> 0L);
        var ready = new CountDownLatch(1);
        var warnings = new AtomicInteger();
        var callers = new ArrayList<Thread>();
        for (int i = 0; i < 16; i++) {
            callers.add(Thread.startVirtualThread(() -> {
                try {
                    ready.await();
                    if (gate.shouldWarn()) {
                        warnings.incrementAndGet();
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        ready.countDown();
        for (var caller : callers) {
            caller.join();
        }
        assertEquals(1, warnings.get());
    }
}

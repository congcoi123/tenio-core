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

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Rate-limits actual outbound capacity or policy rejection warnings per connection.
 * The first rejection warns immediately, then at most once per 30 seconds.
 * No backlog threshold, background task or timer is required.
 *
 * @since 2.0.0
 */
final class OutboundRejectionWarning {

    /**
     * Minimum time between outbound rejection reminders.
     */
    private static final long REMINDER_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(30);
    private final LongSupplier clock;
    private volatile boolean warned;
    private volatile long lastWarningNanos;

    /**
     * Creates a gate using the supplied monotonic clock.
     *
     * @param clock monotonic nanosecond clock
     */
    OutboundRejectionWarning(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * Reserves the next available warning slot.
     *
     * @return true when the actual rejection should be logged
     */
    boolean shouldWarn() {
        long now = clock.getAsLong();
        if (warned && now - lastWarningNanos < REMINDER_INTERVAL_NANOS) {
            return false;
        }
        synchronized (this) {
            if (warned && now - lastWarningNanos < REMINDER_INTERVAL_NANOS) {
                return false;
            }
            lastWarningNanos = now;
            warned = true;
            return true;
        }
    }
}

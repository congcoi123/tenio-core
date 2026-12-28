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

import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;

/**
 * Historical Zero writer backlog warnings. Retains the old threshold and reminder behavior
 * without configuring production connections. Weak keys avoid retaining finished fixtures.
 *
 * @since 2.0.0
 */
public final class HistoricalOutboundWarnings {

    private static final int HISTORICAL_THRESHOLD = 10;
    private final Map<Connection, Entry> warnings = new WeakHashMap<>();

    /**
     * Creates an independent warning registry for one historical writer.
     */
    public HistoricalOutboundWarnings() {
    }

    /**
     * Configures a fixture connection and clock. Non-positive thresholds disable warnings.
     *
     * @param connection fixture connection
     * @param threshold backlog depth at which to warn
     * @param clock monotonic fixture clock
     */
    public synchronized void configure(Connection connection, int threshold, LongSupplier clock) {
        warnings.put(connection, new Entry(threshold > 0 ? new SlowQueueWarning(threshold, clock) : null));
    }

    private synchronized SlowQueueWarning warning(Connection connection) {
        return warnings.computeIfAbsent(connection,
                ignored -> new Entry(new SlowQueueWarning(HISTORICAL_THRESHOLD))).warning();
    }

    /**
     * Observes a backlog without consuming a warning slot.
     *
     * @param connection fixture connection
     * @return backlog at or above the configured threshold, otherwise zero
     */
    public int remaining(Connection connection) {
        var warning = warning(connection);
        if (warning == null) {
            return 0;
        }
        int remaining = ConnectionContext.require(connection).fetchOutboundQueue().getSnapshotSize();
        return remaining >= warning.threshold() ? remaining : 0;
    }

    /**
     * Polls a warning after a successful historical enqueue.
     *
     * @param connection fixture connection
     * @return backlog when a warning is due, otherwise zero
     */
    public int poll(Connection connection) {
        var warning = warning(connection);
        if (warning == null) {
            return 0;
        }
        int remaining = ConnectionContext.require(connection).fetchOutboundQueue().getSnapshotSize();
        return warning.shouldWarn(remaining) ? remaining : 0;
    }

    /**
     * Holds a nullable gate so explicitly disabled fixtures remain disabled.
     *
     * @param warning the configured warning gate, or null when disabled
     */
    private record Entry(SlowQueueWarning warning) {
    }
}

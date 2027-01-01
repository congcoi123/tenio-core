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

package com.tenio.core.network;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Checks active reliable writes and terminal responses from a single timer per network. */
final class OutboundWriteDeadlines implements AutoCloseable {

    /** Maximum normal local write duration, in seconds. */
    static final int DEFAULT_WRITE_SECONDS = 30;

    /** Maximum terminal response duration from admission, in seconds. */
    static final int DEFAULT_FINAL_SECONDS = 5;

    /** Ordinary deadline inspection interval, in milliseconds. */
    private static final long SCAN_MILLIS = 250;

    private final Set<ReliableOutboundRoute> active;
    private final ScheduledThreadPoolExecutor timer;
    private final long writeNanos;
    private final long finalNanos;
    private boolean started;

    OutboundWriteDeadlines(int writeSeconds, int finalSeconds) {
        this.active = ConcurrentHashMap.newKeySet();
        this.timer = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().daemon().name("tenio-outbound-deadlines").factory());
        this.writeNanos = TimeUnit.SECONDS.toNanos(writeSeconds);
        this.finalNanos = TimeUnit.SECONDS.toNanos(finalSeconds);
    }

    synchronized void track(ReliableOutboundRoute route) {
        if (timer.isShutdown()) {
            return;
        }
        active.add(route);
        if (!started) {
            timer.scheduleWithFixedDelay(this::scan, SCAN_MILLIS, SCAN_MILLIS, TimeUnit.MILLISECONDS);
            started = true;
        }
    }

    void untrack(ReliableOutboundRoute route) {
        active.remove(route);
    }

    private void scan() {
        long now = System.nanoTime();
        active.forEach(route -> route.checkDeadlines(now, writeNanos, finalNanos));
    }

    @Override
    public synchronized void close() {
        timer.shutdownNow();
        active.clear();
    }
}

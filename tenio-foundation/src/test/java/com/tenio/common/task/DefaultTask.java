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

package com.tenio.common.task;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Scheduled task fixture used to exercise normal task manager lifecycle. */
class DefaultTask implements Task {

    /** Delay before the fixture task runs, in seconds. */

    public static final int DELAY_SECOND = 10;

    /** Maximum time for fixture shutdown, in seconds. */
    private static final int SHUTDOWN_SECONDS = 5;

    private final ScheduledExecutorService executor;
    private ScheduledFuture<?> scheduler;

    /** Constructs an idle scheduler; no worker starts until the task is run. */
    DefaultTask() {
        executor = Executors.newSingleThreadScheduledExecutor();
    }

    @Override
    public void run() {
        scheduler = executor.schedule(() -> { }, DELAY_SECOND, TimeUnit.SECONDS);
    }

    @Override
    public ScheduledFuture<?> getScheduler() {
        return scheduler;
    }

    @Override
    public void shutdown() {
        if (scheduler != null) {
            scheduler.cancel(true);
        }
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(SHUTDOWN_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Fixture scheduler did not terminate");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while stopping fixture scheduler", exception);
        }
    }
}

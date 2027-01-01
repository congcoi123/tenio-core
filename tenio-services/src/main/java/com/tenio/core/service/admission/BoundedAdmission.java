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

package com.tenio.core.service.admission;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Starts one virtual thread per accepted admission, with no pending-request queue.
 * Capacity counts actual live tasks, including a task blocked on application I/O or ignoring
 * interruption. In the runtime, one shared instance admits initial reliable login, recovery
 * and Datagram companion-authentication tasks. Established application commands, connections
 * waiting for input, and retained Players are not admission tasks. Capacity is released in
 * the task's finally block when it exits, not when a Connection or Player is detached.
 * An inactive, full or closed service rejects synchronously; inactive and closed are not saturation.
 *
 * @since 2.0.0
 */
public final class BoundedAdmission {

    private final int capacity;
    private final Set<Thread> active;
    private boolean accepting;
    private boolean closed;
    private long rejected;

    /**
     * Creates the fixed live-admission limit, initially inactive.
     *
     * @param capacity maximum number of concurrent admission tasks
     */
    public BoundedAdmission(int capacity) {
        this.active = new HashSet<>();
        if (capacity < 1) {
            throw new IllegalArgumentException("Admission concurrency must be positive");
        }
        this.capacity = capacity;
    }

    /**
     * Enables admission; a closed service cannot be reopened.
     */
    public synchronized void activate() {
        if (closed) {
            throw new IllegalStateException("Admission service is closed");
        }
        accepting = true;
    }

    /**
     * Checks whether new tasks can enter.
     *
     * @return whether the service accepts new work
     */
    public synchronized boolean isActivated() {
        return accepting && !closed;
    }

    /**
     * Accepts and starts a task only when an execution slot is available.
     *
     * @param work the complete admission task
     * @return the exact submission result
     */
    public synchronized SubmissionResult submit(Runnable work) {
        Objects.requireNonNull(work, "work");
        if (!accepting || closed) {
            rejected++;
            return SubmissionResult.NOT_ACCEPTING;
        }
        if (active.size() >= capacity) {
            rejected++;
            return SubmissionResult.SATURATED;
        }
        Thread thread = Thread.ofVirtual().name("tenio-admission").unstarted(() -> {
            try {
                work.run();
            } finally {
                synchronized (this) {
                    active.remove(Thread.currentThread());
                    notifyAll();
                }
            }
        });
        active.add(thread);
        try {
            thread.start();
        } catch (RuntimeException | Error failure) {
            active.remove(thread);
            throw failure;
        }
        return SubmissionResult.ACCEPTED;
    }

    /**
     * Checks whether shutdown has permanently stopped admission.
     *
     * @return whether the service is permanently closed
     */
    public synchronized boolean isClosed() {
        return closed;
    }

    /**
     * Counts tasks that still hold admission permits.
     *
     * @return count of currently executing tasks, including closing tasks
     */
    public synchronized int activeCount() {
        return active.size();
    }

    /**
     * Counts rejected admission attempts.
     *
     * @return cumulative explicitly rejected admissions
     */
    public synchronized long rejectedCount() {
        return rejected;
    }

    /**
     * Closes admission and interrupts every active task. A bounded wait does not
     * pretend that an interrupt-ignoring callback has stopped.
     *
     * @param timeout maximum total wait for other active tasks
     * @return true if there are no active tasks at completion
     */
    public boolean close(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("Negative admission shutdown timeout");
        }
        List<Thread> running;
        synchronized (this) {
            accepting = false;
            closed = true;
            running = List.copyOf(active);
        }
        running.forEach(Thread::interrupt);
        long deadline = System.nanoTime() + timeout.toNanos();
        for (Thread thread : running) {
            if (thread == Thread.currentThread()) {
                continue;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            try {
                TimeUnit.NANOSECONDS.timedJoin(thread, remaining);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return activeCount() == 0;
    }

    /**
     * Synchronous admission decision; no rejected task is queued.
     *
     * @since 2.0.0
     */
    public enum SubmissionResult {

        /**
         * A task started and owns an admission slot.
         */
        ACCEPTED,
        /**
         * Live admission capacity is exhausted.
         */
        SATURATED,
        /**
         * The service has not started or has stopped accepting tasks.
         */
        NOT_ACCEPTING
    }
}

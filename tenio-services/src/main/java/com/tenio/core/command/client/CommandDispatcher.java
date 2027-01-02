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

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Bounded virtual-thread dispatch. Ordered mailboxes share keys across command handlers. No thread
 * is created until a request is accepted. Closing discards queued work and interrupts active work;
 * handlers must cooperate with interruption and use external I/O timeouts.
 */
public final class CommandDispatcher implements AutoCloseable {

    /**
     * Default logical payload capacity of the shared command dispatcher.
     */
    public static final int DEFAULT_MAX_BYTES = 67_108_864;
    /**
     * Maximum wait for command shutdown and drain.
     */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5;
    /** Default server-wide queued plus executing invocation ceiling. */
    public static final int DEFAULT_MAX_COMMANDS = 4096;
    /** Default server-wide concurrently admitted execution lane ceiling. */
    public static final int DEFAULT_MAX_LANES = 2048;

    private int capacity;
    private int concurrency;
    private final Map<Object, Lane> lanes;
    private final Set<Thread> workers;
    private final ThreadLocal<Object> executingLane;
    private final ThreadLocal<Pending> executingWork;
    private int outstanding;
    private long outstandingBytes;
    private long maximumBytes;
    private long rejected;
    private boolean closed;

    /**
     * Creates admission limits shared by all commands using this dispatcher.
     *
     * @param capacity    maximum queued plus running invocations
     * @param concurrency maximum active workers, including ordered lanes
     */
    public CommandDispatcher(int capacity, int concurrency) {
        this.lanes = new HashMap<>();
        this.workers = new HashSet<>();
        this.executingLane = new ThreadLocal<>();
        this.executingWork = new ThreadLocal<>();
        if (concurrency <= 0 || concurrency > capacity) {
            throw new IllegalArgumentException("Expected 0 < concurrency <= capacity");
        }
        this.capacity = capacity;
        this.concurrency = concurrency;
        this.maximumBytes = DEFAULT_MAX_BYTES;
    }

    /**
     * Admits work without blocking its caller. A null key selects independent concurrent work.
     *
     * @param key          immutable lane key, or null
     * @param laneCapacity queued plus running bound for this lane
     * @param work         invocation; errors are forwarded to the thread uncaught-exception handler
     * @return whether work was admitted
     */
    public boolean submit(Object key, int laneCapacity, Runnable work) {
        return submit(key, laneCapacity, 0, work);
    }

    /**
     * Submits an already owned payload using its logical serialized length.
     *
     * @param key          lane key or null for independent execution
     * @param laneCapacity maximum work held by that lane
     * @param bytes        logical payload length
     * @param work         admitted callback
     * @return whether the work was admitted
     */
    public boolean submit(Object key, int laneCapacity, int bytes, Runnable work) {
        Objects.requireNonNull(work, "work");
        return submitPrepared(key, laneCapacity, bytes, () -> new Prepared(bytes, work));
    }

    /**
     * Reserves the original queue position before materializing a detached payload.
     * Preparation runs on the caller outside the dispatcher lock.
     *
     * @param key            lane key or null for independent execution
     * @param laneCapacity   maximum work held by the lane
     * @param estimatedBytes logical size known before preparation
     * @param preparation    produces the actual length and callback
     * @return whether the prepared work was admitted
     */
    public boolean submitPrepared(Object key, int laneCapacity, int estimatedBytes,
                                  Supplier<Prepared> preparation) {
        if (laneCapacity < 1 || estimatedBytes < 0) {
            throw new IllegalArgumentException("Invalid lane capacity or payload size");
        }
        Object laneKey = key == null ? new Object() : key;
        Pending pending = new Pending(estimatedBytes);
        Lane lane;
        synchronized (this) {
            lane = lanes.get(laneKey);
            if (closed || outstanding >= capacity || estimatedBytes > maximumBytes - outstandingBytes
                || (lane == null ? lanes.size() >= concurrency : lane.queue.size() >= laneCapacity)) {
                rejected++;
                return false;
            }
            if (lane == null) {
                lane = new Lane();
                lanes.put(laneKey, lane);
            }
            lane.queue.add(pending);
            outstanding++;
            outstandingBytes += estimatedBytes;
        }
        Prepared prepared;
        try {
            prepared = Objects.requireNonNull(preparation.get());
        } catch (RuntimeException | Error failure) {
            synchronized (this) {
                cancel(laneKey, lane, pending);
            }
            throw failure;
        }
        synchronized (this) {
            if (closed || lanes.get(laneKey) != lane) {
                rejected++;
                return false;
            }
            long otherBytes = outstandingBytes - pending.bytes;
            if (prepared.bytes() > maximumBytes - otherBytes) {
                rejected++;
                cancel(laneKey, lane, pending);
                return false;
            }
            outstandingBytes = otherBytes + prepared.bytes();
            pending.bytes = prepared.bytes();
            pending.work = prepared.work();
            schedule(laneKey, lane);
            return true;
        }
    }

    /**
     * Configures global admission before any work is admitted.
     *
     * @param maximumCommands maximum queued plus running invocations across every lane
     * @param maximumLanes maximum concurrently admitted independent or ordered lanes
     */
    public synchronized void configureCapacity(int maximumCommands, int maximumLanes) {
        if (maximumLanes <= 0 || maximumLanes > maximumCommands) {
            throw new IllegalArgumentException("Expected 0 < maximumLanes <= maximumCommands");
        }
        if (outstanding != 0 || !workers.isEmpty() || closed) {
            throw new IllegalStateException("Configure command capacity before dispatch");
        }
        capacity = maximumCommands;
        concurrency = maximumLanes;
    }

    /**
     * Changes the shared byte ceiling before work has been admitted.
     *
     * @param bytes positive maximum sum of admitted payload sizes
     */
    public synchronized void configureByteCapacity(int bytes) {
        if (bytes < 1 || outstanding != 0 || closed) {
            throw new IllegalArgumentException("Set a positive byte capacity before dispatch");
        }
        maximumBytes = bytes;
    }

    private void cancel(Object key, Lane lane, Pending pending) {
        if (lanes.get(key) != lane || !lane.queue.remove(pending)) {
            return;
        }
        complete(pending);
        if (lane.queue.isEmpty()) {
            lanes.remove(key, lane);
        } else {
            schedule(key, lane);
        }
    }

    private void complete(Pending pending) {
        outstanding--;
        outstandingBytes -= pending.bytes;
    }

    private void schedule(Object key, Lane lane) {
        if (lane.worker != null || lane.queue.isEmpty() || lane.queue.getFirst().work == null) {
            return;
        }
        try {
            Thread worker = Thread.ofVirtual().name("tenio-command").unstarted(() -> drain(key, lane));
            lane.worker = worker;
            workers.add(worker);
            worker.start();
        } catch (RuntimeException | Error failure) {
            workers.remove(lane.worker);
            lanes.remove(key, lane);
            lane.queue.forEach(this::complete);
            lane.queue.clear();
            throw failure;
        }
    }

    /**
     * Checks whether the caller already executes the requested ordered lane.
     *
     * @param key exact logical ordering key
     * @return true only on the current lane worker
     */
    public boolean isExecuting(Object key) {
        return key != null && key.equals(executingLane.get());
    }

    /**
     * Returns the current callback's charge on the calling thread.
     *
     * @return logical payload charge, or zero when called outside dispatched work
     */
    public int currentPayloadBytes() {
        var current = executingWork.get();
        return current == null ? 0 : current.bytes;
    }

    private void drain(Object key, Lane lane) {
        executingLane.set(key);
        try {
            while (true) {
                Pending pending;
                synchronized (this) {
                    pending = lane.queue.peek();
                    if (closed || pending == null || pending.work == null) {
                        return;
                    }
                }
                try {
                    executingWork.set(pending);
                    pending.work.run();
                } catch (Throwable failure) {
                    Thread thread = Thread.currentThread();
                    try {
                        thread.getUncaughtExceptionHandler().uncaughtException(thread, failure);
                    } catch (RuntimeException | Error ignored) {
                        // Match JVM handling of a failure in an uncaught exception handler.
                    }
                } finally {
                    executingWork.remove();
                    synchronized (this) {
                        if (lane.queue.peekFirst() == pending) {
                            complete(lane.queue.removeFirst());
                        }
                    }
                }
            }
        } finally {
            executingLane.remove();
            synchronized (this) {
                workers.remove(Thread.currentThread());
                lane.worker = null;
                if (lane.queue.isEmpty()) {
                    lanes.remove(key, lane);
                } else if (!closed) {
                    schedule(key, lane);
                }
                notifyAll();
            }
        }
    }

    /**
     * Counts current admitted work.
     *
     * @return queued plus running work at this instant
     */
    public synchronized int outstanding() {
        return closed ? workers.size() : outstanding;
    }

    /**
     * Counts dispatcher rejections.
     *
     * @return cumulative explicitly rejected work admissions
     */
    public synchronized long rejected() {
        return rejected;
    }

    /**
     * Stops admission and queued work, interrupts workers, and waits up to five seconds in total.
     */
    @Override
    public void close() {
        close(Duration.ofSeconds(SHUTDOWN_TIMEOUT_SECONDS));
    }

    /**
     * Stops dispatch and waits within the caller's remaining shutdown budget.
     *
     * @param maximumWait upper bound on the wait
     */
    public void close(Duration maximumWait) {
        var localLimit = Duration.ofSeconds(SHUTDOWN_TIMEOUT_SECONDS);
        var wait = maximumWait.compareTo(localLimit) < 0 ? maximumWait : localLimit;
        long until = System.nanoTime() + Math.max(0, wait.toNanos());
        Set<Thread> running;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            lanes.values().forEach(lane -> lane.queue.clear());
            lanes.clear();
            outstanding = 0;
            outstandingBytes = 0;
            running = Set.copyOf(workers);
        }
        for (Thread worker : running) {
            if (worker != Thread.currentThread()) {
                worker.interrupt();
            }
        }
        for (Thread worker : running) {
            if (worker == Thread.currentThread()) {
                continue;
            }
            long remaining = until - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            try {
                worker.join(Duration.ofNanos(remaining));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    /**
     * A detached callback and the amount of logical payload it retains.
     *
     * @param bytes payload size in bytes
     * @param work  callback to execute
     */
    public record Prepared(int bytes, Runnable work) {

        /**
         * Validates the charge and callback before publication.
         */
        public Prepared {
            if (bytes < 0) {
                throw new IllegalArgumentException("Negative prepared payload size");
            }
            Objects.requireNonNull(work, "work");
        }
    }

    /**
     * FIFO entries for one player, room or independent execution lane.
     */
    private static final class Lane {

        private final ArrayDeque<Pending> queue;
        private Thread worker;

        private Lane() {
            queue = new ArrayDeque<>();
        }
    }

    /**
     * An admission slot reserved before a callback is ready.
     */
    private static final class Pending {

        private int bytes;
        private Runnable work;

        private Pending(int bytes) {
            this.bytes = bytes;
        }
    }
}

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
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/
package com.tenio.core.transport.channel;

import java.nio.channels.SelectionKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Bounded, deduplicating hand-off from selector readiness to writer workers.
 * Selector threads call {@link #signal(SelectionKey, long)} only; the callback
 * runs only when a worker invokes {@link #dispatchOne()} to process a queued ticket.
 *
 * @since 2.0.0
 */
public final class LegacyWritableRetryScheduler {

    /**
     * Distinguishes queued, already pending, stale-generation and capacity-limited readiness signals.
     */
    public enum SignalResult {
        /** A new ticket was admitted to the queue. */
        ENQUEUED,
        /** The exact registration already owns a pending ticket. */
        ALREADY_PENDING,
        /** The key or generation is no longer current. */
        STALE,
        /** The bounded queue has no available capacity. */
        FULL
    }

    private final ArrayBlockingQueue<Ticket> tickets;
    private final ConcurrentMap<SelectionKey, Registration> registrations = new ConcurrentHashMap<>();
    private final Object lifecycleLock = new Object();
    private final CountDownLatch shutdownComplete = new CountDownLatch(1);
    private final ThreadLocal<Boolean> dispatchingCallback = ThreadLocal.withInitial(() -> false);
    private volatile boolean closed;

    /**
     * Creates a bounded queue for writable retry tickets.
     *
     * @param capacity maximum queued readiness tickets
     */
    public LegacyWritableRetryScheduler(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        tickets = new ArrayBlockingQueue<>(capacity);
    }

    /**
     * Registers a valid selector key and exact generation for worker-side retry.
     *
     * @param key exact selector registration key
     * @param generation positive generation fencing a registration or connection binding
     * @param workerCallback callback executed by a writer worker after readiness
     */
    public void register(SelectionKey key, long generation, Runnable workerCallback) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(workerCallback, "workerCallback");
        if (!key.isValid() || generation <= 0) {
            throw new IllegalArgumentException("A valid key and positive generation are required");
        }
        synchronized (lifecycleLock) {
            if (closed) {
                throw new IllegalStateException("Retry scheduler is shut down");
            }
            if (registrations.putIfAbsent(key, new Registration(generation, workerCallback)) != null) {
                throw new IllegalStateException("A retry registration already exists for this key");
            }
        }
    }

    /**
     * Non-blocking selector-thread operation.
     *
     * @param key exact selector registration key
     * @param generation positive generation fencing a registration or connection binding
     * @return the admission outcome for this exact registration
     */
    public SignalResult signal(SelectionKey key, long generation) {
        if (closed) {
            return SignalResult.STALE;
        }
        Registration registration = registrations.get(Objects.requireNonNull(key, "key"));
        if (registration == null || registration.generation != generation || !key.isValid()) {
            return SignalResult.STALE;
        }
        synchronized (registration) {
            if (closed || !registration.active || registrations.get(key) != registration) {
                return SignalResult.STALE;
            }
            if (registration.pending.get()) {
                return SignalResult.ALREADY_PENDING;
            }
            if (!registration.pending.compareAndSet(false, true)) {
                return SignalResult.ALREADY_PENDING;
            }
            Ticket ticket = new Ticket(key, registration);
            if (!tickets.offer(ticket)) {
                registration.pending.set(false);
                return SignalResult.FULL;
            }
            return SignalResult.ENQUEUED;
        }
    }

    /**
     * Worker-thread operation. Returns false when no work is available.
     *
     * @return true if a ticket was consumed; false if the queue was empty
     */
    public boolean dispatchOne() {
        Ticket ticket = tickets.poll();
        if (ticket == null) {
            return false;
        }
        Registration registration = ticket.registration;
        synchronized (registration) {
            registration.pending.set(false);
            if (closed || !registration.active || registrations.get(ticket.key) != registration
                    || !ticket.key.isValid()) {
                return true;
            }
            boolean previousDispatchState = dispatchingCallback.get();
            dispatchingCallback.set(true);
            try {
                registration.callback.run();
            } finally {
                dispatchingCallback.set(previousDispatchState);
            }
        }
        return true;
    }

    /**
     * Retires only the matching generation and invalidates queued work.
     *
     * @param key exact selector registration key
     * @param generation positive generation fencing a registration or connection binding
     * @return true if the exact registration was removed
     */
    public boolean retire(SelectionKey key, long generation) {
        Registration registration = registrations.get(Objects.requireNonNull(key, "key"));
        if (registration == null || registration.generation != generation
                || !registrations.remove(key, registration)) {
            return false;
        }
        synchronized (registration) {
            registration.active = false;
            registration.pending.set(false);
        }
        return true;
    }


    /**
     * Permanently stops the scheduler, invalidates queued tickets and fences registrations.
     * A callback already executing is allowed to finish; shutdown waits for that callback before
     * returning, so callers can use return as the callback-quiescence boundary.
     */
    public void shutdown() {
        // A callback cannot wait for shutdown quiescence: shutdown may already be waiting
        // for this callback (or another callback that is waiting for this one) to return.
        if (dispatchingCallback.get() && closed) {
            return;
        }
        List<Registration> retiring;
        boolean shutdownOwner = false;
        synchronized (lifecycleLock) {
            if (!closed) {
                closed = true;
                retiring = new ArrayList<>(registrations.values());
                registrations.clear();
                shutdownOwner = true;
            } else {
                retiring = List.of();
            }
        }
        if (!shutdownOwner) {
            // Recheck after lifecycleLock: another caller may have closed the scheduler
            // between the initial callback-context check and this caller acquiring the lock.
            if (dispatchingCallback.get()) {
                return;
            }
            awaitShutdownCompletion();
            return;
        }

        try {
            // Never wait for a callback while holding lifecycleLock: callbacks may themselves
            // attempt lifecycle operations and must be able to observe the closed state.
            for (Registration registration : retiring) {
                synchronized (registration) {
                    registration.active = false;
                    registration.pending.set(false);
                }
            }
            tickets.clear();
        } finally {
            shutdownComplete.countDown();
        }
    }

    private void awaitShutdownCompletion() {
        boolean interrupted = false;
        while (true) {
            try {
                shutdownComplete.await();
                break;
            } catch (InterruptedException exception) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Reports whether the scheduler has been shut down.
     *
     * @return true after scheduler shutdown begins
     */
    public boolean isShutdown() {
        return closed;
    }

    /**
     * Counts queued readiness work without dispatching callbacks.
     *
     * @return number of queued readiness tickets
     */
    public int pendingCount() {
        return tickets.size();
    }

    /**
     * Counts active entries in the readiness registration map.
     *
     * @return number of tracked readiness registrations
     */
    public int registrationCount() {
        return registrations.size();
    }

    /**
     * Tracks the generation, callback and pending/active state of a readiness registration.
     */
    private static final class Registration {
        private final long generation;
        private final Runnable callback;
        private final AtomicBoolean pending = new AtomicBoolean();
        private boolean active = true;

        private Registration(long generation, Runnable callback) {
            this.generation = generation;
            this.callback = callback;
        }
    }

    /**
     * Identifies a queued retry by its registration identity and key.
     */
    private record Ticket(SelectionKey key, Registration registration) { }
}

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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Exercises command dispatcher behavior through {@code sharesOrderedLaneAndBoundsQueuedPlusRunning}, {@code
 * unrelatedLanesRunConcurrentlyButAdmissionIsBounded}, {@code closeDiscardsQueuedWorkAndInterruptsRunningWork} and
 * related scenarios.
 */
class CommandDispatcherTest {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 5;

    /**
     * Creates a test instance for JUnit.
     */
    CommandDispatcherTest() {
    }

    /** Ensures a failing exception reporter cannot replay the command ahead of its successor. */
    @Test
    void throwingExceptionReporterDoesNotReplayCommand() {
        try (var dispatcher = new CommandDispatcher(2, 1)) {
            var runs = new AtomicInteger();
            var reporting = new AtomicInteger();
            var enqueued = new CountDownLatch(1);
            var successor = new CountDownLatch(1);
            assertTrue(dispatcher.submit("player", 2, 1, () -> {
                if (runs.incrementAndGet() == 1) {
                    await(enqueued);
                    Thread.currentThread().setUncaughtExceptionHandler((thread, failure) -> {
                        reporting.incrementAndGet();
                        throw new IllegalStateException("fixture reporter failure");
                    });
                    throw new IllegalArgumentException("fixture command failure");
                }
            }));
            try {
                assertTrue(dispatcher.submit("player", 2, 1, successor::countDown));
            } finally {
                enqueued.countDown();
            }
            await(successor);
            assertEquals(1, reporting.get());
            assertEquals(1, runs.get());
        }
    }

    /**
     * The unprepared head reserves FIFO position and bytes without blocking an unrelated lane.
     *
     * @throws Exception if the preparation fixture fails
     */
    @Test
    void preparationReservesBytesAndPositionBeforeCopying() throws Exception {
        try (var dispatcher = new CommandDispatcher(6, 2);
             var producer = Executors.newVirtualThreadPerTaskExecutor()) {
            dispatcher.configureByteCapacity(4);
            var preparing = new CountDownLatch(1);
            var allowPreparation = new CountDownLatch(1);
            var independent = new CountDownLatch(1);
            var completed = new CountDownLatch(2);
            var order = new CopyOnWriteArrayList<Integer>();
            var first = producer.submit(() -> dispatcher.submitPrepared("same", 3, 2, () -> {
                preparing.countDown();
                await(allowPreparation);
                return new CommandDispatcher.Prepared(2, () -> {
                    order.add(1);
                    completed.countDown();
                });
            }));
            try {
                await(preparing);
                assertTrue(dispatcher.submit("same", 3, 1, () -> {
                    order.add(2);
                    completed.countDown();
                }));
                assertFalse(dispatcher.submitPrepared("same", 3, 2, () -> {
                    throw new AssertionError("Rejected work reached preparation");
                }));
                assertTrue(dispatcher.submit("other", 1, 1, independent::countDown));
                await(independent);
                assertTrue(order.isEmpty());
            } finally {
                allowPreparation.countDown();
            }
            assertTrue(first.get(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
            await(completed);
            assertEquals(List.of(1, 2), order);
        }
    }

    /**
     * Await.
     *
     * @param latch fixture latch
     */
    static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * Tests shares ordered lane and bounds queued plus running.
     */
    @Test
    void sharesOrderedLaneAndBoundsQueuedPlusRunning() {
        try (var dispatcher = new CommandDispatcher(4, 2)) {
            var started = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var done = new CountDownLatch(2);
            var order = new CopyOnWriteArrayList<Integer>();
            assertTrue(dispatcher.submit(
                    "room-1",
                    2,
                    () -> {
                        started.countDown();
                        await(release);
                        order.add(1);
                        done.countDown();
                    })
            );
            await(started);
            assertTrue(dispatcher.submit(
                    "room-1",
                    2,
                    () -> {
                        order.add(2);
                        done.countDown();
                    })
            );
            assertFalse(dispatcher.submit("room-1", 2, () -> fail("not admitted")));
            assertEquals(2, dispatcher.outstanding());
            assertEquals(1, dispatcher.rejected());
            release.countDown();
            await(done);
            assertEquals(List.of(1, 2), order);
        }
    }

    /**
     * Tests unrelated lanes run concurrently but admission is bounded.
     */
    @Test
    void unrelatedLanesRunConcurrentlyButAdmissionIsBounded() {
        try (var dispatcher = new CommandDispatcher(3, 2)) {
            var started = new CountDownLatch(2);
            var release = new CountDownLatch(1);
            var completed = new CountDownLatch(3);
            var failures = new CopyOnWriteArrayList<Throwable>();
            Runnable work = () -> {
                started.countDown();
                try {
                    await(release);
                } catch (Throwable failure) {
                    // Assertions in a worker must fail this JUnit test, not just print on stderr.
                    failures.add(failure);
                } finally {
                    completed.countDown();
                }
            };
            try {
                assertTrue(dispatcher.submit("a", 2, work));
                assertTrue(dispatcher.submit("b", 2, work));
                await(started);
                assertFalse(dispatcher.submit(null, 2, work));
                assertTrue(dispatcher.submit("a", 2, completed::countDown));
                assertFalse(dispatcher.submit("b", 2, () -> {
                }));
            } finally {
                release.countDown();
            }
            // close() deliberately interrupts running work. Finish this admission test first;
            // the separate shutdown test below checks interruption and queued-work cancellation.
            await(completed);
            assertTrue(failures.isEmpty(), () -> "Dispatcher worker failed: " + failures);
        }
    }

    /**
     * Tests close discards queued work and interrupts running work.
     */
    @Test
    void closeDiscardsQueuedWorkAndInterruptsRunningWork() {
        var dispatcher = new CommandDispatcher(3, 1);
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var calls = new AtomicInteger();
        assertTrue(dispatcher.submit(
                "key",
                3,
                () -> {
                    started.countDown();
                    try {
                        new CountDownLatch(1).await();
                    } catch (InterruptedException expected) {
                        interrupted.countDown();
                    }
                })
        );
        await(started);
        assertTrue(dispatcher.submit("key", 3, calls::incrementAndGet));
        dispatcher.close();
        await(interrupted);
        assertEquals(0, calls.get());
        assertEquals(0, dispatcher.outstanding());
        assertFalse(dispatcher.submit("new", 3, calls::incrementAndGet));
        dispatcher.close();
    }

    /**
     * Tests rejects invalid limits.
     */
    @Test
    void rejectsInvalidLimits() {
        assertThrows(IllegalArgumentException.class, () -> new CommandDispatcher(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new CommandDispatcher(1, 2));
        try (var dispatcher = new CommandDispatcher(2, 1)) {
            assertThrows(IllegalArgumentException.class, () -> dispatcher.submit("x", 0, () -> {
            }));
        }
    }
    /** Worker lane identity is available only within the exact executing virtual task. */
    @Test
    void exposesExactExecutingLaneWithoutStartingExtraTask() {
        try (var dispatcher = new CommandDispatcher(2, 1)) {
            var completed = new CountDownLatch(1);
            var observed = new AtomicInteger();
            assertFalse(dispatcher.isExecuting("player"));
            assertTrue(dispatcher.submit("player", 2, () -> {
                if (Thread.currentThread().isVirtual() && dispatcher.isExecuting("player")
                        && !dispatcher.isExecuting("other")) {
                    observed.incrementAndGet();
                }
                completed.countDown();
            }));
            await(completed);
            assertEquals(1, observed.get());
            assertFalse(dispatcher.isExecuting("player"));
        }
    }

    /** Independent lanes of the same dispatcher are never confused with the current lane. */
    @Test
    void executingLaneIdentityIsLocalToEachWorker() {
        try (var dispatcher = new CommandDispatcher(4, 2)) {
            var started = new CountDownLatch(2);
            var release = new CountDownLatch(1);
            var done = new CountDownLatch(2);
            var ok = new AtomicInteger();
            for (String key : List.of("first", "second")) {
                assertTrue(dispatcher.submit(key, 2, () -> {
                    started.countDown();
                    await(release);
                    if (dispatcher.isExecuting(key)) {
                        ok.incrementAndGet();
                    }
                    done.countDown();
                }));
            }
            await(started);
            release.countDown();
            await(done);
            assertEquals(2, ok.get());
        }
    }

}

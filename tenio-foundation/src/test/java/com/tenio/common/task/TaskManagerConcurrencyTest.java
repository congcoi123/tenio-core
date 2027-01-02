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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.task.implement.TaskManagerImpl;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Exercises registration, cancellation and failure races in task ownership. */
class TaskManagerConcurrencyTest {

    /** Maximum wait for a fixture thread or latch in seconds. */
    private static final int WAIT_SECONDS = 5;

    private final TaskManager manager;
    private final ExecutorService executor;
    private final List<ControlledTask> createdTasks;

    /** Initializes the TaskManagerConcurrencyTest instance state. */
    TaskManagerConcurrencyTest() {
        this.manager = TaskManagerImpl.newInstance();
        this.executor = Executors.newFixedThreadPool(2);
        this.createdTasks = new ArrayList<>();
    }

    @AfterEach
    void cleanup() throws InterruptedException {
        createdTasks.forEach(task -> task.proceed.countDown());
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        manager.clear();
    }

    @Test
    void killingAnotherIdDoesNotCancelStartingTask() throws Exception {
        var starting = task(true);
        var future = start("first", starting);
        var other = task(false);
        manager.create("second", other);

        manager.kill("second");
        finish(starting, future);

        assertEquals(30, manager.getRemainTime("first"));
        assertEquals(0, starting.shutdownCalls.get());
        assertEquals(1, other.shutdownCalls.get());
    }

    @Test
    void duplicateIdDoesNotRunWhileFirstTaskIsStarting() throws Exception {
        var first = task(true);
        var future = start("same", first);
        var duplicate = task(false);

        manager.create("same", duplicate);
        finish(first, future);

        assertEquals(1, first.runCalls.get());
        assertEquals(0, duplicate.runCalls.get());
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void killingStartingTaskAllowsReplacementWithoutCancellingIt() throws Exception {
        var first = task(true);
        var future = start("same", first);

        manager.kill("same");
        var replacement = task(false);
        manager.create("same", replacement);
        finish(first, future);

        assertEquals(1, first.shutdownCalls.get());
        assertEquals(0, replacement.shutdownCalls.get());
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void clearCancelsAllStartsAlreadyInProgress() throws Exception {
        var first = task(true);
        var second = task(true);
        var firstFuture = start("first", first);
        var secondFuture = start("second", second);

        manager.clear();
        finish(first, firstFuture);
        finish(second, secondFuture);

        assertEquals(-1, manager.getRemainTime("first"));
        assertEquals(-1, manager.getRemainTime("second"));
        assertEquals(1, first.shutdownCalls.get());
        assertEquals(1, second.shutdownCalls.get());

        manager.create("first", task(false));
        assertEquals(30, manager.getRemainTime("first"));
    }

    @Test
    void failedStartupReleasesIdAndStopsPartialTask() {
        var failed = mock(Task.class);
        var failure = new IllegalStateException("startup failed");
        doThrow(failure).when(failed).run();

        assertSame(failure,
                assertThrows(IllegalStateException.class, () -> manager.create("same", failed)));
        verify(failed).shutdown();
        manager.create("same", task(false));
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void missingSchedulerReleasesIdAndStopsPartialTask() {
        var failed = mock(Task.class);

        assertThrows(NullPointerException.class, () -> manager.create("same", failed));
        verify(failed).shutdown();
        manager.create("same", task(false));
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void startupFailureKeepsOriginalCauseIfShutdownAlsoFails() {
        var failed = mock(Task.class);
        var startupFailure = new IllegalStateException("startup failed");
        var shutdownFailure = new IllegalArgumentException("shutdown failed");
        doThrow(startupFailure).when(failed).run();
        doThrow(shutdownFailure).when(failed).shutdown();

        var actual = assertThrows(IllegalStateException.class,
                () -> manager.create("same", failed));

        assertSame(startupFailure, actual);
        assertEquals(1, actual.getSuppressed().length);
        assertSame(shutdownFailure, actual.getSuppressed()[0]);
        manager.create("same", task(false));
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void startupAndShutdownMayReportTheSameFailure() {
        var failed = mock(Task.class);
        var failure = new IllegalStateException("shared failure");
        doThrow(failure).when(failed).run();
        doThrow(failure).when(failed).shutdown();

        assertSame(failure, assertThrows(IllegalStateException.class, () -> manager.create("same", failed)));
        manager.create("same", task(false));
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void finishedTaskCanBeReplaced() {
        var first = task(false);
        manager.create("same", first);
        when(first.scheduler.isDone()).thenReturn(true);
        var replacement = task(false);

        manager.create("same", replacement);

        assertEquals(1, first.shutdownCalls.get());
        assertEquals(1, replacement.runCalls.get());
        assertEquals(30, manager.getRemainTime("same"));
    }

    @Test
    void queryingCompletedTaskRetiresItExactlyOnce() {
        var completed = task(false);
        manager.create("completed", completed);
        when(completed.scheduler.isDone()).thenReturn(true);
        assertEquals(-1, manager.getRemainTime("completed"));
        assertEquals(-1, manager.getRemainTime("completed"));
        assertEquals(1, completed.shutdownCalls.get());
    }

    @Test
    void newRegistrationsRetireUntouchedCompletedTasks() {
        var finished = new ArrayList<ControlledTask>();
        for (int i = 0; i < 64; i++) {
            var completed = task(false);
            finished.add(completed);
            manager.create("completed-" + i, completed);
            when(completed.scheduler.isDone()).thenReturn(true);
        }
        for (int i = 0; i < 64; i++) {
            manager.create("active-" + i, task(false));
        }
        assertTrue(finished.stream().allMatch(task -> task.shutdownCalls.get() == 1));
    }

    @Test
    void staleCompletionCannotRetireAnEqualSuccessor() throws Exception {
        var scheduler = mock(ScheduledFuture.class);
        var queryThread = new AtomicReference<Thread>();
        var entered = new CountDownLatch(1);
        var proceed = new CountDownLatch(1);
        when(scheduler.isDone()).thenAnswer(invocation -> {
            if (Thread.currentThread() == queryThread.get()) {
                entered.countDown();
                assertTrue(proceed.await(WAIT_SECONDS, TimeUnit.SECONDS));
            }
            return true;
        });
        var first = new EqualTask(scheduler);
        var successor = new EqualTask(scheduler);
        assertEquals(first, successor);
        manager.create("same", first);
        var stale = executor.submit(() -> {
            queryThread.set(Thread.currentThread());
            return manager.getRemainTime("same");
        });
        try {
            assertTrue(entered.await(WAIT_SECONDS, TimeUnit.SECONDS));
            manager.create("same", successor);
        } finally {
            proceed.countDown();
        }
        assertEquals(-1, stale.get(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(1, first.shutdownCalls.get());
        assertEquals(0, successor.shutdownCalls.get());
        assertEquals(-1, manager.getRemainTime("same"));
        assertEquals(1, successor.shutdownCalls.get());
    }

    /** Equal external tasks can still be distinct manager-owned registrations. */
    private static final class EqualTask implements Task {

        private final ScheduledFuture<?> scheduler;
        private final AtomicInteger shutdownCalls;

        private EqualTask(ScheduledFuture<?> scheduler) {
            this.scheduler = scheduler;
            shutdownCalls = new AtomicInteger();
        }

        @Override
        public void run() {
        }

        @Override
        public ScheduledFuture<?> getScheduler() {
            return scheduler;
        }

        @Override
        public void shutdown() {
            shutdownCalls.incrementAndGet();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EqualTask task && task.scheduler == scheduler;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(scheduler);
        }
    }

    private ControlledTask task(boolean blocked) {
        var task = new ControlledTask(blocked);
        createdTasks.add(task);
        return task;
    }

    private Future<?> start(String id, ControlledTask task) throws InterruptedException {
        var future = executor.submit(() -> manager.create(id, task));
        assertTrue(task.started.await(WAIT_SECONDS, TimeUnit.SECONDS));
        return future;
    }

    private void finish(ControlledTask task, Future<?> future) throws Exception {
        task.proceed.countDown();
        future.get(WAIT_SECONDS, TimeUnit.SECONDS);
    }

    /** Latch-controlled startup fixture exposing deterministic lifecycle race windows. */
    private static final class ControlledTask implements Task {

        private final CountDownLatch started;
        private final CountDownLatch proceed;
        private final ScheduledFuture<?> scheduler;
        private final AtomicInteger runCalls;
        private final AtomicInteger shutdownCalls;

        private ControlledTask(boolean blocked) {
            this.started = new CountDownLatch(1);
            this.scheduler = mock(ScheduledFuture.class);
            this.runCalls = new AtomicInteger();
            this.shutdownCalls = new AtomicInteger();
            proceed = new CountDownLatch(blocked ? 1 : 0);
            when(scheduler.getDelay(TimeUnit.SECONDS)).thenReturn(30L);
        }

        @Override
        public void run() {
            runCalls.incrementAndGet();
            started.countDown();
            try {
                assertTrue(proceed.await(WAIT_SECONDS, TimeUnit.SECONDS));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }

        @Override
        public ScheduledFuture<?> getScheduler() {
            return scheduler;
        }

        @Override
        public void shutdown() {
            shutdownCalls.incrementAndGet();
        }
    }

    @Test
    void clearStopsEveryTaskEvenIfOneShutdownFails() {
        var failed = mock(Task.class);
        var scheduler = mock(ScheduledFuture.class);
        when(failed.getScheduler()).thenReturn(scheduler);
        var failure = new IllegalStateException("shutdown failed");
        doThrow(failure).when(failed).shutdown();
        var other = task(false);
        manager.create("first", failed);
        manager.create("second", other);

        assertSame(failure, assertThrows(IllegalStateException.class, manager::clear));
        verify(failed).shutdown();
        assertEquals(1, other.shutdownCalls.get());
        assertEquals(-1, manager.getRemainTime("first"));
        assertEquals(-1, manager.getRemainTime("second"));
    }
}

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

package com.tenio.core.transport.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Exercises serial packet ingress behavior through {@code gracefulFinishDrainsAcceptedChunksInFifoWithOneSchedule},
 * {@code chunkAndByteBudgetsAreIndependentAndRecoverAfterDrain}, {@code
 * activeCallbackCountsAgainstBudgetAndFailureWaitsForIt} and related scenarios.
 */
class SerialPacketIngressTest {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 4;

    /**
     * Creates a test instance for JUnit.
     */
    SerialPacketIngressTest() {
    }

  /**
   * Tests graceful finish drains accepted chunks in fifo with one schedule.
   */
  @Test
  void gracefulFinishDrainsAcceptedChunksInFifoWithOneSchedule() {
    var executor = new ManualExecutor();
    var seen = new ArrayList<Integer>();
    var ingress = new SerialPacketIngress(executor, bytes -> seen.add((int) bytes[0]), 3, 5);
    ingress.submit(new byte[] {});
    ingress.submit(new byte[] {1, 2});
    ingress.submit(new byte[] {3});
    ingress.submit(new byte[] {4});
    assertEquals(1, executor.tasks.size());
    assertTrue(seen.isEmpty());
    var completed = ingress.finish(null);
    assertSame(completed, ingress.termination());
    assertFalse(completed.toCompletableFuture().isDone());
    assertThrows(IllegalStateException.class, () -> ingress.submit(new byte[] {5}));
    executor.runNext();
    completed.toCompletableFuture().join();
    assertEquals(List.of(1, 3, 4), seen);
    assertTrue(executor.tasks.isEmpty());
  }

  /**
   * Tests chunk and byte budgets are independent and recover after drain.
   */
  @Test
  void chunkAndByteBudgetsAreIndependentAndRecoverAfterDrain() {
    var executor = new ManualExecutor();
    var ingress = new SerialPacketIngress(executor, ignored -> { }, 2, 4);
    ingress.submit(new byte[4]);
    assertThrows(RejectedExecutionException.class, () -> ingress.submit(new byte[1]));
    executor.runNext();

    ingress.submit(new byte[1]);
    ingress.submit(new byte[1]);
    assertThrows(RejectedExecutionException.class, () -> ingress.submit(new byte[1]));
    executor.runNext();

    ingress.submit(new byte[4]);
    var complete = ingress.finish(null);
    executor.runNext();
    complete.toCompletableFuture().join();
  }

  /**
   * Tests active callback counts against budget and failure waits for it.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void activeCallbackCountsAgainstBudgetAndFailureWaitsForIt() throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var seen = new ConcurrentLinkedQueue<Integer>();
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var ingress = new SerialPacketIngress(executor, bytes -> {
        seen.add((int) bytes[0]);
        if (bytes[0] == 1) {
          entered.countDown();
          await(release);
        }
      }, 2, 4);
      try {
        ingress.submit(new byte[] {1, 1, 1});
        assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        assertThrows(RejectedExecutionException.class, () -> ingress.submit(new byte[2]));
        ingress.submit(new byte[] {2});
        assertThrows(RejectedExecutionException.class, () -> ingress.submit(new byte[1]));
        var failed = new IllegalStateException("synthetic transport failure");
        var end = ingress.finish(failed);
        assertFalse(end.toCompletableFuture().isDone());
        release.countDown();
        assertSame(failed, assertThrows(CompletionException.class,
            () -> end.toCompletableFuture().join()).getCause());
        assertEquals(List.of(1), List.copyOf(seen));
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests application failure is reported and prevents following callbacks.
   */
  @Test
  void applicationFailureIsReportedAndPreventsFollowingCallbacks() {
    var executor = new ManualExecutor();
    var seen = new ArrayList<Integer>();
    var failure = new IllegalStateException("synthetic frame consumer failure");
    var ingress = new SerialPacketIngress(executor, bytes -> {
      seen.add((int) bytes[0]);
      throw failure;
    }, 3, 5);
    ingress.submit(new byte[] {1});
    ingress.submit(new byte[] {2});
    ingress.finish(null);
    executor.runNext();
    assertSame(failure, assertThrows(CompletionException.class,
        () -> ingress.termination().toCompletableFuture().join()).getCause());
    assertEquals(List.of(1), seen);
  }

  /**
   * Tests executor rejection is terminal and preserves the cause.
   */
  @Test
  void executorRejectionIsTerminalAndPreservesTheCause() {
    var failure = new RejectedExecutionException("synthetic executor shutdown");
    var ingress = new SerialPacketIngress(command -> { throw failure; },
        ignored -> { throw new AssertionError("consumer must not run"); }, 1, 1);
    assertSame(failure, assertThrows(RejectedExecutionException.class,
        () -> ingress.submit(new byte[1])));
    assertSame(failure, assertThrows(CompletionException.class,
        () -> ingress.termination().toCompletableFuture().join()).getCause());
    assertThrows(IllegalStateException.class, () -> ingress.submit(new byte[1]));
  }

  /**
   * Tests completion is reentrant and observer cancellation does not cancel drain.
   */
  @Test
  void completionIsReentrantAndObserverCancellationDoesNotCancelDrain() {
    var executor = new ManualExecutor();
    var reference = new AtomicReference<SerialPacketIngress>();
    var ingress = new SerialPacketIngress(executor,
        ignored -> reference.get().finish(null), 1, 1);
    reference.set(ingress);
    var observer = ingress.termination().toCompletableFuture();
    ingress.submit(new byte[1]);
    assertTrue(observer.cancel(false));
    executor.runNext();
    ingress.termination().toCompletableFuture().join();
    assertTrue(observer.isCancelled());
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS), "test must release the callback");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(interrupted);
    }
  }

  /**
   * Test manual executor used by {@code SerialPacketIngressTest}, with {@code execute}, {@code runNext} operations.
   */
  private static final class ManualExecutor implements Executor {
    private final ArrayDeque<Runnable> tasks;

    /** Creates the task queue for manually advancing the executor. */
    private ManualExecutor() {
      this.tasks = new ArrayDeque<>();
    }

    @Override public void execute(Runnable command) { tasks.addLast(command); }

    void runNext() {
      tasks.removeFirst().run();
    }
  }
}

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

package com.tenio.core.transport.channel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.channels.SelectionKey;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Exercises legacy writable retry scheduler behavior through {@code boundsAndDeduplicatesReadinessTickets}, {@code
 * retiredGenerationCannotDispatchQueuedTicket}, {@code reportsFullQueueWithoutLeavingRegistrationPending} and related
 * scenarios.
 */
class LegacyWritableRetrySchedulerTest {

    /**
     * Creates a test instance for JUnit.
     */
    LegacyWritableRetrySchedulerTest() {
    }

  /**
   * Tests bounds and deduplicates readiness tickets.
   */
  @Test
  void boundsAndDeduplicatesReadinessTickets() {
    SelectionKey key = validKey();
    AtomicInteger callbacks = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(key, 7, callbacks::incrementAndGet);

    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 7));
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ALREADY_PENDING,
        scheduler.signal(key, 7));
    assertEquals(1, scheduler.pendingCount());
    assertTrue(scheduler.dispatchOne());
    assertEquals(1, callbacks.get());
    assertEquals(0, scheduler.pendingCount());
  }

  /**
   * Tests retired generation cannot dispatch queued ticket.
   */
  @Test
  void retiredGenerationCannotDispatchQueuedTicket() {
    SelectionKey key = validKey();
    AtomicInteger callbacks = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    scheduler.register(key, 8, callbacks::incrementAndGet);

    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 8));
    assertTrue(scheduler.retire(key, 8));
    assertFalse(scheduler.retire(key, 7));
    assertTrue(scheduler.dispatchOne());
    assertEquals(0, callbacks.get());
    assertEquals(0, scheduler.registrationCount());
  }

  /**
   * Tests reports full queue without leaving registration pending.
   */
  @Test
  void reportsFullQueueWithoutLeavingRegistrationPending() {
    SelectionKey first = validKey();
    SelectionKey second = validKey();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(first, 1, () -> { });
    scheduler.register(second, 2, () -> { });

    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(first, 1));
    assertEquals(LegacyWritableRetryScheduler.SignalResult.FULL, scheduler.signal(second, 2));
    assertTrue(scheduler.dispatchOne());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(second, 2));
  }


  /**
   * Tests concurrent writable signals produce only one pending ticket.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void concurrentWritableSignalsProduceOnlyOnePendingTicket() throws Exception {
    SelectionKey key = validKey();
    AtomicInteger callbacks = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(4);
    scheduler.register(key, 11, callbacks::incrementAndGet);
    int contenders = 24;
    CountDownLatch ready = new CountDownLatch(contenders);
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService executor = Executors.newFixedThreadPool(contenders)) {
      Future<?>[] futures = new Future<?>[contenders];
      for (int index = 0; index < contenders; index++) {
        futures[index] = executor.submit(() -> {
          ready.countDown();
          assertTrue(start.await(5, TimeUnit.SECONDS));
          scheduler.signal(key, 11);
          return null;
        });
      }
      assertTrue(ready.await(5, TimeUnit.SECONDS));
      start.countDown();
      for (Future<?> future : futures) {
        future.get(5, TimeUnit.SECONDS);
      }
    }
    assertEquals(1, scheduler.pendingCount());
    assertTrue(scheduler.dispatchOne());
    assertEquals(1, callbacks.get());
  }

  /**
   * Tests queued ticket from retired registration cannot reach replacement.
   */
  @Test
  void queuedTicketFromRetiredRegistrationCannotReachReplacement() {
    SelectionKey key = validKey();
    AtomicInteger oldCallbacks = new AtomicInteger();
    AtomicInteger replacementCallbacks = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    scheduler.register(key, 20, oldCallbacks::incrementAndGet);

    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 20));
    assertTrue(scheduler.retire(key, 20));
    scheduler.register(key, 21, replacementCallbacks::incrementAndGet);

    assertTrue(scheduler.dispatchOne());
    assertEquals(0, oldCallbacks.get());
    assertEquals(0, replacementCallbacks.get());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 21));
    assertTrue(scheduler.dispatchOne());
    assertEquals(0, oldCallbacks.get());
    assertEquals(1, replacementCallbacks.get());
  }

  /**
   * Tests retirement waits for an already claimed worker callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void retirementWaitsForAnAlreadyClaimedWorkerCallback() throws Exception {
    SelectionKey key = validKey();
    CountDownLatch callbackEntered = new CountDownLatch(1);
    CountDownLatch releaseCallback = new CountDownLatch(1);
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(key, 30, () -> {
      callbackEntered.countDown();
      try {
        assertTrue(releaseCallback.await(5, TimeUnit.SECONDS));
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    });
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 30));

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Boolean> dispatch = executor.submit(scheduler::dispatchOne);
      assertTrue(callbackEntered.await(5, TimeUnit.SECONDS));
      CountDownLatch retirementStarted = new CountDownLatch(1);
      Future<Boolean> retirement = executor.submit(() -> {
        retirementStarted.countDown();
        return scheduler.retire(key, 30);
      });
      assertTrue(retirementStarted.await(5, TimeUnit.SECONDS));
      assertTrue(!retirement.isDone(), "retirement must fence an in-flight callback");
      releaseCallback.countDown();
      assertTrue(dispatch.get(5, TimeUnit.SECONDS));
      assertTrue(retirement.get(5, TimeUnit.SECONDS));
    }
    assertEquals(0, scheduler.registrationCount());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE, scheduler.signal(key, 30));
  }

  /**
   * Tests shutdown invalidates queued tickets and rejects new registrations.
   */
  @Test
  void shutdownInvalidatesQueuedTicketsAndRejectsNewRegistrations() {
    SelectionKey key = validKey();
    AtomicInteger callbacks = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    scheduler.register(key, 41, callbacks::incrementAndGet);
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 41));

    scheduler.shutdown();

    assertTrue(scheduler.isShutdown());
    assertEquals(0, scheduler.pendingCount());
    assertEquals(0, scheduler.registrationCount());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE, scheduler.signal(key, 41));
    assertFalse(scheduler.dispatchOne());
    Assertions.assertThrows(IllegalStateException.class,
        () -> scheduler.register(validKey(), 42, callbacks::incrementAndGet));
    assertEquals(0, callbacks.get());
  }

  /**
   * Tests shutdown waits for in flight worker callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void shutdownWaitsForInFlightWorkerCallback() throws Exception {
    SelectionKey key = validKey();
    CountDownLatch callbackEntered = new CountDownLatch(1);
    CountDownLatch releaseCallback = new CountDownLatch(1);
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(key, 43, () -> {
      callbackEntered.countDown();
      try {
        assertTrue(releaseCallback.await(5, TimeUnit.SECONDS));
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    });
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 43));

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Boolean> dispatch = executor.submit(scheduler::dispatchOne);
      assertTrue(callbackEntered.await(5, TimeUnit.SECONDS));
      CountDownLatch shutdownStarted = new CountDownLatch(1);
      Future<?> shutdown = executor.submit(() -> {
        shutdownStarted.countDown();
        scheduler.shutdown();
      });
      assertTrue(shutdownStarted.await(5, TimeUnit.SECONDS));
      assertFalse(shutdown.isDone(), "shutdown must wait for an already-running callback");
      releaseCallback.countDown();
      assertTrue(dispatch.get(5, TimeUnit.SECONDS));
      shutdown.get(5, TimeUnit.SECONDS);
    }
    assertTrue(scheduler.isShutdown());
    assertEquals(0, scheduler.registrationCount());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE, scheduler.signal(key, 43));
  }


  /**
   * Tests multiple workers drain distinct registrations and shutdown fences remainder.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void multipleWorkersDrainDistinctRegistrationsAndShutdownFencesRemainder() throws Exception {
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(8);
    AtomicInteger callbacks = new AtomicInteger();
    SelectionKey[] keys = new SelectionKey[8];
    for (int index = 0; index < keys.length; index++) {
      keys[index] = validKey();
      scheduler.register(keys[index], index + 100, callbacks::incrementAndGet);
      assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          scheduler.signal(keys[index], index + 100));
    }

    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService workers = Executors.newFixedThreadPool(4)) {
      Future<?>[] drains = new Future<?>[4];
      for (int worker = 0; worker < drains.length; worker++) {
        drains[worker] = workers.submit(() -> {
          assertTrue(start.await(5, TimeUnit.SECONDS));
          while (scheduler.dispatchOne()) {
            // Drain distinct worker tickets until the queue is empty.
          }
          return null;
        });
      }
      start.countDown();
      for (Future<?> drain : drains) {
        drain.get(5, TimeUnit.SECONDS);
      }
    }
    assertEquals(8, callbacks.get(), "each accepted registration is dispatched exactly once");
    assertEquals(0, scheduler.pendingCount());

    for (int index = 0; index < keys.length; index++) {
      assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          scheduler.signal(keys[index], index + 100));
    }
    scheduler.shutdown();
    assertEquals(0, scheduler.pendingCount());
    assertFalse(scheduler.dispatchOne());
    assertEquals(8, callbacks.get(), "shutdown must discard tickets not yet dispatched");
  }

  /**
   * Tests retirement for connection close waits for blocked retry callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void retirementForConnectionCloseWaitsForBlockedRetryCallback() throws Exception {
    SelectionKey key = validKey();
    CountDownLatch callbackEntered = new CountDownLatch(1);
    CountDownLatch releaseCallback = new CountDownLatch(1);
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    scheduler.register(key, 51, () -> {
      callbackEntered.countDown();
      try {
        assertTrue(releaseCallback.await(5, TimeUnit.SECONDS));
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    });
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 51));

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Boolean> worker = executor.submit(scheduler::dispatchOne);
      assertTrue(callbackEntered.await(5, TimeUnit.SECONDS));
      Future<Boolean> connectionCloseRetirement = executor.submit(() -> scheduler.retire(key, 51));
      Thread.sleep(50);
      assertFalse(connectionCloseRetirement.isDone(),
          "connection close must not pass an in-flight retry callback");
      releaseCallback.countDown();
      assertTrue(worker.get(5, TimeUnit.SECONDS));
      assertTrue(connectionCloseRetirement.get(5, TimeUnit.SECONDS));
    }
    assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE, scheduler.signal(key, 51));
    assertEquals(0, scheduler.registrationCount());
  }


  /**
   * Tests callback failure does not leave registration permanently pending.
   */
  @Test
  void callbackFailureDoesNotLeaveRegistrationPermanentlyPending() {
    SelectionKey key = validKey();
    AtomicInteger attempts = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(key, 61, () -> {
      if (attempts.incrementAndGet() == 1) {
        throw new IllegalStateException("synthetic callback failure");
      }
    });

    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 61));
    Assertions.assertThrows(IllegalStateException.class, scheduler::dispatchOne);
    assertEquals(0, scheduler.pendingCount());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 61));
    assertTrue(scheduler.dispatchOne());
    assertEquals(2, attempts.get());
  }

  /**
   * Tests concurrent shutdown callers share the callback quiescence boundary.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void concurrentShutdownCallersShareTheCallbackQuiescenceBoundary() throws Exception {
    SelectionKey key = validKey();
    CountDownLatch callbackEntered = new CountDownLatch(1);
    CountDownLatch releaseCallback = new CountDownLatch(1);
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    scheduler.register(key, 62, () -> {
      callbackEntered.countDown();
      try {
        assertTrue(releaseCallback.await(5, TimeUnit.SECONDS));
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    });
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 62));

    try (ExecutorService executor = Executors.newFixedThreadPool(3)) {
      Future<Boolean> dispatch = executor.submit(scheduler::dispatchOne);
      assertTrue(callbackEntered.await(5, TimeUnit.SECONDS));
      CountDownLatch shutdownCallersReady = new CountDownLatch(2);
      CountDownLatch startShutdown = new CountDownLatch(1);
      Future<?> firstShutdown = executor.submit(() -> {
        shutdownCallersReady.countDown();
        assertTrue(startShutdown.await(5, TimeUnit.SECONDS));
        scheduler.shutdown();
        return null;
      });
      Future<?> secondShutdown = executor.submit(() -> {
        shutdownCallersReady.countDown();
        assertTrue(startShutdown.await(5, TimeUnit.SECONDS));
        scheduler.shutdown();
        return null;
      });
      assertTrue(shutdownCallersReady.await(5, TimeUnit.SECONDS));
      startShutdown.countDown();
      releaseCallback.countDown();
      assertTrue(dispatch.get(5, TimeUnit.SECONDS));
      firstShutdown.get(5, TimeUnit.SECONDS);
      secondShutdown.get(5, TimeUnit.SECONDS);
    }
    assertTrue(scheduler.isShutdown());
    assertEquals(0, scheduler.registrationCount());
    assertEquals(0, scheduler.pendingCount());
  }

  /**
   * Tests shutdown does not hold lifecycle lock while waiting for callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void shutdownDoesNotHoldLifecycleLockWhileWaitingForCallback() throws Exception {
    SelectionKey key = validKey();
    CountDownLatch callbackEntered = new CountDownLatch(1);
    CountDownLatch attemptLifecycleOperation = new CountDownLatch(1);
    CountDownLatch callbackFinished = new CountDownLatch(1);
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(key, 621, () -> {
      callbackEntered.countDown();
      try {
        assertTrue(attemptLifecycleOperation.await(5, TimeUnit.SECONDS));
        assertThrows(IllegalStateException.class,
            () -> scheduler.register(validKey(), 622, () -> { }));
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      } finally {
        callbackFinished.countDown();
      }
    });
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 621));

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Boolean> dispatch = executor.submit(scheduler::dispatchOne);
      assertTrue(callbackEntered.await(5, TimeUnit.SECONDS));
      Future<?> shutdown = executor.submit(scheduler::shutdown);
      // Let shutdown publish closed=true before the callback tries to register.
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (!scheduler.isShutdown() && System.nanoTime() < deadline) {
        Thread.yield();
      }
      assertTrue(scheduler.isShutdown());
      attemptLifecycleOperation.countDown();
      assertTrue(callbackFinished.await(5, TimeUnit.SECONDS));
      dispatch.get(5, TimeUnit.SECONDS);
      shutdown.get(5, TimeUnit.SECONDS);
    }
    assertEquals(0, scheduler.registrationCount());
  }

  /**
   * Tests callbacks can join shutdown without deadlocking each other.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void callbacksCanJoinShutdownWithoutDeadlockingEachOther() throws Exception {
    SelectionKey first = validKey();
    SelectionKey second = validKey();
    CountDownLatch callbacksEntered = new CountDownLatch(2);
    CountDownLatch invokeShutdown = new CountDownLatch(1);
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    Runnable callback = () -> {
      callbacksEntered.countDown();
      try {
        assertTrue(invokeShutdown.await(5, TimeUnit.SECONDS));
        scheduler.shutdown();
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    };
    scheduler.register(first, 631, callback);
    scheduler.register(second, 632, callback);
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(first, 631));
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(second, 632));

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<Boolean> firstDispatch = executor.submit(scheduler::dispatchOne);
      Future<Boolean> secondDispatch = executor.submit(scheduler::dispatchOne);
      assertTrue(callbacksEntered.await(5, TimeUnit.SECONDS));
      invokeShutdown.countDown();
      assertTrue(firstDispatch.get(5, TimeUnit.SECONDS));
      assertTrue(secondDispatch.get(5, TimeUnit.SECONDS));
    }
    assertTrue(scheduler.isShutdown());
    assertEquals(0, scheduler.registrationCount());
    assertEquals(0, scheduler.pendingCount());
  }

  /**
   * Tests invalid selection key is rejected and does not consume queue capacity.
   */
  @Test
  void invalidSelectionKeyIsRejectedAndDoesNotConsumeQueueCapacity() {
    SelectionKey invalid = mock(SelectionKey.class);
    when(invalid.isValid()).thenReturn(false);
    SelectionKey valid = validKey();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(valid, 63, () -> { });

    assertEquals(LegacyWritableRetryScheduler.SignalResult.STALE, scheduler.signal(invalid, 63));
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(valid, 63));
    assertEquals(1, scheduler.pendingCount());
  }

  /**
   * Tests repeated shutdown is idempotent and leaves no registrations.
   */
  @Test
  void repeatedShutdownIsIdempotentAndLeavesNoRegistrations() {
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    SelectionKey first = validKey();
    SelectionKey second = validKey();
    scheduler.register(first, 64, () -> { });
    scheduler.register(second, 65, () -> { });
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(first, 64));
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(second, 65));

    scheduler.shutdown();
    scheduler.shutdown();

    assertEquals(0, scheduler.registrationCount());
    assertEquals(0, scheduler.pendingCount());
    assertTrue(scheduler.isShutdown());
  }

  /**
   * Tests stale ticket after replacement does not block replacement ticket.
   */
  @Test
  void staleTicketAfterReplacementDoesNotBlockReplacementTicket() {
    SelectionKey key = validKey();
    AtomicInteger callbacks = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    scheduler.register(key, 66, callbacks::incrementAndGet);
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 66));
    assertTrue(scheduler.retire(key, 66));
    scheduler.register(key, 67, callbacks::incrementAndGet);

    assertTrue(scheduler.dispatchOne());
    assertEquals(0, callbacks.get());
    assertEquals(LegacyWritableRetryScheduler.SignalResult.ENQUEUED, scheduler.signal(key, 67));
    assertTrue(scheduler.dispatchOne());
    assertEquals(1, callbacks.get());
  }

  private SelectionKey validKey() {
    SelectionKey key = mock(SelectionKey.class);
    when(key.isValid()).thenReturn(true);
    return key;
  }
}

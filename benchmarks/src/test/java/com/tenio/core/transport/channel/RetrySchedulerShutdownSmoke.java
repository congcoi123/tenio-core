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

import java.io.IOException;
import java.nio.channels.Pipe;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Dependency-free concurrency smoke checks for the retry scheduler shutdown boundary. */
public final class RetrySchedulerShutdownSmoke {

  private RetrySchedulerShutdownSmoke() { }

  /**
   * Runs the bounded retry scheduler concurrency and shutdown checks.
   *
   * @param args unused
   * @throws Exception if a check fails or times out
   */
  public static void main(String[] args) throws Exception {
    verifyBoundedSignalAndShutdown();
    verifyConcurrentCallbacksCanJoinShutdown();
    verifyCallbackCanJoinExternallyOwnedShutdown();
    verifyRetirementWaitsForCallback();
    System.out.println("RetrySchedulerShutdownSmoke: PASS");
  }

  private static void verifyBoundedSignalAndShutdown() throws IOException {
    Pipe firstPipe = Pipe.open();
    Pipe secondPipe = Pipe.open();
    try (Selector selector = Selector.open(); Pipe.SourceChannel firstSource = firstPipe.source();
         Pipe.SinkChannel firstSink = firstPipe.sink();
         Pipe.SourceChannel secondSource = secondPipe.source();
         Pipe.SinkChannel secondSink = secondPipe.sink()) {
      SelectionKey first = register(firstSource, selector);
      SelectionKey second = register(secondSource, selector);
      AtomicInteger callbacks = new AtomicInteger();
      LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
      scheduler.register(first, 1, callbacks::incrementAndGet);
      scheduler.register(second, 2, callbacks::incrementAndGet);
      require(scheduler.signal(first, 1) == LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          "first signal should enqueue");
      require(scheduler.signal(first, 1)
          == LegacyWritableRetryScheduler.SignalResult.ALREADY_PENDING, "signal should dedupe");
      require(scheduler.signal(second, 2) == LegacyWritableRetryScheduler.SignalResult.FULL,
          "second signal should observe bounded capacity");
      scheduler.shutdown();
      require(scheduler.pendingCount() == 0, "shutdown should clear pending tickets");
      require(scheduler.registrationCount() == 0, "shutdown should clear registrations");
      require(scheduler.signal(first, 1) == LegacyWritableRetryScheduler.SignalResult.STALE,
          "shutdown should reject stale signals");
      require(callbacks.get() == 0, "shutdown should invalidate queued callbacks");
    }
  }

  private static void verifyConcurrentCallbacksCanJoinShutdown() throws Exception {
    Pipe firstPipe = Pipe.open();
    Pipe secondPipe = Pipe.open();
    try (Selector selector = Selector.open(); Pipe.SourceChannel firstSource = firstPipe.source();
         Pipe.SinkChannel firstSink = firstPipe.sink();
         Pipe.SourceChannel secondSource = secondPipe.source();
         Pipe.SinkChannel secondSink = secondPipe.sink()) {
      SelectionKey first = register(firstSource, selector);
      SelectionKey second = register(secondSource, selector);
      CountDownLatch entered = new CountDownLatch(2);
      CountDownLatch invokeShutdown = new CountDownLatch(1);
      LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
      Runnable callback = () -> {
        entered.countDown();
        try {
          require(invokeShutdown.await(5, TimeUnit.SECONDS), "shutdown release timed out");
          scheduler.shutdown();
        } catch (InterruptedException exception) {
          Thread.currentThread().interrupt();
          throw new AssertionError(exception);
        }
      };
      scheduler.register(first, 11, callback);
      scheduler.register(second, 12, callback);
      require(scheduler.signal(first, 11) == LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          "first callback should enqueue");
      require(scheduler.signal(second, 12) == LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          "second callback should enqueue");

      try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
        Future<Boolean> firstDispatch = executor.submit(scheduler::dispatchOne);
        Future<Boolean> secondDispatch = executor.submit(scheduler::dispatchOne);
        require(entered.await(5, TimeUnit.SECONDS), "callbacks did not enter concurrently");
        invokeShutdown.countDown();
        require(firstDispatch.get(5, TimeUnit.SECONDS), "first dispatch did not complete");
        require(secondDispatch.get(5, TimeUnit.SECONDS), "second dispatch did not complete");
      }
      require(scheduler.isShutdown(), "scheduler should be shut down");
      require(scheduler.pendingCount() == 0, "shutdown should leave no tickets");
      require(scheduler.registrationCount() == 0, "shutdown should leave no registrations");
    }
  }


  private static void verifyCallbackCanJoinExternallyOwnedShutdown() throws Exception {
    Pipe pipe = Pipe.open();
    try (Selector selector = Selector.open(); Pipe.SourceChannel source = pipe.source();
         Pipe.SinkChannel sink = pipe.sink()) {
      SelectionKey key = register(source, selector);
      CountDownLatch callbackEntered = new CountDownLatch(1);
      CountDownLatch invokeCallbackShutdown = new CountDownLatch(1);
      LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
      scheduler.register(key, 21, () -> {
        callbackEntered.countDown();
        try {
          require(invokeCallbackShutdown.await(5, TimeUnit.SECONDS),
              "callback shutdown release timed out");
          scheduler.shutdown();
        } catch (InterruptedException exception) {
          Thread.currentThread().interrupt();
          throw new AssertionError(exception);
        }
      });
      require(scheduler.signal(key, 21) == LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          "callback should enqueue");
      try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
        Future<Boolean> dispatch = executor.submit(scheduler::dispatchOne);
        require(callbackEntered.await(5, TimeUnit.SECONDS), "callback did not enter");
        Future<?> shutdown = executor.submit(scheduler::shutdown);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!scheduler.isShutdown() && System.nanoTime() < deadline) {
          Thread.yield();
        }
        require(scheduler.isShutdown(), "external shutdown did not start");
        invokeCallbackShutdown.countDown();
        require(dispatch.get(5, TimeUnit.SECONDS), "dispatch did not finish");
        shutdown.get(5, TimeUnit.SECONDS);
      }
      require(scheduler.registrationCount() == 0, "external shutdown should clear registrations");
    }
  }

  private static void verifyRetirementWaitsForCallback() throws Exception {
    Pipe pipe = Pipe.open();
    try (Selector selector = Selector.open(); Pipe.SourceChannel source = pipe.source();
         Pipe.SinkChannel sink = pipe.sink()) {
      SelectionKey key = register(source, selector);
      CountDownLatch callbackEntered = new CountDownLatch(1);
      CountDownLatch releaseCallback = new CountDownLatch(1);
      LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
      scheduler.register(key, 31, () -> {
        callbackEntered.countDown();
        try {
          require(releaseCallback.await(5, TimeUnit.SECONDS), "callback release timed out");
        } catch (InterruptedException exception) {
          Thread.currentThread().interrupt();
          throw new AssertionError(exception);
        }
      });
      require(scheduler.signal(key, 31) == LegacyWritableRetryScheduler.SignalResult.ENQUEUED,
          "retirement callback should enqueue");
      try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
        Future<Boolean> dispatch = executor.submit(scheduler::dispatchOne);
        require(callbackEntered.await(5, TimeUnit.SECONDS), "retirement callback did not enter");
        CountDownLatch retirementStarted = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Thread> retirementThread =
            new java.util.concurrent.atomic.AtomicReference<>();
        Future<Boolean> retirement = executor.submit(() -> {
          retirementThread.set(Thread.currentThread());
          retirementStarted.countDown();
          return scheduler.retire(key, 31);
        });
        require(retirementStarted.await(5, TimeUnit.SECONDS), "retirement did not start");
        awaitBlocked(retirementThread, "retirement should wait for in-flight callback");
        require(!retirement.isDone(), "retirement should remain blocked until callback release");
        releaseCallback.countDown();
        require(dispatch.get(5, TimeUnit.SECONDS), "dispatch did not finish");
        require(retirement.get(5, TimeUnit.SECONDS), "retirement should succeed");
      }
      scheduler.shutdown();
    }
  }

  private static void awaitBlocked(java.util.concurrent.atomic.AtomicReference<Thread> threadRef,
                                   String message) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (System.nanoTime() < deadline) {
      Thread thread = threadRef.get();
      if (thread != null && thread.getState() == Thread.State.BLOCKED) {
        return;
      }
      Thread.yield();
    }
    throw new AssertionError(message);
  }

  private static SelectionKey register(Pipe.SourceChannel source, Selector selector)
      throws IOException {
    source.configureBlocking(false);
    return source.register(selector, SelectionKey.OP_READ);
  }

  private static void require(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }
}

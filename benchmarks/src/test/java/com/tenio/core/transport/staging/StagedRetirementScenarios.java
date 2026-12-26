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

package com.tenio.core.transport.staging;

import com.tenio.core.transport.lifecycle.StagedTransportRetirement;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** Portable retirement regressions against the real Java 21 executor. */
final class StagedRetirementScenarios {
  private static final int TIMEOUT = 5;

  private StagedRetirementScenarios() { }

  /**
   * Await executor even when cleanup completes on its own thread.
   *
   * @throws Exception if the fixture operation fails
   */
  static void awaitExecutorEvenWhenCleanupCompletesOnItsOwnThread() throws Exception {
    var application = Executors.newSingleThreadExecutor();
    var cleanup = new CompletableFuture<Void>();
    var applicationEntered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var calls = new AtomicInteger();
    var retirement = new StagedTransportRetirement(application);
    try {
      var stopped = retirement.stop(() -> {
        calls.incrementAndGet();
        return cleanup;
      });
      var second = retirement.stop(() -> {
        throw new AssertionError("duplicate endpoint stop");
      });
      require(stopped == second && calls.get() == 1, "shared stop");
      var cancelledObserver = stopped.toCompletableFuture();
      cancelledObserver.cancel(true);
      require(!application.isShutdown(), "executor stays available during endpoint cleanup");
      application.execute(() -> {
        cleanup.complete(null);
        applicationEntered.countDown();
        await(release);
      });
      require(applicationEntered.await(TIMEOUT, TimeUnit.SECONDS), "cleanup callback returned");
      require(application.isShutdown(), "executor drains after endpoint cleanup");
      require(!retirement.isSuccessfullyRetired(), "cannot replace while old callback runs");
      assertPending(stopped.toCompletableFuture());
      release.countDown();
      second.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
      require(application.isTerminated() && retirement.isSuccessfullyRetired(), "clean retirement");
    } finally {
      release.countDown();
      application.shutdownNow();
    }
  }

  /**
   * Failed cleanup fences replacement but drains executor.
   *
   * @throws Exception if the fixture operation fails
   */
  static void failedCleanupFencesReplacementButDrainsExecutor() throws Exception {
    var application = Executors.newSingleThreadExecutor();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var cause = new IOException("fixture cleanup failure");
    var retirement = new StagedTransportRetirement(application);
    try {
      application.execute(() -> {
        entered.countDown();
        await(release);
      });
      require(entered.await(TIMEOUT, TimeUnit.SECONDS), "application task entered");
      var stopped = retirement.stop(() -> CompletableFuture.failedStage(cause));
      assertPending(stopped.toCompletableFuture());
      require(!retirement.isSuccessfullyRetired(), "failure cannot permit replacement");
      release.countDown();
      try {
        stopped.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        throw new AssertionError("cleanup failure was hidden");
      } catch (ExecutionException expected) {
        require(expected.getCause() == cause, "original failure retained");
      }
      require(application.isTerminated(), "executor drained even on terminal failure");
      require(!retirement.isSuccessfullyRetired(), "failed pilot remains fenced");
    } finally {
      release.countDown();
      application.shutdownNow();
    }
  }

  /**
   * Synchronous stop failure does not cancel unconfirmed live application.
   *
   * @throws Exception if the fixture operation fails
   */
  static void synchronousStopFailureDoesNotCancelUnconfirmedLiveApplication() throws Exception {
    var application = Executors.newSingleThreadExecutor();
    var retirement = new StagedTransportRetirement(application);
    var cause = new IllegalStateException("unknown endpoint state");
    try {
      var stopped = retirement.stop(() -> {
        throw cause;
      });
      try {
        stopped.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
        throw new AssertionError("synchronous failure was hidden");
      } catch (ExecutionException expected) {
        require(expected.getCause() == cause, "original synchronous failure retained");
      }
      require(!retirement.isSuccessfullyRetired(), "failed cleanup fences replacement");
      require(!application.isShutdown(), "unconfirmed endpoint retains its executor");
      require(application.submit(() -> 7).get(TIMEOUT, TimeUnit.SECONDS) == 7,
          "existing application remains usable");
    } finally {
      application.shutdownNow();
    }
  }

  private static void assertPending(CompletableFuture<Void> result) throws Exception {
    try {
      result.get(50, TimeUnit.MILLISECONDS);
      throw new AssertionError("retirement completed while application task remained active");
    } catch (TimeoutException expected) {
      // The waiter, not the application callback, must await executor termination.
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(TIMEOUT, TimeUnit.SECONDS)) {
        throw new AssertionError("fixture latch timed out");
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new AssertionError(interrupted);
    }
  }

  private static void require(boolean condition, String reason) {
    if (!condition) {
      throw new AssertionError(reason);
    }
  }
}

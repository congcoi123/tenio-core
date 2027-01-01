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

package com.tenio.core.transport.lifecycle;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Owns one staged endpoint's terminal result and its dedicated application executor.
 *
 * <p>Admission is closed by the endpoint before its cleanup stage finishes. The executor
 * remains available through that cleanup. A separate virtual waiter observes termination
 * without waiting on the executor's own callback thread. No caller can cancel shared retirement.
 */
public final class StagedTransportRetirement {
  private final ExecutorService application;
  private final AtomicBoolean requested;
  private final CompletableFuture<Void> retired;
  private final CompletionStage<Void> view;

  /**
   * Creates the retirement coordinator for an executor dedicated to the endpoint.
   *
   * @param application executor owned by this staged endpoint
   */
  public StagedTransportRetirement(ExecutorService application) {
    this.requested = new AtomicBoolean();
    this.retired = new CompletableFuture<>();
    this.view = retired.minimalCompletionStage();
    this.application = Objects.requireNonNull(application, "application");
  }

  /**
   * Requests endpoint stop exactly once and then waits for application executor termination.
   * A synchronous stop failure fences reopening rather than shutting an unconfirmed live executor.
   *
   * @param stopEndpoint asynchronous stop, including route cleanup
   * @return the shared, read-only retirement outcome
   */
  public CompletionStage<Void> stop(Supplier<CompletionStage<Void>> stopEndpoint) {
    Objects.requireNonNull(stopEndpoint, "stopEndpoint");
    if (requested.compareAndSet(false, true)) {
      try {
        Objects.requireNonNull(stopEndpoint.get(), "endpoint stop stage")
            .whenComplete((ignored, failure) -> terminateApplication(failure));
      } catch (RuntimeException | Error failure) {
        retired.completeExceptionally(failure);
      }
    }
    return view;
  }

  /**
   * Indicates whether a distinct endpoint can safely replace the retired one.
   *
   * @return true only after successful endpoint cleanup and application executor termination
   */
  public boolean isSuccessfullyRetired() {
    return retired.isDone() && !retired.isCompletedExceptionally();
  }

  private void terminateApplication(Throwable failure) {
    try {
      application.shutdown();
      if (application.isTerminated()) {
        complete(failure);
      } else {
        Thread.ofVirtual().name("tenio-staged-executor-retirement")
            .start(() -> awaitApplication(failure));
      }
    } catch (RuntimeException | Error shutdownFailure) {
      complete(merge(failure, shutdownFailure));
    }
  }

  private void awaitApplication(Throwable failure) {
    try {
      while (!application.awaitTermination(1, TimeUnit.DAYS)) {
        // Never cancel application cleanup to make an observer timeout look successful.
      }
      complete(failure);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      complete(merge(failure, interrupted));
    } catch (RuntimeException | Error shutdownFailure) {
      complete(merge(failure, shutdownFailure));
    }
  }

  private void complete(Throwable failure) {
    if (failure == null) {
      retired.complete(null);
    } else {
      retired.completeExceptionally(failure);
    }
  }

  private static Throwable merge(Throwable first, Throwable later) {
    if (first == null) {
      return later;
    }
    if (first != later) {
      first.addSuppressed(later);
    }
    return first;
  }
}

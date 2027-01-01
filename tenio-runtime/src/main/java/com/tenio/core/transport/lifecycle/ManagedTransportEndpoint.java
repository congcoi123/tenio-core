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

import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.api.TransportRegistry;
import com.tenio.core.transport.api.TransportServer;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * Coordinates one explicitly selected transport provider without owning its I/O threads.
 * This endpoint is single-use; use a new instance to start a new endpoint after shutdown.
 * A stop requested during startup waits for that attempt before cleaning up its resources.
 */
public final class ManagedTransportEndpoint {

  /**
   * Lifecycle states of a transport endpoint from creation through shutdown or failure.
   */
  public enum State {
    /** An endpoint has been created and start has not been requested. */
    NEW,
    /** The provider bind is in progress. */
    STARTING,
    /** The provider endpoint is active. */
    RUNNING,
    /** Shutdown of the provider endpoint is in progress. */
    STOPPING,
    /** Endpoint shutdown has completed. */
    STOPPED,
    /** The endpoint failed to start or stop. */
    FAILED
  }

  private final TransportRegistry registry;
  private final String providerId;
  private final TransportServerConfig config;
  private final TransportListener listener;
  private State state;
  private TransportServer server;
  private Operation startup;
  private Operation shutdown;

  /**
   * Creates the owner for a configured provider endpoint.
   *
   * @param registry registry used to resolve the provider
   * @param providerId the configured provider identifier
   * @param config the endpoint configuration
   * @param listener callback target for transport events
   */
  public ManagedTransportEndpoint(TransportRegistry registry, String providerId,
                                  TransportServerConfig config, TransportListener listener) {
    this.state = State.NEW;
    this.registry = Objects.requireNonNull(registry, "registry");
    this.providerId = Objects.requireNonNull(providerId, "providerId").trim();
    if (this.providerId.isEmpty()) {
      throw new IllegalArgumentException("Provider ID cannot be blank");
    }
    this.config = Objects.requireNonNull(config, "config");
    this.listener = Objects.requireNonNull(listener, "listener");
  }

  /**
   * Reads the lifecycle state under the endpoint lock.
   *
   * @return the current lifecycle state
   */
  public synchronized State state() {
    return state;
  }

  /**
   * Requests a provider bind for a new endpoint.
   *
   * @return the stage that completes when the endpoint starts or fails to bind
   */
  public CompletionStage<Void> start() {
    Operation operation;
    synchronized (this) {
      if (shutdown != null) {
        return CompletableFuture.failedStage(
            new IllegalStateException("Transport endpoint cannot restart after stop or failure"));
      }
      if (startup != null) {
        return startup.view();
      }
      startup = new Operation();
      operation = startup;
      state = State.STARTING;
    }

    TransportServer candidate = null;
    try {
      var provider = registry.find(providerId).orElseThrow(
          () -> new IllegalArgumentException("Transport provider is not registered: " + providerId));
      candidate = Objects.requireNonNull(provider.createServer(config), "provider server");
      candidate.setListener(listener);
    } catch (RuntimeException failure) {
      onStarted(candidate, failure);
      return operation.view();
    }

    TransportServer selected = candidate;
    invoke(selected::start).whenComplete((ignored, failure) -> onStarted(selected, failure));
    return operation.view();
  }

  /**
   * Requests shutdown and releases the provider endpoint when available.
   *
   * @return the stage that completes when endpoint shutdown finishes
   */
  public CompletionStage<Void> stop() {
    Operation operation;
    TransportServer toStop;
    synchronized (this) {
      if (shutdown != null) {
        return shutdown.view();
      }
      shutdown = new Operation();
      operation = shutdown;
      if (state == State.STARTING) {
        return operation.view();
      }
      toStop = server;
      state = State.STOPPING;
    }
    cleanup(toStop, null, operation);
    return operation.view();
  }

  private void onStarted(TransportServer candidate, Throwable rawFailure) {
    Throwable failure = unwrap(rawFailure);
    Operation stopping;
    synchronized (this) {
      server = candidate;
      if (failure != null && shutdown == null) {
        shutdown = new Operation();
      }
      stopping = shutdown;
      state = stopping == null ? State.RUNNING : State.STOPPING;
    }

    if (stopping != null) {
      cleanup(candidate, failure, stopping);
    }
    if (failure == null) {
      startup.complete(null);
    }
  }

  private void cleanup(TransportServer candidate, Throwable startupFailure, Operation stopping) {
    CompletionStage<Void> cleanup = candidate == null
        ? CompletableFuture.completedStage(null) : invoke(candidate::stop);
    cleanup.whenComplete((ignored, rawFailure) -> {
      Throwable stopFailure = unwrap(rawFailure);
      if (startupFailure != null && stopFailure != null && startupFailure != stopFailure) {
        startupFailure.addSuppressed(stopFailure);
      }
      synchronized (this) {
        server = null;
        state = startupFailure == null && stopFailure == null ? State.STOPPED : State.FAILED;
      }
      if (startupFailure != null) {
        startup.complete(startupFailure);
      }
      stopping.complete(stopFailure);
    });
  }

  private static CompletionStage<Void> invoke(Supplier<CompletionStage<Void>> action) {
    return CompletableFuture.completedFuture(null)
        .thenCompose(ignored -> Objects.requireNonNull(action.get(), "transport lifecycle stage"));
  }

  private static Throwable unwrap(Throwable failure) {
    while (failure instanceof CompletionException && failure.getCause() != null) {
      failure = failure.getCause();
    }
    return failure;
  }

  /**
   * Provides a read-only completion view for a pending endpoint lifecycle operation.
   */
  private static final class Operation {
    private final CompletableFuture<Void> result;
    private final CompletionStage<Void> view;

    /** Creates an independent endpoint completion result and its read-only view. */
    private Operation() {
      this.result = new CompletableFuture<>();
      this.view = result.minimalCompletionStage();
    }

    CompletionStage<Void> view() {
      return view;
    }

    void complete(Throwable failure) {
      if (failure == null) {
        result.complete(null);
      } else {
        result.completeExceptionally(failure);
      }
    }
  }
}

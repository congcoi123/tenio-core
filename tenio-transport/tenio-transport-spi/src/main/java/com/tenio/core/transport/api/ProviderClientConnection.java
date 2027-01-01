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

package com.tenio.core.transport.api;

import com.tenio.core.transport.capability.TransportCapabilities;
import java.net.SocketAddress;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Default idempotently-closing wrapper for one physical transport connection.
 *
 * @since 2.0.0
 */
public final class ProviderClientConnection implements ClientConnection {
  private final String providerId;
  private final TransportConnection transportConnection;
  private final Instant createdAt;
  private final AtomicReference<CompletionStage<Void>> closeStage;
  private volatile Instant closedAt;

  /**
   * Creates the physical connection facade.
   *
   * @param providerId owning provider identifier
   * @param transportConnection underlying transport
   */
  public ProviderClientConnection(String providerId, TransportConnection transportConnection) {
    this.createdAt = Instant.now();
    this.closeStage = new AtomicReference<>();
    this.providerId = Objects.requireNonNull(providerId, "providerId").trim();
    if (this.providerId.isEmpty()) {
      throw new IllegalArgumentException("Provider ID cannot be blank");
    }
    this.transportConnection = Objects.requireNonNull(transportConnection, "transportConnection");
  }

  @Override public String id() { return transportConnection.id().value(); }
  @Override public String providerId() { return providerId; }
  @Override public TransportConnection transportConnection() { return transportConnection; }
  @Override public TransportCapabilities capabilities() { return transportConnection.capabilities(); }
  @Override public Optional<SocketAddress> remoteAddress() { return transportConnection.remoteAddress(); }
  @Override
  public State state() {
    if (closedAt != null) {
      return State.CLOSED;
    }
    return closeStage.get() == null ? State.OPEN : State.CLOSING;
  }
  @Override public Instant createdAt() { return createdAt; }
  @Override public Optional<Instant> closedAt() { return Optional.ofNullable(closedAt); }

  @Override
  public CompletionStage<Void> closeAsync() {
    CompletionStage<Void> existing = closeStage.get();
    if (existing != null) {
      return existing;
    }
    CompletableFuture<Void> result = new CompletableFuture<>();
    CompletionStage<Void> observation = result.minimalCompletionStage();
    if (!closeStage.compareAndSet(null, observation)) {
      return closeStage.get();
    }
    try {
      transportConnection.closeAsync().whenComplete((ignored, failure) ->
          finishClose(result, failure));
    } catch (Throwable failure) {
      finishClose(result, failure);
    }
    return observation;
  }

  private void finishClose(CompletableFuture<Void> result, Throwable failure) {
    closedAt = Instant.now();
    if (failure == null) {
      result.complete(null);
    } else {
      result.completeExceptionally(failure);
    }
  }
}

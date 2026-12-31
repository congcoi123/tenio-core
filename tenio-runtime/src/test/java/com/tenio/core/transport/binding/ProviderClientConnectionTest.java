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

package com.tenio.core.transport.binding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.transport.api.ProviderClientConnection;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Exercises default client connection behavior through {@code
 * cancellingAnObservationCannotCompleteThePhysicalCloseEarly}, {@code
 * reentrantDelegateCloseObservesOnePublishedStage}, {@code terminalFailureIsRetainedForRepeatedCallers}.
 */
class ProviderClientConnectionTest {

    /**
     * Future wait seconds for this fixture.
     */
    private static final int FUTURE_WAIT_SECONDS = 2;

    /**
     * Creates a test instance for JUnit.
     */
    ProviderClientConnectionTest() {
    }

  /**
   * Tests cancelling an observation cannot complete the physical close early.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void cancellingAnObservationCannotCompleteThePhysicalCloseEarly() throws Exception {
    TransportConnection transport = mock(TransportConnection.class);
    CompletableFuture<Void> physicalClose = new CompletableFuture<>();
    when(transport.closeAsync()).thenReturn(physicalClose);
    var connection = new ProviderClientConnection("test", transport);

    assertEquals(ClientConnection.State.OPEN, connection.state());
    var close = connection.closeAsync();
    assertTrue(close.toCompletableFuture().cancel(false));

    assertSame(close, connection.closeAsync());
    assertEquals(ClientConnection.State.CLOSING, connection.state());
    assertTrue(connection.closedAt().isEmpty());
    assertFalse(close.toCompletableFuture().isDone());
    assertFalse(physicalClose.isDone());

    physicalClose.complete(null);
    close.toCompletableFuture().get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
    assertEquals(ClientConnection.State.CLOSED, connection.state());
    assertTrue(connection.closedAt().isPresent());
    verify(transport).closeAsync();
  }

  /**
   * Tests reentrant delegate close observes one published stage.
   */
  @Test
  void reentrantDelegateCloseObservesOnePublishedStage() {
    TransportConnection transport = mock(TransportConnection.class);
    var connection = new ProviderClientConnection("test", transport);
    var nested = new AtomicReference<CompletionStage<Void>>();
    when(transport.closeAsync()).thenAnswer(invocation -> {
      assertEquals(ClientConnection.State.CLOSING, connection.state());
      nested.set(connection.closeAsync());
      return CompletableFuture.completedFuture(null);
    });

    var close = connection.closeAsync();

    close.toCompletableFuture().join();
    assertSame(close, nested.get());
    assertEquals(ClientConnection.State.CLOSED, connection.state());
    verify(transport).closeAsync();
  }

  /**
   * Tests terminal failure is retained for repeated callers.
   */
  @Test
  void terminalFailureIsRetainedForRepeatedCallers() {
    TransportConnection transport = mock(TransportConnection.class);
    IOException error = new IOException("synthetic transport failure");
    when(transport.closeAsync()).thenReturn(CompletableFuture.failedFuture(error));
    var connection = new ProviderClientConnection("test", transport);

    var close = connection.closeAsync();

    var failure = assertThrows(CompletionException.class, () -> close.toCompletableFuture().join());
    assertSame(error, failure.getCause());
    assertSame(close, connection.closeAsync());
    assertEquals(ClientConnection.State.CLOSED, connection.state());
    assertTrue(connection.closedAt().isPresent());
    verify(transport).closeAsync();
  }
}

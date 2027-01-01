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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

/**
 * Exercises staged packet route behavior through {@code failedWriterTailStillClosesTheUnderlyingStream}, {@code
 * overflowTerminatesRatherThanDecodingBytesAfterARejectedChunk}.
 */
class StagedPacketRouteTest {

  /**
   * Creates a test instance for JUnit.
   */
  StagedPacketRouteTest() {
  }

  /**
   * Tests failed writer tail still closes the underlying stream.
   */
  @Test
  void failedWriterTailStillClosesTheUnderlyingStream() {
    var stream = new FixtureStream();
    var route = new StagedPacketRoute(stream, Runnable::run, ignored -> { }, 1, 16);
    var sent = route.write(ByteBuffer.wrap(new byte[] {1}));
    var failed = new IllegalStateException("synthetic transport write failure");
    stream.write.completeExceptionally(failed);
    assertSame(failed, failure(sent));
    var closed = route.closeAsync();
    assertSame(closed, route.termination());
    assertEquals(1, stream.closes);
    assertFalse(closed.toCompletableFuture().isDone());
    stream.closed.complete(null);
    Throwable cause = failure(closed);
    while (cause instanceof CompletionException) {
      cause = cause.getCause();
    }
    assertSame(failed, cause);
    assertInstanceOf(IllegalStateException.class, failure(route.write(ByteBuffer.allocate(1))));
  }

  /**
   * Tests overflow terminates rather than decoding bytes after A rejected chunk.
   */
  @Test
  void overflowTerminatesRatherThanDecodingBytesAfterARejectedChunk() {
    var stream = new FixtureStream();
    var executor = new ArrayDeque<Runnable>();
    var route = new StagedPacketRoute(stream, executor::addLast,
        ignored -> { throw new AssertionError("discarded chunks must not run"); }, 1, 1);
    stream.listener.onData(ByteBuffer.wrap(new byte[] {1}));
    stream.listener.onData(ByteBuffer.wrap(new byte[] {2}));
    assertEquals(1, executor.size());
    assertFalse(route.termination().toCompletableFuture().isDone());
    executor.removeFirst().run();
    assertEquals(1, stream.closes);
    stream.closed.complete(null);
    assertInstanceOf(RejectedExecutionException.class, failure(route.termination()));
    assertTrue(executor.isEmpty());
  }

  private static Throwable failure(CompletionStage<?> stage) {
    return assertThrows(CompletionException.class, () -> stage.toCompletableFuture().join())
        .getCause();
  }

  /**
   * Test fixture stream used by {@code StagedPacketRouteTest}, with {@code id}, {@code setListener}, {@code write}
   * operations.
   */
  private static final class FixtureStream implements ReliableStream {
    private final CompletableFuture<Void> write;
    private final CompletableFuture<Void> closed;
    private StreamListener listener;
    private int closes;

    /** Creates independent completion state for the stream fixture. */
    private FixtureStream() {
      this.write = new CompletableFuture<>();
      this.closed = new CompletableFuture<>();
    }

    @Override public StreamId id() { return new StreamId(1); }
    @Override public void setListener(StreamListener listener) { this.listener = listener; }
    @Override public CompletionStage<Void> write(ByteBuffer data) { return write; }

    @Override public CompletionStage<Void> closeAsync() {
      closes++;
      return closed;
    }
  }
}

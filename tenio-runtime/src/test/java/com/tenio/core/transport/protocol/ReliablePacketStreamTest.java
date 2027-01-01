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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

/**
 * Exercises reliable packet stream behavior through {@code
 * copiesOnlyRemainingBytesAndPreservesCallbackChunkBoundaries}, {@code
 * closeNotificationIsOnceAndFurtherChunksAreIgnored}, {@code
 * writesAlreadyEncodedBytesAndCloseWaitsForWriteCompletion} and related scenarios.
 */
class ReliablePacketStreamTest {

    /**
     * Creates a test instance for JUnit.
     */
    ReliablePacketStreamTest() {
    }

  /**
   * Tests copies only remaining bytes and preserves callback chunk boundaries.
   */
  @Test
  void copiesOnlyRemainingBytesAndPreservesCallbackChunkBoundaries() {
    var stream = new FixtureStream();
    List<byte[]> chunks = new ArrayList<>();
    ReliablePacketStream.attach(stream, chunks::add, ignored -> { });
    byte[] reusable = {0, 1, 2, 0};
    ByteBuffer view = ByteBuffer.wrap(reusable);
    view.position(1);
    view.limit(3);
    stream.listener.onData(view);
    reusable[1] = 9;
    stream.listener.onData(ByteBuffer.wrap(new byte[] {3}));
    stream.listener.onData(ByteBuffer.allocate(0));
    assertEquals(1, view.position());
    assertEquals(3, view.limit());
    assertEquals(2, chunks.size());
    assertArrayEquals(new byte[] {1, 2}, chunks.getFirst());
    assertArrayEquals(new byte[] {3}, chunks.get(1));
  }

  /**
   * Tests close notification is once and further chunks are ignored.
   */
  @Test
  void closeNotificationIsOnceAndFurtherChunksAreIgnored() {
    var stream = new FixtureStream();
    List<byte[]> chunks = new ArrayList<>();
    List<Throwable> stops = new ArrayList<>();
    ReliablePacketStream.attach(stream, chunks::add, stops::add);
    var original = new IOException("synthetic transport failure");
    stream.listener.onClosed(original);
    stream.listener.onClosed(null);
    stream.listener.onData(ByteBuffer.wrap(new byte[] {1}));
    assertEquals(1, stops.size());
    assertSame(original, stops.getFirst());
    assertTrue(chunks.isEmpty());
  }

  /**
   * Tests writes already encoded bytes and close waits for write completion.
   */
  @Test
  void writesAlreadyEncodedBytesAndCloseWaitsForWriteCompletion() {
    var stream = new FixtureStream();
    var bridge = ReliablePacketStream.attach(stream, ignored -> { }, ignored -> { });
    ByteBuffer bytes = ByteBuffer.wrap(new byte[] {0, 1, 2, 0});
    bytes.position(1);
    bytes.limit(3);
    var write = bridge.write(bytes);
    var close = bridge.closeAsync();
    assertEquals(1, bytes.position());
    assertEquals(3, bytes.limit());
    assertArrayEquals(new byte[] {1, 2}, stream.sent);
    assertEquals(0, stream.closes);
    assertFalse(close.toCompletableFuture().isDone());
    stream.write.complete(null);
    write.toCompletableFuture().join();
    close.toCompletableFuture().join();
    assertEquals(1, stream.closes);
    assertSame(close, bridge.closeAsync());
  }

  /**
   * Tests requires explicit byte and close consumers before installing listener.
   */
  @Test
  void requiresExplicitByteAndCloseConsumersBeforeInstallingListener() {
    var stream = new FixtureStream();
    assertThrows(NullPointerException.class,
        () -> ReliablePacketStream.attach(stream, null, ignored -> { }));
    assertThrows(NullPointerException.class,
        () -> ReliablePacketStream.attach(stream, ignored -> { }, null));
    assertEquals(0, stream.listenerInstalls);
  }

  /**
   * Test fixture stream used by {@code ReliablePacketStreamTest}, with {@code id}, {@code setListener}, {@code write}
   * operations.
   */
  private static final class FixtureStream implements ReliableStream {
    private final CompletableFuture<Void> write;
    private StreamListener listener;
    private byte[] sent;
    private int closes;
    private int listenerInstalls;

    /** Creates independent completion state for the stream fixture. */
    private FixtureStream() {
      this.write = new CompletableFuture<>();
    }

    @Override public StreamId id() { return new StreamId(0); }
    @Override public void setListener(StreamListener next) {
      listener = next;
      listenerInstalls++;
    }
    @Override public CompletionStage<Void> write(ByteBuffer data) {
      sent = new byte[data.remaining()];
      data.get(sent);
      return write;
    }
    @Override public CompletionStage<Void> closeAsync() {
      closes++;
      return CompletableFuture.completedStage(null);
    }
  }
}

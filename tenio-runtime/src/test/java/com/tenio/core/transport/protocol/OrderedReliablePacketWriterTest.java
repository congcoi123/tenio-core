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
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/

package com.tenio.core.transport.protocol;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import org.junit.jupiter.api.Test;

/**
 * Exercises ordered reliable packet writer behavior through {@code
 * writesAreOrderedAndCloseWaitsForFinalAcceptedPacket}, {@code
 * failedWritePoisonsQueueAndDoesNotCloseStreamOutOfOrder}, {@code
 * streamReceivesReadOnlyViewsAndCallerBufferStateIsPreserved} and related scenarios.
 */
class OrderedReliablePacketWriterTest {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 5;

    /**
     * Short future wait seconds for this fixture.
     */
    private static final int SHORT_FUTURE_WAIT_SECONDS = 2;

    /**
     * Long future wait seconds for this fixture.
     */
    private static final int LONG_FUTURE_WAIT_SECONDS = 5;

    /**
     * Creates a test instance for JUnit.
     */
    OrderedReliablePacketWriterTest() {
    }

  /**
   * Tests writes are ordered and close waits for final accepted packet.
   */
  @Test
  void writesAreOrderedAndCloseWaitsForFinalAcceptedPacket() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    ByteBuffer first = ByteBuffer.wrap(new byte[] {1});
    ByteBuffer second = ByteBuffer.wrap(new byte[] {2});

    CompletionStage<Void> firstResult = writer.write(first);
    CompletionStage<Void> secondResult = writer.write(second);
    CompletionStage<Void> closeResult = writer.closeAsync();

    assertEquals(List.of(1), stream.started);
    assertFalse(closeResult.toCompletableFuture().isDone());
    CompletionStage<Void> rejected = writer.write(ByteBuffer.wrap(new byte[] {3}));
    assertTrue(rejected.toCompletableFuture().isCompletedExceptionally());

    stream.pending.get(0).complete(null);
    assertEquals(List.of(1, 2), stream.started);
    assertFalse(closeResult.toCompletableFuture().isDone());
    stream.pending.get(1).complete(null);

    firstResult.toCompletableFuture().join();
    secondResult.toCompletableFuture().join();
    closeResult.toCompletableFuture().join();
    assertTrue(stream.closed);
    assertEquals(1, stream.closeCalls);
  }

  /**
   * Tests failed write poisons queue and does not close stream out of order.
   */
  @Test
  void failedWritePoisonsQueueAndDoesNotCloseStreamOutOfOrder() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    CompletionStage<Void> first = writer.write(ByteBuffer.wrap(new byte[] {1}));
    CompletionStage<Void> second = writer.write(ByteBuffer.wrap(new byte[] {2}));
    CompletionStage<Void> close = writer.closeAsync();

    stream.pending.get(0).completeExceptionally(new IllegalStateException("write failed"));

    assertTrue(first.toCompletableFuture().isCompletedExceptionally());
    assertTrue(second.toCompletableFuture().isCompletedExceptionally());
    assertTrue(close.toCompletableFuture().isCompletedExceptionally());
    assertEquals(List.of(1), stream.started);
    assertEquals(0, stream.closeCalls);
  }

  /**
   * Tests stream receives read only views and caller buffer state is preserved.
   */
  @Test
  void streamReceivesReadOnlyViewsAndCallerBufferStateIsPreserved() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    ByteBuffer packet = ByteBuffer.wrap(new byte[] {4, 5, 6});
    packet.position(1);
    packet.limit(2);

    writer.write(packet);

    assertEquals(1, packet.position());
    assertEquals(2, packet.limit());
    assertTrue(stream.buffers.get(0).isReadOnly());
    assertEquals(1, stream.buffers.get(0).position());
    assertEquals(2, stream.buffers.get(0).limit());
  }

  /**
   * Tests constructor rejects null stream.
   */
  @Test
  void constructorRejectsNullStream() {
    assertThrows(NullPointerException.class, () -> new OrderedReliablePacketWriter(null));
  }

  /**
   * Tests inline reentrant write cannot pass the write that triggered it.
   */
  @Test
  void inlineReentrantWriteCannotPassTheWriteThatTriggeredIt() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    AtomicReference<CompletionStage<Void>> next = new AtomicReference<>();
    stream.onWrite = value -> {
      if (value == 1) {
        next.set(writer.write(ByteBuffer.wrap(new byte[] {2})));
      }
    };

    var first = writer.write(ByteBuffer.wrap(new byte[] {1}));

    assertEquals(List.of(1), stream.started);
    assertFalse(next.get().toCompletableFuture().isDone());
    stream.pending.getFirst().complete(null);
    assertEquals(List.of(1, 2), stream.started);
    stream.pending.get(1).complete(null);
    first.toCompletableFuture().join();
    next.get().toCompletableFuture().join();
  }

  /**
   * Tests inline reentrant close waits for the write that triggered it.
   */
  @Test
  void inlineReentrantCloseWaitsForTheWriteThatTriggeredIt() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    AtomicReference<CompletionStage<Void>> close = new AtomicReference<>();
    stream.onWrite = value -> close.set(writer.closeAsync());

    var write = writer.write(ByteBuffer.wrap(new byte[] {1}));

    assertFalse(close.get().toCompletableFuture().isDone());
    assertEquals(0, stream.closeCalls);
    assertTrue(writer.write(ByteBuffer.wrap(new byte[] {2})).toCompletableFuture()
        .isCompletedExceptionally());
    stream.pending.getFirst().complete(null);
    write.toCompletableFuture().join();
    close.get().toCompletableFuture().join();
    assertEquals(1, stream.closeCalls);
  }

  /**
   * Tests inline reentrant close during delegate close shares the same stage.
   */
  @Test
  void inlineReentrantCloseDuringDelegateCloseSharesTheSameStage() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    AtomicReference<CompletionStage<Void>> nested = new AtomicReference<>();
    stream.onClose = () -> {
      if (stream.closeCalls == 1) {
        nested.set(writer.closeAsync());
      }
    };

    var close = writer.closeAsync();

    close.toCompletableFuture().join();
    assertSame(close, nested.get());
    assertSame(close, writer.closeAsync());
    assertEquals(1, stream.closeCalls);
  }

  /**
   * Tests cancelling an observation does not cancel the ordered write or its successor.
   */
  @Test
  void cancellingAnObservationDoesNotCancelTheOrderedWriteOrItsSuccessor() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    var first = writer.write(ByteBuffer.wrap(new byte[] {1}));
    var firstObservation = first.toCompletableFuture();
    var second = writer.write(ByteBuffer.wrap(new byte[] {2}));
    var close = writer.closeAsync();

    assertTrue(firstObservation.cancel(false));
    assertEquals(List.of(1), stream.started);
    assertFalse(second.toCompletableFuture().isDone());
    assertFalse(close.toCompletableFuture().isDone());
    stream.pending.getFirst().complete(null);
    assertEquals(List.of(1, 2), stream.started);
    stream.pending.get(1).complete(null);
    first.toCompletableFuture().join();
    second.toCompletableFuture().join();
    close.toCompletableFuture().join();
    assertEquals(1, stream.closeCalls);
  }

  /**
   * Tests another caller can reserve close while delegate write is running.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void anotherCallerCanReserveCloseWhileDelegateWriteIsRunning() throws Exception {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    stream.onWrite = value -> {
      arrived.countDown();
      try {
        assertTrue(release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      } catch (InterruptedException exception) {
        Thread.currentThread().interrupt();
        throw new AssertionError(exception);
      }
    };

    try (var pool = Executors.newFixedThreadPool(2)) {
      var writeCall = pool.submit(() -> writer.write(ByteBuffer.wrap(new byte[] {1})));
      try {
        assertTrue(arrived.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        var close = pool.submit(writer::closeAsync).get(SHORT_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertFalse(close.toCompletableFuture().isDone());
        release.countDown();
        var write = writeCall.get(LONG_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        stream.pending.getFirst().complete(null);
        write.toCompletableFuture().get(SHORT_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        close.toCompletableFuture().get(SHORT_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals(1, stream.closeCalls);
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests cancelling close observation does not cancel the actual close.
   */
  @Test
  void cancellingCloseObservationDoesNotCancelTheActualClose() {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    var write = writer.write(ByteBuffer.wrap(new byte[] {1}));
    var close = writer.closeAsync();

    assertTrue(close.toCompletableFuture().cancel(false));
    assertFalse(close.toCompletableFuture().isDone());
    stream.pending.getFirst().complete(null);

    write.toCompletableFuture().join();
    close.toCompletableFuture().join();
    assertSame(close, writer.closeAsync());
    assertEquals(1, stream.closeCalls);
  }

  /**
   * Tests backlog with inline completions drains in order.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void backlogWithInlineCompletionsDrainsInOrder() throws Exception {
    ControlledStream stream = new ControlledStream();
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);
    stream.onWrite = value -> {
      if (stream.pending.size() > 1) {
        stream.pending.getLast().complete(null);
      }
    };
    int count = 4096;
    List<CompletionStage<Void>> accepted = new ArrayList<>();
    List<Integer> expected = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      int value = i % 256;
      expected.add(value);
      accepted.add(writer.write(ByteBuffer.wrap(new byte[] {(byte) value})));
    }
    var close = writer.closeAsync();
    assertEquals(List.of(0), stream.started);

    stream.pending.getFirst().complete(null);

    close.toCompletableFuture().get(LONG_FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
    assertEquals(expected, stream.started);
    for (CompletionStage<Void> result : accepted) {
      result.toCompletableFuture().join();
    }
    assertEquals(1, stream.closeCalls);
  }

  /**
   * Test controlled stream used by {@code OrderedReliablePacketWriterTest}, with {@code id}, {@code setListener},
   * {@code write} operations.
   */
  private static final class ControlledStream implements ReliableStream {
    private final List<Integer> started;
    private final List<CompletableFuture<Void>> pending;
    private final List<ByteBuffer> buffers;
    private IntConsumer onWrite;
    private Runnable onClose;
    private boolean closed;
    private int closeCalls;

    /** Creates pending writes and buffers for the deterministic stream fixture. */
    private ControlledStream() {
      this.started = new ArrayList<>();
      this.pending = new ArrayList<>();
      this.buffers = new ArrayList<>();
      this.onWrite = value -> { };
      this.onClose = () -> { };
    }

    @Override
    public StreamId id() {
      return new StreamId(0);
    }

    @Override
    public void setListener(StreamListener listener) {
      // Not needed by this deterministic outbound-only test double.
    }

    @Override
    public CompletionStage<Void> write(ByteBuffer data) {
      started.add(Byte.toUnsignedInt(data.get(data.position())));
      buffers.add(data);
      CompletableFuture<Void> result = new CompletableFuture<>();
      pending.add(result);
      onWrite.accept(Byte.toUnsignedInt(data.get(data.position())));
      return result;
    }

    @Override
    public CompletionStage<Void> closeAsync() {
      closeCalls++;
      onClose.run();
      closed = true;
      return CompletableFuture.completedFuture(null);
    }
  }
}

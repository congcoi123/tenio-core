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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.entity.outbound.internal.OutboundQueueDispatcher;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Exercises outbound queue dispatcher behavior through {@code
 * acknowledgesOnlyAfterSuccessfulWriteAndPreservesFifoOrder}, {@code
 * failedWriteDiscardsConnectionQueueAndNotifiesOwner}, {@code encodingFailureReleasesClaimAndAllowsRetry} and related
 * scenarios.
 */
class OutboundQueueDispatcherTest {

    /**
     * Creates a test instance for JUnit.
     */
    OutboundQueueDispatcherTest() {
    }

  /**
   * Tests acknowledges only after successful write and preserves fifo order.
   */
  @Test
  void acknowledgesOnlyAfterSuccessfulWriteAndPreservesFifoOrder() {
    var queue = newQueue();
    Packet first = packet(1);
    Packet second = packet(2);
    queue.put(first);
    queue.put(second);
    ControlledWriter writer = new ControlledWriter();
    var dispatcher = new OutboundQueueDispatcher(queue, writer,
        packet -> ByteBuffer.wrap(packet.getData()));

    CompletionStage<Boolean> firstResult = dispatcher.dispatchNext();
    assertEquals(2, queue.getSize());
    assertEquals(List.of(1), writer.started);
    assertFalse(dispatcher.dispatchNext().toCompletableFuture().join());

    writer.pending.get(0).complete(null);
    assertTrue(firstResult.toCompletableFuture().join());
    assertEquals(1, queue.getSize());

    CompletionStage<Boolean> secondResult = dispatcher.dispatchNext();
    assertEquals(List.of(1, 2), writer.started);
    writer.pending.get(1).complete(null);
    assertTrue(secondResult.toCompletableFuture().join());
    assertEquals(0, queue.getSize());
  }

  /**
   * Tests failed write discards connection queue and notifies owner.
   */
  @Test
  void failedWriteDiscardsConnectionQueueAndNotifiesOwner() {
    var queue = newQueue();
    Packet packet = packet(7);
    queue.put(packet);
    ControlledWriter writer = new ControlledWriter();
    IllegalStateException failure = new IllegalStateException("write failed");
    var reported = new ArrayList<Throwable>();
    var dispatcher = new OutboundQueueDispatcher(queue, writer,
        value -> ByteBuffer.wrap(value.getData()), reported::add);

    CompletionStage<Boolean> result = dispatcher.dispatchNext();
    writer.pending.get(0).completeExceptionally(failure);

    assertTrue(result.toCompletableFuture().isCompletedExceptionally());
    assertEquals(0, queue.getSize());
    assertSame(failure, reported.get(0));
    assertNull(queue.claim());
    assertThrows(CompletionException.class,
        () -> dispatcher.dispatchNext().toCompletableFuture().join());
  }

  /**
   * Tests encoding failure releases claim and allows retry.
   */
  @Test
  void encodingFailureReleasesClaimAndAllowsRetry() {
    var queue = newQueue();
    Packet packet = packet(9);
    queue.put(packet);
    ControlledWriter writer = new ControlledWriter();
    var dispatcher = new OutboundQueueDispatcher(queue, writer,
        value -> { throw new IllegalArgumentException("cannot encode"); });

    assertTrue(dispatcher.dispatchNext().toCompletableFuture().isCompletedExceptionally());
    assertEquals(packet, queue.claim());
    queue.release(packet);
    assertTrue(writer.started.isEmpty());
  }

  /**
   * Tests final packet waits for write then closes and discards later packets.
   */
  @Test
  void finalPacketWaitsForWriteThenClosesAndDiscardsLaterPackets() {
    var queue = newQueue();
    Packet last = packet(1);
    when(last.isMarkedAsLast()).thenReturn(true);
    queue.put(last);
    queue.put(packet(2));
    var writer = new ControlledWriter();
    var close = new CompletableFuture<Void>();
    var closes = new AtomicInteger();
    var dispatcher = OutboundQueueDispatcher.withFinalPacketClose(queue, writer,
        value -> ByteBuffer.wrap(value.getData()), failure -> { throw new AssertionError(failure); },
        () -> {
          closes.incrementAndGet();
          return close;
        });

    var dispatch = dispatcher.dispatchNext().toCompletableFuture();
    assertEquals(List.of(1), writer.started);
    assertEquals(2, queue.getSize());
    assertEquals(0, closes.get());
    assertFalse(dispatcher.dispatchNext().toCompletableFuture().join());
    writer.pending.getFirst().complete(null);

    assertEquals(1, closes.get());
    assertEquals(0, queue.getSize());
    assertFalse(dispatch.isDone());
    assertFalse(dispatcher.dispatchNext().toCompletableFuture().join());
    close.complete(null);
    assertTrue(dispatch.join());
    assertEquals(List.of(1), writer.started);
    assertEquals(1, closes.get());
  }

  /**
   * Tests final write failure does not request orderly close.
   */
  @Test
  void finalWriteFailureDoesNotRequestOrderlyClose() {
    var queue = newQueue();
    Packet last = packet(1);
    when(last.isMarkedAsLast()).thenReturn(true);
    queue.put(last);
    var writer = new ControlledWriter();
    var closes = new AtomicInteger();
    var reported = new ArrayList<Throwable>();
    var dispatcher = OutboundQueueDispatcher.withFinalPacketClose(queue, writer,
        value -> ByteBuffer.wrap(value.getData()), reported::add, () -> {
          closes.incrementAndGet();
          return CompletableFuture.completedStage(null);
        });
    var dispatch = dispatcher.dispatchNext().toCompletableFuture();
    var failure = new IllegalStateException("synthetic write failure");
    writer.pending.getFirst().completeExceptionally(failure);
    assertSame(failure, assertThrows(CompletionException.class, dispatch::join).getCause());
    assertEquals(List.of(failure), reported);
    assertEquals(0, closes.get());
    assertEquals(0, queue.getSize());
  }

  /**
   * Tests drained close failure is reported without resending the final packet.
   */
  @Test
  void drainedCloseFailureIsReportedWithoutResendingTheFinalPacket() {
    var queue = newQueue();
    Packet last = packet(1);
    when(last.isMarkedAsLast()).thenReturn(true);
    queue.put(last);
    var writer = new ControlledWriter();
    var failure = new IllegalStateException("synthetic close failure");
    var dispatcher = OutboundQueueDispatcher.withFinalPacketClose(queue, writer,
        value -> ByteBuffer.wrap(value.getData()), cause -> { throw new AssertionError(cause); },
        () -> CompletableFuture.failedStage(failure));
    var dispatch = dispatcher.dispatchNext().toCompletableFuture();
    writer.pending.getFirst().complete(null);
    assertSame(failure, assertThrows(CompletionException.class, dispatch::join).getCause());
    assertFalse(dispatcher.dispatchNext().toCompletableFuture().join());
    assertEquals(List.of(1), writer.started);
  }

  /**
   * Tests packet aware writer keeps one claim across reliable and consumed datagram attempts.
   */
  @Test
  void packetAwareWriterKeepsOneClaimAcrossReliableAndConsumedDatagramAttempts() {
    var queue = newQueue();
    Packet reliable = packet(1);
    Packet datagram = packet(2);
    Packet last = packet(3);
    when(datagram.isDatagram()).thenReturn(true);
    when(last.isMarkedAsLast()).thenReturn(true);
    queue.put(reliable);
    queue.put(datagram);
    queue.put(last);
    var first = new CompletableFuture<Void>();
    var written = new ArrayList<Integer>();
    var closes = new AtomicInteger();
    var dispatcher = OutboundQueueDispatcher.withPacketWriterAndFinalPacketClose(queue, packet -> {
      int id = packet.getData()[0];
      written.add(id);
      // A locally dropped unreliable datagram is consumed without failure or retry.
      return id == 1 ? first : CompletableFuture.completedFuture(null);
    }, failure -> { throw new AssertionError(failure); }, () -> {
      closes.incrementAndGet();
      return CompletableFuture.completedFuture(null);
    });
    var pending = dispatcher.dispatchNext().toCompletableFuture();
    assertFalse(dispatcher.dispatchNext().toCompletableFuture().join());
    assertEquals(List.of(1), written);
    first.complete(null);
    assertTrue(pending.join());
    assertTrue(dispatcher.dispatchNext().toCompletableFuture().join());
    assertTrue(dispatcher.dispatchNext().toCompletableFuture().join());
    assertEquals(List.of(1, 2, 3), written);
    assertEquals(1, closes.get());
    assertEquals(0, queue.getSize());
    assertFalse(dispatcher.dispatchNext().toCompletableFuture().join());
  }

  private static OutboundQueue newQueue() {
    OutboundQueue queue = new OutboundQueue();
    queue.configureMaxSize(10);
    queue.configureOutboundQueuePolicy((outboundQueue, packet, capacityExceeded) -> Decision.ACCEPT);
    return queue;
  }

  private static Packet packet(int value) {
    Packet packet = mock(Packet.class);
    when(packet.getData()).thenReturn(new byte[] {(byte) value});
    return packet;
  }

  /**
   * Test controlled writer used by {@code OutboundQueueDispatcherTest}, with {@code write} operations.
   */
  private static final class ControlledWriter implements ReliablePacketWriter {
    private final List<Integer> started;
    private final List<CompletableFuture<Void>> pending;

    /** Creates pending-write coordination for the deterministic writer fixture. */
    private ControlledWriter() {
      this.started = new ArrayList<>();
      this.pending = new ArrayList<>();
    }

    @Override
    public CompletionStage<Void> write(ByteBuffer encodedPacket) {
      started.add(Byte.toUnsignedInt(encodedPacket.get(encodedPacket.position())));
      CompletableFuture<Void> result = new CompletableFuture<>();
      pending.add(result);
      return result;
    }
  }
}

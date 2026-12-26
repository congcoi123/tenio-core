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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

/** Test-only comparison harness; it does not replace or invoke production TCP routing. */
class TcpWriterParityHarnessTest {

    /**
     * Creates a test instance for JUnit.
     */
    TcpWriterParityHarnessTest() {
    }

  /**
   * Tests spi writer produces same wire bytes as legacy partial write remainder loop.
   */
  @Test
  void spiWriterProducesSameWireBytesAsLegacyPartialWriteRemainderLoop() {
    byte[] firstPacket = wirePacket(1, 2, 3, 4, 5, 6, 7);
    byte[] secondPacket = wirePacket(8, 9, 10, 11);

    LegacyPartialWriteModel legacy = new LegacyPartialWriteModel(3, 2, 4, 1, 8);
    legacy.writePacket(firstPacket);
    legacy.writePacket(secondPacket);

    RecordingReliableStream stream = new RecordingReliableStream();
    OrderedReliablePacketWriter spi = new OrderedReliablePacketWriter(stream);
    spi.write(ByteBuffer.wrap(firstPacket)).toCompletableFuture().join();
    spi.write(ByteBuffer.wrap(secondPacket)).toCompletableFuture().join();

    assertArrayEquals(legacy.bytes(), stream.bytes());
    assertEquals(firstPacket.length + secondPacket.length, legacy.bytesWritten());
    assertEquals(2, legacy.packetsCompleted());
    assertEquals(legacy.bytesWritten(), stream.bytesWritten());
  }

  /**
   * Tests ordered spi writer does not submit next packet until backpressured write completes.
   */
  @Test
  void orderedSpiWriterDoesNotSubmitNextPacketUntilBackpressuredWriteCompletes() {
    RecordingReliableStream stream = new RecordingReliableStream();
    stream.deferWrites = true;
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);

    CompletionStage<Void> first = writer.write(ByteBuffer.wrap(wirePacket(1, 2)));
    CompletionStage<Void> second = writer.write(ByteBuffer.wrap(wirePacket(3, 4)));

    assertEquals(1, stream.submitted.size());
    assertFalse(first.toCompletableFuture().isDone());
    assertFalse(second.toCompletableFuture().isDone());

    stream.pending.get(0).complete(null);
    assertTrue(first.toCompletableFuture().isDone());
    assertEquals(2, stream.submitted.size());

    stream.pending.get(1).complete(null);
    second.toCompletableFuture().join();
    assertArrayEquals(wirePacket(1, 2, 3, 4), stream.bytes());
  }

  /**
   * Tests failed spi write is propagated and later packet is not submitted.
   */
  @Test
  void failedSpiWriteIsPropagatedAndLaterPacketIsNotSubmitted() {
    RecordingReliableStream stream = new RecordingReliableStream();
    stream.deferWrites = true;
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);

    CompletionStage<Void> first = writer.write(ByteBuffer.wrap(wirePacket(1, 2, 3)));
    CompletionStage<Void> second = writer.write(ByteBuffer.wrap(wirePacket(4, 5, 6)));
    stream.pending.get(0).completeExceptionally(new IllegalStateException("injected write failure"));

    assertTrue(first.toCompletableFuture().isCompletedExceptionally());
    assertTrue(second.toCompletableFuture().isCompletedExceptionally());
    assertEquals(1, stream.submitted.size());
  }

  /**
   * Tests close after final packet waits for accepted spi write.
   */
  @Test
  void closeAfterFinalPacketWaitsForAcceptedSpiWrite() {
    RecordingReliableStream stream = new RecordingReliableStream();
    stream.deferWrites = true;
    OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(stream);

    CompletionStage<Void> packetWrite = writer.write(ByteBuffer.wrap(wirePacket(5, 6, 7)));
    CompletionStage<Void> close = writer.closeAsync();

    assertEquals(0, stream.closeCalls);
    stream.pending.get(0).complete(null);
    packetWrite.toCompletableFuture().join();
    close.toCompletableFuture().join();
    assertEquals(1, stream.closeCalls);
    assertArrayEquals(wirePacket(5, 6, 7), stream.bytes());
  }

  private static byte[] wirePacket(int... values) {
    byte[] bytes = new byte[values.length];
    for (int i = 0; i < values.length; i++) {
      bytes[i] = (byte) values[i];
    }
    return bytes;
  }

  /** Models SocketWriterHandler's retain-remainder/retry-on-next-ticket behavior. */
  private static final class LegacyPartialWriteModel {
    private final int[] writeLimits;
    private final ByteArrayOutputStream sink = new ByteArrayOutputStream();
    private int nextLimit;
    private long bytesWritten;
    private int packetsCompleted;

    private LegacyPartialWriteModel(int... writeLimits) {
      this.writeLimits = writeLimits;
    }

    private void writePacket(byte[] packet) {
      ByteBuffer remaining = ByteBuffer.wrap(packet);
      while (remaining.hasRemaining()) {
        int count = Math.min(remaining.remaining(), writeLimits[nextLimit++ % writeLimits.length]);
        byte[] fragment = new byte[count];
        remaining.get(fragment);
        sink.writeBytes(fragment);
        bytesWritten += count;
      }
      packetsCompleted++;
    }

    private byte[] bytes() { return sink.toByteArray(); }
    private long bytesWritten() { return bytesWritten; }
    private int packetsCompleted() { return packetsCompleted; }
  }

  /**
   * Test recording reliable stream used by {@code TcpWriterParityHarnessTest}, with {@code id}, {@code setListener},
   * {@code write} operations.
   */
  private static final class RecordingReliableStream implements ReliableStream {
    private final ByteArrayOutputStream sink = new ByteArrayOutputStream();
    private final List<byte[]> submitted = new ArrayList<>();
    private final List<CompletableFuture<Void>> pending = new ArrayList<>();
    private boolean deferWrites;
    private int closeCalls;

    @Override
    public StreamId id() { return new StreamId(0); }

    @Override
    public void setListener(StreamListener listener) { }

    @Override
    public CompletionStage<Void> write(ByteBuffer data) {
      byte[] copy = new byte[data.remaining()];
      data.asReadOnlyBuffer().get(copy);
      submitted.add(copy);
      CompletableFuture<Void> completion = new CompletableFuture<>();
      pending.add(completion);
      if (!deferWrites) {
        sink.writeBytes(copy);
        completion.complete(null);
      } else {
        completion.thenRun(() -> sink.writeBytes(copy));
      }
      return completion;
    }

    @Override
    public CompletionStage<Void> closeAsync() {
      closeCalls++;
      return CompletableFuture.completedFuture(null);
    }

    private byte[] bytes() { return sink.toByteArray(); }
    private long bytesWritten() {
      long total = 0;
      for (byte[] bytes : submitted) {
        total += bytes.length;
      }
      return total;
    }
  }
}

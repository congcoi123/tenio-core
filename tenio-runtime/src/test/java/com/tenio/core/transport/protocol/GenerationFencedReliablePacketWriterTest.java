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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Exercises generation fenced reliable packet writer behavior through {@code
 * rejectsWritesAfterConnectionReplacement}, {@code allowsAlreadyAcceptedWriteToCompleteAfterReplacement}.
 */
class GenerationFencedReliablePacketWriterTest {

    /**
     * Creates a test instance for JUnit.
     */
    GenerationFencedReliablePacketWriterTest() {
    }

  /**
   * Tests rejects writes after connection replacement.
   */
  @Test
  void rejectsWritesAfterConnectionReplacement() {
    AtomicInteger generation = new AtomicInteger(4);
    AtomicInteger submissions = new AtomicInteger();
    ReliablePacketWriter delegate = buffer -> {
      submissions.incrementAndGet();
      return CompletableFuture.completedFuture(null);
    };
    var writer = new GenerationFencedReliablePacketWriter(delegate, generation::get, 4);

    writer.write(ByteBuffer.wrap(new byte[] {1})).toCompletableFuture().join();
    generation.incrementAndGet();
    CompletionStage<Void> staleWrite = writer.write(ByteBuffer.wrap(new byte[] {2}));

    assertTrue(staleWrite.toCompletableFuture().isCompletedExceptionally());
    assertEquals(1, submissions.get());
  }

  /**
   * Tests allows already accepted write to complete after replacement.
   */
  @Test
  void allowsAlreadyAcceptedWriteToCompleteAfterReplacement() {
    AtomicInteger generation = new AtomicInteger(8);
    CompletableFuture<Void> pending = new CompletableFuture<>();
    ReliablePacketWriter delegate = buffer -> pending;
    var writer = new GenerationFencedReliablePacketWriter(delegate, generation::get, 8);

    CompletionStage<Void> accepted = writer.write(ByteBuffer.wrap(new byte[] {3}));
    generation.incrementAndGet();
    pending.complete(null);

    accepted.toCompletableFuture().join();
  }
}

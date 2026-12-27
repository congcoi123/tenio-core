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

package com.tenio.core.transport.staging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.protocol.ReliablePacketWriter;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

/**
 * Exercises staged player directory behavior through {@code initialInputIsAllowedButPlayerWriterRequiresApproval},
 * {@code replacementFencesWritesAndLateRetirementWithoutChangingIncarnation}, {@code
 * admittedWriteCanFinishOnlyOnItsOriginalConnection} and related scenarios.
 */
class StagedPlayerDirectoryTest {

    /**
     * Creates a test instance for JUnit.
     */
    StagedPlayerDirectoryTest() {
    }

  /**
   * Tests initial input is allowed but player writer requires approval.
   */
  @Test
  void initialInputIsAllowedButPlayerWriterRequiresApproval() {
    var directory = new StagedPlayerDirectory();
    var writes = new ArrayList<Integer>();
    var player = directory.attach(new ConnectionId("first"), recording(writes));
    assertTrue(player.acceptsInput());
    assertInstanceOf(IllegalStateException.class, rejected(player, 1));
    assertTrue(writes.isEmpty());
    var owner = player.associate(" approved ");
    assertEquals(owner, player.associate("approved"));
    assertTrue(player.acceptsInput());
    player.write(one(2)).toCompletableFuture().join();
    assertEquals(List.of(2), writes);
    assertThrows(IllegalStateException.class, () -> player.associate("other"));
    assertThrows(IllegalArgumentException.class, () -> directory.owner(" "));
  }

  /**
   * Tests replacement fences writes and late retirement without changing connection.
   */
  @Test
  void replacementFencesWritesAndLateRetirementWithoutChangingConnection() {
    var directory = new StagedPlayerDirectory();
    var firstWrites = new ArrayList<Integer>();
    var nextWrites = new ArrayList<Integer>();
    var first = directory.attach(new ConnectionId("first"), recording(firstWrites));
    var old = first.associate("approved");
    first.write(one(1)).toCompletableFuture().join();
    var next = directory.attach(new ConnectionId("next"), recording(nextWrites));
    var owner = next.associate("approved");

    assertEquals(old.incarnationId(), owner.incarnationId());
    assertTrue(owner.generation() > old.generation());
    assertFalse(first.acceptsInput());
    assertInstanceOf(IllegalStateException.class, rejected(first, 9));
    assertThrows(IllegalStateException.class, () -> first.associate("approved"));
    assertTrue(first.retire());
    assertFalse(first.retire());
    assertEquals(owner, directory.owner("approved").orElseThrow());

    next.write(one(2)).toCompletableFuture().join();
    assertEquals(List.of(1), firstWrites);
    assertEquals(List.of(2), nextWrites);
    assertFalse(directory.forget("approved"));
    assertTrue(next.retire());
    assertTrue(directory.owner("approved").isEmpty());
    assertTrue(directory.forget("approved"));
    assertEquals(0, directory.attachmentCount());
  }

  /**
   * Tests admitted write can finish only on its original connection.
   */
  @Test
  void admittedWriteCanFinishOnlyOnItsOriginalConnection() {
    var directory = new StagedPlayerDirectory();
    var pending = new CompletableFuture<Void>();
    var old = directory.attach(new ConnectionId("old"), ignored -> pending);
    var newWrites = new ArrayList<Integer>();
    old.associate("approved");
    var accepted = old.write(one(1));
    var replacement = directory.attach(new ConnectionId("replacement"), recording(newWrites));
    replacement.associate("approved");
    old.retire();

    pending.complete(null);
    accepted.toCompletableFuture().join();
    assertTrue(newWrites.isEmpty());
    replacement.write(one(2)).toCompletableFuture().join();
    assertEquals(List.of(2), newWrites);
  }

  /**
   * Tests duplicate physical id is rejected until exact attachment retires.
   */
  @Test
  void duplicatePhysicalIdIsRejectedUntilExactAttachmentRetires() {
    var directory = new StagedPlayerDirectory();
    var id = new ConnectionId("physical");
    var first = directory.attach(id, recording(new ArrayList<>()));
    assertThrows(IllegalStateException.class,
        () -> directory.attach(id, recording(new ArrayList<>())));
    first.retire();
    var next = directory.attach(id, recording(new ArrayList<>()));
    assertFalse(first.retire());
    assertEquals(1, directory.attachmentCount());
    assertEquals(id, next.connectionId());
  }

  private static Throwable rejected(ReliablePacketWriter writer, int value) {
    return assertThrows(CompletionException.class,
        () -> writer.write(one(value)).toCompletableFuture().join()).getCause();
  }

  private static ByteBuffer one(int value) {
    return ByteBuffer.wrap(new byte[] {(byte) value});
  }

  private static ReliablePacketWriter recording(List<Integer> writes) {
    return buffer -> {
      writes.add(Byte.toUnsignedInt(buffer.get()));
      return CompletableFuture.completedStage(null);
    };
  }
}

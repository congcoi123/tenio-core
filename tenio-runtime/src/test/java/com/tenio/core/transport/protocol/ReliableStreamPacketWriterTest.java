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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.transport.channel.ReliableStream;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/**
 * Exercises reliable stream packet writer behavior through {@code
 * delegatesReadOnlyViewAndPreservesCallerBufferState}.
 */
class ReliableStreamPacketWriterTest {

    /**
     * Creates a test instance for JUnit.
     */
    ReliableStreamPacketWriterTest() {
    }

  /**
   * Tests delegates read only view and preserves caller buffer state.
   */
  @Test
  void delegatesReadOnlyViewAndPreservesCallerBufferState() {
    ReliableStream stream = mock(ReliableStream.class);
    CompletableFuture<Void> completion = new CompletableFuture<>();
    when(stream.write(ArgumentMatchers.any())).thenReturn(completion);
    ReliableStreamPacketWriter writer = new ReliableStreamPacketWriter(stream);
    ByteBuffer source = ByteBuffer.wrap(new byte[] {10, 20, 30, 40});
    source.position(1);
    source.limit(3);

    var result = writer.write(source);

    assertEquals(1, source.position());
    assertEquals(3, source.limit());
    assertNotNull(result);
    assertEquals(completion, result);
    verify(stream).write(ArgumentMatchers.argThat(buffer ->
        buffer.isReadOnly() && buffer.position() == 1 && buffer.limit() == 3));
  }
}

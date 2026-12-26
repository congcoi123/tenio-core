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

package com.tenio.core.transport.channel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/**
 * Exercises selector reliable stream registry behavior through {@code
 * dispatchesWritableEventOnlyToExactRegisteredKey}, {@code rejectsDuplicateRegistrationAndDifferentChannel}.
 */
class SelectorReliableStreamRegistryTest {

    /**
     * Creates a test instance for JUnit.
     */
    SelectorReliableStreamRegistryTest() {
    }

  /**
   * Tests dispatches writable event only to exact registered key.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void dispatchesWritableEventOnlyToExactRegisteredKey() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);
    when(key.isWritable()).thenReturn(true);
    when(key.interestOps()).thenReturn(SelectionKey.OP_READ | SelectionKey.OP_WRITE);
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class))).thenAnswer(invocation -> {
      var buffer = (ByteBuffer) invocation.getArgument(0);
      int count = buffer.remaining();
      buffer.position(buffer.limit());
      return count;
    });
    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(31), channel, key, selector);
    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();
    registry.register(key, stream);

    assertTrue(registry.dispatchWritable(key));
    assertEquals(1, registry.size());
    assertTrue(registry.unregister(key, stream));
    assertFalse(registry.dispatchWritable(key));
    assertEquals(0, registry.size());
  }

  /**
   * Tests rejects duplicate registration and different channel.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void rejectsDuplicateRegistrationAndDifferentChannel() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SocketChannel other = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    SelectionKey otherKey = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(otherKey.channel()).thenReturn(other);
    when(key.isValid()).thenReturn(true);
    when(otherKey.isValid()).thenReturn(true);
    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(32), channel, key, selector);
    SelectorReliableStreamRegistry registry = new SelectorReliableStreamRegistry();

    registry.register(key, stream);
    assertThrows(IllegalStateException.class, () -> registry.register(key, stream));
    assertThrows(IllegalArgumentException.class, () -> registry.register(otherKey, stream));
  }
}

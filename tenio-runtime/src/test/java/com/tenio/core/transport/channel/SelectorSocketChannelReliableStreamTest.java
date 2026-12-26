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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

/**
 * Exercises selector socket channel reliable stream behavior through {@code
 * retainsPartialWriteAndCompletesOnlyAfterWritableCallback}, {@code
 * closeWaitsForAcceptedWritesAndRejectsLaterWrites}, {@code
 * closeRequestedAfterWriteFailureCompletesWithTheOriginalCause} and related scenarios.
 */
class SelectorSocketChannelReliableStreamTest {

    /**
     * Creates a test instance for JUnit.
     */
    SelectorSocketChannelReliableStreamTest() {
    }

  /**
   * Tests retains partial write and completes only after writable callback.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void retainsPartialWriteAndCompletesOnlyAfterWritableCallback() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);
    when(key.interestOps()).thenReturn(SelectionKey.OP_READ);
    List<Byte> written = new ArrayList<>();
    int[] calls = {0};
    doAnswer(invocation -> {
      ByteBuffer data = invocation.getArgument(0);
      int count = calls[0]++ == 0 ? Math.min(2, data.remaining()) : data.remaining();
      for (int i = 0; i < count; i++) {
        written.add(data.get());
      }
      return count;
    }).when(channel).write(ArgumentMatchers.any(ByteBuffer.class));

    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(7), channel, key, selector);
    ByteBuffer source = ByteBuffer.wrap(new byte[] {1, 2, 3, 4});
    source.position(1);
    CompletionStage<Void> result = stream.write(source);

    assertFalse(result.toCompletableFuture().isDone());
    assertEquals(1, source.position());
    stream.onWritable();
    result.toCompletableFuture().join();
    assertArrayEquals(new byte[] {2, 3, 4}, toArray(written));
  }

  /**
   * Tests close waits for accepted writes and rejects later writes.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void closeWaitsForAcceptedWritesAndRejectsLaterWrites() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);
    when(key.interestOps()).thenReturn(SelectionKey.OP_READ);
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class))).thenReturn(0);

    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(8), channel, key, selector);
    CompletionStage<Void> write = stream.write(ByteBuffer.wrap(new byte[] {9}));
    CompletionStage<Void> close = stream.closeAsync();

    assertFalse(close.toCompletableFuture().isDone());
    assertTrue(stream.write(ByteBuffer.wrap(new byte[] {10})).toCompletableFuture()
        .isCompletedExceptionally());
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class))).thenAnswer(invocation -> {
      ByteBuffer data = invocation.getArgument(0);
      int remaining = data.remaining();
      data.position(data.limit());
      return remaining;
    });
    stream.onWritable();

    write.toCompletableFuture().join();
    close.toCompletableFuture().join();
    assertFalse(channel.isOpen());
  }

  /**
   * Tests close requested after write failure completes with the original cause.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void closeRequestedAfterWriteFailureCompletesWithTheOriginalCause() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    IOException failure = new IOException("synthetic write failure");
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class))).thenThrow(failure);
    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(9), channel, key, selector);

    assertFailedWith(failure, stream.write(ByteBuffer.wrap(new byte[] {11})));
    CompletionStage<Void> close = stream.closeAsync();

    assertFailedWith(failure, close);
    assertSame(close, stream.closeAsync());
    verify(channel).close();

    StreamListener lateListener = mock(StreamListener.class);
    stream.setListener(lateListener);
    verify(lateListener).onClosed(failure);
  }

  /**
   * Tests failure is visible before pending write callbacks reenter the stream.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void failureIsVisibleBeforePendingWriteCallbacksReenterTheStream() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);
    when(key.interestOps()).thenReturn(SelectionKey.OP_READ | SelectionKey.OP_WRITE);
    IOException failure = new IOException("synthetic write failure");
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class)))
        .thenReturn(0, 0).thenThrow(failure).thenAnswer(invocation -> {
          ByteBuffer buffer = invocation.getArgument(0);
          int remaining = buffer.remaining();
          buffer.position(buffer.limit());
          return remaining;
        });
    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(10), channel, key, selector);
    CompletionStage<Void> first = stream.write(ByteBuffer.wrap(new byte[] {1}));
    CompletionStage<Void> second = stream.write(ByteBuffer.wrap(new byte[] {2}));
    AtomicReference<CompletionStage<Void>> reentrantClose = new AtomicReference<>();
    AtomicReference<CompletionStage<Void>> reentrantWrite = new AtomicReference<>();
    first.whenComplete((value, error) -> {
      stream.onWritable();
      reentrantWrite.set(stream.write(ByteBuffer.wrap(new byte[] {3})));
      reentrantClose.set(stream.closeAsync());
    });

    stream.onWritable();

    assertFailedWith(failure, first);
    assertFailedWith(failure, second);
    assertFailedWith(failure, reentrantClose.get());
    assertTrue(reentrantWrite.get().toCompletableFuture().isCompletedExceptionally());
    verify(channel).close();
  }

  /**
   * Tests listener registered from close completion is not notified twice.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void listenerRegisteredFromCloseCompletionIsNotNotifiedTwice() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    when(key.isValid()).thenReturn(true);
    when(key.interestOps()).thenReturn(SelectionKey.OP_READ | SelectionKey.OP_WRITE);
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class))).thenReturn(0)
        .thenAnswer(invocation -> {
          ByteBuffer buffer = invocation.getArgument(0);
          int remaining = buffer.remaining();
          buffer.position(buffer.limit());
          return remaining;
        });
    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(11), channel, key, selector);
    StreamListener original = mock(StreamListener.class);
    StreamListener late = mock(StreamListener.class);
    stream.setListener(original);
    stream.write(ByteBuffer.wrap(new byte[] {1}));
    CompletionStage<Void> close = stream.closeAsync();
    close.thenRun(() -> stream.setListener(late));

    stream.onWritable();

    close.toCompletableFuture().get(2, TimeUnit.SECONDS);
    verify(original).onClosed(null);
    verify(late).onClosed(null);
  }

  /**
   * Tests reports write failure even when socket close also fails.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void reportsWriteFailureEvenWhenSocketCloseAlsoFails() throws Exception {
    SocketChannel channel = mock(SocketChannel.class);
    SelectionKey key = mock(SelectionKey.class);
    Selector selector = mock(Selector.class);
    when(key.channel()).thenReturn(channel);
    IOException writeFailure = new IOException("synthetic write failure");
    IOException closeFailure = new IOException("synthetic close failure");
    when(channel.write(ArgumentMatchers.any(ByteBuffer.class))).thenThrow(writeFailure);
    doThrow(closeFailure).when(channel).close();
    SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
        new StreamId(12), channel, key, selector);

    assertFailedWith(writeFailure, stream.write(ByteBuffer.wrap(new byte[] {1})));
    assertFailedWith(writeFailure, stream.closeAsync());
    assertArrayEquals(new Throwable[] {closeFailure}, writeFailure.getSuppressed());
  }

  /**
   * Tests real selector stream delivers bytes before close and preserves read interest.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void realSelectorStreamDeliversBytesBeforeCloseAndPreservesReadInterest() throws Exception {
    try (ServerSocketChannel listener = ServerSocketChannel.open();
         Selector selector = Selector.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      try (SocketChannel sender = SocketChannel.open(listener.getLocalAddress());
           SocketChannel receiver = listener.accept()) {
        sender.configureBlocking(false);
        receiver.socket().setSoTimeout(2000);
        SelectionKey key = sender.register(selector, SelectionKey.OP_READ);
        SelectorSocketChannelReliableStream stream = new SelectorSocketChannelReliableStream(
            new StreamId(13), sender, key, selector);
        byte[] expected = {2, 4, 6, 8};
        var written = stream.write(ByteBuffer.wrap(expected)).toCompletableFuture();
        if (!written.isDone()) {
          assertTrue(selector.select(2000) > 0);
          stream.onWritable();
        }
        written.get(2, TimeUnit.SECONDS);
        assertEquals(SelectionKey.OP_READ, key.interestOps());
        stream.closeAsync().toCompletableFuture().get(2, TimeUnit.SECONDS);
        var input = receiver.socket().getInputStream();
        assertArrayEquals(expected, input.readNBytes(expected.length));
        assertEquals(-1, input.read());
      }
    }
  }

  private static void assertFailedWith(Throwable cause, CompletionStage<Void> stage) {
    var future = stage.toCompletableFuture();
    assertTrue(future.isDone(), "failure must not leave the caller waiting");
    assertSame(cause, assertThrows(CompletionException.class, future::join).getCause());
  }

  private static byte[] toArray(List<Byte> values) {
    byte[] result = new byte[values.size()];
    for (int index = 0; index < values.size(); index++) {
      result[index] = values.get(index);
    }
    return result;
  }
}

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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.SelectorSocketChannelReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Exercises both writer abstractions against real loopback TCP sockets. */
class TcpWriterLoopbackParityTest {

    /**
     * Creates a test instance for JUnit.
     */
    TcpWriterLoopbackParityTest() {
    }

  /**
   * Tests legacy partial write loop and spi writer emit identical bytes over loopback tcp.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void legacyPartialWriteLoopAndSpiWriterEmitIdenticalBytesOverLoopbackTcp() throws Exception {
    byte[] first = packet(0, 1, 2, 3, 4, 5, 6, 7, 8);
    byte[] second = packet(9, 10, 11, 12, 13, 14);
    byte[] expected = concat(first, second);

    byte[] legacyReceived;
    try (SocketPair pair = SocketPair.open()) {
      legacyPartialWrite(pair.client, first, 3);
      legacyPartialWrite(pair.client, second, 2);
      pair.client.shutdownOutput();
      legacyReceived = readAll(pair.server);
    }

    byte[] spiReceived;
    try (SocketPair pair = SocketPair.open()) {
      OrderedReliablePacketWriter writer = new OrderedReliablePacketWriter(
          new SocketChannelReliableStream(pair.client, 2));
      writer.write(ByteBuffer.wrap(first)).toCompletableFuture().join();
      writer.write(ByteBuffer.wrap(second)).toCompletableFuture().join();
      writer.closeAsync().toCompletableFuture().join();
      spiReceived = readAll(pair.server);
    }

    assertArrayEquals(expected, legacyReceived);
    assertArrayEquals(legacyReceived, spiReceived);
    assertEquals(expected.length, spiReceived.length);
  }

  /**
   * Tests ordered writer over real selector stream delivers both packets before eof.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void orderedWriterOverRealSelectorStreamDeliversBothPacketsBeforeEof() throws Exception {
    byte[] first = packet(1, 3, 5);
    byte[] second = packet(2, 4, 6);
    byte[] expected = concat(first, second);

    try (SocketPair pair = SocketPair.open(); Selector selector = Selector.open()) {
      pair.client.configureBlocking(false);
      pair.server.socket().setSoTimeout(2000);
      var key = pair.client.register(selector, SelectionKey.OP_READ);
      var stream = new SelectorSocketChannelReliableStream(new StreamId(2), pair.client,
          key, selector);
      var writer = new OrderedReliablePacketWriter(stream);
      var firstResult = writer.write(ByteBuffer.wrap(first)).toCompletableFuture();
      var secondResult = writer.write(ByteBuffer.wrap(second)).toCompletableFuture();
      var close = writer.closeAsync().toCompletableFuture();

      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      while (!close.isDone() && System.nanoTime() < deadline) {
        if (selector.select(50) > 0) {
          boolean writable = selector.selectedKeys().stream()
              .anyMatch(selected -> selected.isValid() && selected.isWritable());
          selector.selectedKeys().clear();
          if (writable) {
            stream.onWritable();
          }
        }
      }
      assertTrue(close.isDone(), "writer did not finish within the selector deadline");
      close.get(1, TimeUnit.SECONDS);
      firstResult.get(1, TimeUnit.SECONDS);
      secondResult.get(1, TimeUnit.SECONDS);

      var input = pair.server.socket().getInputStream();
      assertArrayEquals(expected, input.readNBytes(expected.length));
      assertEquals(-1, input.read());
    }
  }

  private static void legacyPartialWrite(SocketChannel channel, byte[] bytes, int maxChunk)
      throws Exception {
    ByteBuffer remaining = ByteBuffer.wrap(bytes);
    while (remaining.hasRemaining()) {
      int oldLimit = remaining.limit();
      remaining.limit(Math.min(oldLimit, remaining.position() + maxChunk));
      while (remaining.hasRemaining()) {
        channel.write(remaining);
      }
      remaining.limit(oldLimit);
    }
  }

  private static byte[] readAll(SocketChannel channel) throws Exception {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    ByteBuffer buffer = ByteBuffer.allocate(64);
    while (channel.read(buffer) >= 0) {
      if (buffer.position() == 0) {
        continue;
      }
      buffer.flip();
      byte[] chunk = new byte[buffer.remaining()];
      buffer.get(chunk);
      output.writeBytes(chunk);
      buffer.clear();
    }
    return output.toByteArray();
  }

  private static byte[] packet(int... values) {
    byte[] result = new byte[values.length];
    for (int i = 0; i < values.length; i++) {
      result[i] = (byte) values[i];
    }
    return result;
  }

  private static byte[] concat(byte[] left, byte[] right) {
    byte[] result = new byte[left.length + right.length];
    System.arraycopy(left, 0, result, 0, left.length);
    System.arraycopy(right, 0, result, left.length, right.length);
    return result;
  }

  /**
   * Test socket pair used by {@code TcpWriterLoopbackParityTest}, with {@code open}, {@code close} operations.
   */
  private static final class SocketPair implements AutoCloseable {
    private final SocketChannel client;
    private final SocketChannel server;

    private SocketPair(SocketChannel client, SocketChannel server) {
      this.client = client;
      this.server = server;
    }

    private static SocketPair open() throws Exception {
      try (ServerSocketChannel listener = ServerSocketChannel.open()) {
        listener.bind(new InetSocketAddress("127.0.0.1", 0));
        SocketChannel client = SocketChannel.open(listener.getLocalAddress());
        SocketChannel server = listener.accept();
        client.configureBlocking(true);
        server.configureBlocking(true);
        return new SocketPair(client, server);
      }
    }

    @Override
    public void close() throws Exception {
      client.close();
      server.close();
    }
  }

  /** Minimal SPI adapter backed by an actual TCP socket; chunks writes to force partial progress. */
  private static final class SocketChannelReliableStream implements ReliableStream {
    private final SocketChannel channel;
    private final int maxChunk;

    private SocketChannelReliableStream(SocketChannel channel, int maxChunk) {
      this.channel = channel;
      this.maxChunk = maxChunk;
    }

    @Override public StreamId id() { return new StreamId(1); }
    @Override public void setListener(StreamListener listener) { }

    @Override
    public CompletionStage<Void> write(ByteBuffer data) {
      try {
        ByteBuffer view = data.asReadOnlyBuffer();
        while (view.hasRemaining()) {
          int oldLimit = view.limit();
          view.limit(Math.min(oldLimit, view.position() + maxChunk));
          while (view.hasRemaining()) {
            channel.write(view);
          }
          view.limit(oldLimit);
        }
        return CompletableFuture.completedFuture(null);
      } catch (Exception failure) {
        return CompletableFuture.failedFuture(failure);
      }
    }

    @Override
    public CompletionStage<Void> closeAsync() {
      try {
        channel.shutdownOutput();
        return CompletableFuture.completedFuture(null);
      } catch (Exception failure) {
        return CompletableFuture.failedFuture(failure);
      }
    }
  }
}

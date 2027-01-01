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

package com.tenio.core.transport.netty;

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.channel.StreamManager;
import com.tenio.core.transport.channel.MessageListener;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Transport-neutral view over one established Netty WebSocket channel.
 *
 * @since 2.0.0
 */
public final class NettyWebSocketTransportConnection implements TransportConnection {
  private static final TransportCapabilities CAPABILITIES =
      new TransportCapabilities(false, false, false, false, false, false, false, 0, 0, 0);
  private final Channel channel;
  private final ConnectionId id;
  private final WebSocketMessages messages;

  /**
   * Wraps an established WebSocket channel.
   *
   * @param channel established Netty channel
   */
  public NettyWebSocketTransportConnection(Channel channel) {
    this.channel = Objects.requireNonNull(channel, "channel");
    this.id = new ConnectionId(channel.id().asLongText());
    this.messages = new WebSocketMessages(channel);
  }
  @Override public ConnectionId id() { return id; }
  @Override public TransportCapabilities capabilities() { return CAPABILITIES; }
  @Override public Optional<StreamManager> streams() { return Optional.empty(); }
  @Override public Optional<DatagramChannel> datagrams() { return Optional.empty(); }
  @Override public Optional<ReliableMessageChannel> messages() { return Optional.of(messages); }
  @Override public Optional<SocketAddress> remoteAddress() {
    return Optional.ofNullable(channel.remoteAddress());
  }
  @Override public CompletionStage<Void> closeAsync() { return complete(channel.close()); }

  /**
   * Delivers one complete inbound binary WebSocket message to this adapter.
   *
   * @param message complete binary payload
   */
  public void receive(ByteBuffer message) { messages.receive(message); }
  /**
   * Signals closure from the owning Netty pipeline.
   *
   * @param cause closure cause, or null for normal closure
   */
  public void closed(Throwable cause) { messages.closed(cause); }

  private static CompletionStage<Void> complete(ChannelFuture future) {
    var result = new CompletableFuture<Void>();
    future.addListener(done -> {
      if (done.isSuccess()) {
        result.complete(null);
      } else {
        result.completeExceptionally(done.cause());
      }
    });
    return result;
  }

  /**
   * Adapts message delivery and close notifications to the Netty WebSocket channel.
   */
  private static final class WebSocketMessages implements ReliableMessageChannel {
    private final Channel channel;
    private final AtomicReference<MessageListener> listener;
    private WebSocketMessages(Channel channel) {
      this.listener = new AtomicReference<>(); this.channel = channel; }
    @Override public void setListener(MessageListener next) {
      listener.set(Objects.requireNonNull(next, "listener"));
    }
    @Override public boolean isWritable() {
      return channel.isActive() && channel.isWritable();
    }
    @Override public CompletionStage<Void> send(ByteBuffer message) {
      Objects.requireNonNull(message, "message");
      return complete(channel.writeAndFlush(
          new BinaryWebSocketFrame(Unpooled.copiedBuffer(message.asReadOnlyBuffer()))));
    }
    @Override public CompletionStage<Void> closeAsync() { return complete(channel.close()); }
    private void receive(ByteBuffer message) {
      MessageListener current = listener.get();
      if (current != null) {
        current.onMessage(message.asReadOnlyBuffer());
      }
    }
    private void closed(Throwable cause) {
      MessageListener current = listener.get();
      if (current != null) {
        current.onClosed(cause);
      }
    }
  }
}

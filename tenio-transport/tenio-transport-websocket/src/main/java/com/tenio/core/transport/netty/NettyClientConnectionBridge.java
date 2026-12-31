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

import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.ProviderClientConnection;
import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import java.util.Objects;
import java.util.Optional;

/**
 * Attaches the transport-independent connection facade to a live Netty channel.
 *
 * @since 2.0.0
 */
public final class NettyClientConnectionBridge {
  private static final AttributeKey<ClientConnection> CONNECTION =
      AttributeKey.valueOf(NettyClientConnectionBridge.class, "clientConnection");
  /**
   * Identifier used to select the Netty WebSocket provider.
   */
  private static final String PROVIDER_ID = "netty-websocket";

  /** Creates a bridge with no channel-specific state of its own. */
  public NettyClientConnectionBridge() {
  }

  /**
   * Returns the existing facade or atomically installs one for this channel.
   *
   * @param channel established Netty channel
   * @return the installed physical connection facade
   */
  public ClientConnection attach(Channel channel) {
    Objects.requireNonNull(channel, "channel");
    ClientConnection existing = channel.attr(CONNECTION).get();
    if (existing != null) {
      return existing;
    }

    ClientConnection created = new ProviderClientConnection(
        PROVIDER_ID, new NettyWebSocketTransportConnection(channel));
    ClientConnection raced = channel.attr(CONNECTION).setIfAbsent(created);
    if (raced != null) {
      return raced;
    }
    return created;
  }

  /**
   * Looks up the facade currently installed for the channel.
   *
   * @param channel Netty channel
   * @return the facade if attached
   */
  public Optional<ClientConnection> find(Channel channel) {
    Objects.requireNonNull(channel, "channel");
    return Optional.ofNullable(channel.attr(CONNECTION).get());
  }

  /**
   * Marks the adapter's message channel closed and closes the facade.
   *
   * @param channel inactive Netty channel
   * @param cause closure cause, or null for normal closure
   */
  public void channelInactive(Channel channel, Throwable cause) {
    Objects.requireNonNull(channel, "channel");
    ClientConnection connection = channel.attr(CONNECTION).getAndSet(null);
    if (connection == null) {
      return;
    }
    if (connection.transportConnection() instanceof NettyWebSocketTransportConnection netty) {
      netty.closed(cause);
    }
    connection.closeAsync();
  }
}

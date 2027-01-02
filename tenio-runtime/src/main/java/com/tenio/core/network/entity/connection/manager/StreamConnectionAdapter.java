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

package com.tenio.core.network.entity.connection.manager;

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.StreamManager;
import com.tenio.core.transport.staging.StreamPacketEndpoint.ApplicationConnection;
import java.net.SocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** Describes the exact managed stream route without exposing its physical I/O. */
record StreamConnectionAdapter(ApplicationConnection route, SocketAddress peer)
    implements TransportConnection {
  /** Immutable capabilities of the managed stream route. */
  private static final TransportCapabilities CAPABILITIES = TransportCapabilities.reliableOrdered(false);

  @Override
  public ConnectionId id() {
    return route.id();
  }

  @Override
  public TransportCapabilities capabilities() {
    return CAPABILITIES;
  }

  @Override
  public Optional<StreamManager> streams() {
    return Optional.empty();
  }

  @Override
  public Optional<DatagramChannel> datagrams() {
    return Optional.empty();
  }

  @Override
  public Optional<SocketAddress> remoteAddress() {
    return Optional.of(peer);
  }

  @Override
  public CompletionStage<Void> closeAsync() {
    return route.closeAsync();
  }
}

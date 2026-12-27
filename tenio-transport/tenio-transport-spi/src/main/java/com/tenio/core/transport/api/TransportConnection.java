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

package com.tenio.core.transport.api;

import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.channel.StreamManager;
import java.net.SocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * One physical connection. It is deliberately separate from a TenIO player
 * connection and contains no transport-library-specific objects.
 *
 * @since 2.0.0
 */
public interface TransportConnection {

    /**
     * Reports stable identifier for this physical connection.
     *
     * @return stable identifier for this physical connection
     */
    ConnectionId id();

    /**
     * Reports actual capabilities negotiated or available for this connection.
     *
     * @return actual capabilities negotiated or available for this connection
     */
    TransportCapabilities capabilities();

    /**
     * Reports stream manager when this connection supports reliable streams.
     *
     * @return stream manager when this connection supports reliable streams
     */
    Optional<StreamManager> streams();

    /**
     * Reports datagram channel when this connection supports datagrams.
     *
     * @return datagram channel when this connection supports datagrams
     */
    Optional<DatagramChannel> datagrams();

    /**
     * Reports reliable message channel when the transport preserves message.
     *
     * @return reliable message channel when the transport preserves message
     * boundaries (for example WebSocket); empty for byte-stream transports
     */
    default Optional<ReliableMessageChannel> messages() {
        return Optional.empty();
    }

    /**
     * Reports remote network endpoint when available.
     *
     * @return remote network endpoint when available
     */
    Optional<SocketAddress> remoteAddress();

    /**
     * Closes this physical connection and releases connection-owned resources.
     * Completion is local close completion, not acknowledgement by the peer.
     *
     * @return stage completed when local close has finished
     */
    CompletionStage<Void> closeAsync();
}

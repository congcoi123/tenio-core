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

package com.tenio.core.transport.nio;

import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.Objects;

/**
 * Adapts a provider-owned native datagram socket to a shared return route.
 *
 * @since 2.0.0
 */
public final class NioDatagramSender implements DatagramSender {
    private final DatagramChannel channel;

    /**
     * Wraps the bound socket without taking ownership.
     * @param channel native channel
     */
    public NioDatagramSender(DatagramChannel channel) {
        this.channel = Objects.requireNonNull(channel, "channel");
    }

    @Override
    public boolean isAvailable() {
        try {
            return channel.isOpen() && !channel.isBlocking() && channel.getLocalAddress() != null;
        } catch (IOException closed) {
            return false;
        }
    }

    @Override
    public int send(ByteBuffer payload, SocketAddress peer) throws IOException {
        if (!isAvailable() || payload.remaining() < 1
                || payload.remaining() > LocalDatagramDelivery.MAX_PAYLOAD_BYTES || peer == null) {
            return 0;
        }
        return channel.send(payload.asReadOnlyBuffer(), peer);
    }
}

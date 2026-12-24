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
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/

package com.tenio.core.transport.protocol;

import com.tenio.core.transport.channel.ReliableStream;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

/**
 * Adapts the transport SPI reliable stream to the protocol packet-writer contract.
 *
 * @since 2.0.0
 */
public final class ReliableStreamPacketWriter implements ReliablePacketWriter {

    private final ReliableStream reliableStream;

    /**
     * Creates a packet writer for the supplied ordered byte stream.
     *
     * @param reliableStream connection-owned reliable stream for packet writes
     */
    public ReliableStreamPacketWriter(ReliableStream reliableStream) {
        this.reliableStream = Objects.requireNonNull(reliableStream, "reliableStream");
    }

    @Override
    public CompletionStage<Void> write(ByteBuffer encodedPacket) {
        Objects.requireNonNull(encodedPacket, "encodedPacket");
        return reliableStream.write(encodedPacket.asReadOnlyBuffer());
    }
}

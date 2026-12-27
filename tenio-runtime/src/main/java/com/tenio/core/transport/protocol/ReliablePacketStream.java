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

import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamListener;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Composes encoded packet writes with a reliable byte stream. Inbound chunks
 * are copied for an external framer; a chunk is never treated as a packet.
 * This bridge owns the stream listener, not a game connection or physical server.
 *
 * @since 2.0.0
 */
public final class ReliablePacketStream implements ReliablePacketWriter {
    private final OrderedReliablePacketWriter writer;

    private ReliablePacketStream(OrderedReliablePacketWriter writer) {
        this.writer = writer;
    }

    /**
     * Attaches the protocol bridge to a stream not already bound to another consumer.
     *
     * @param stream reliable byte stream
     * @param inbound receives one copied byte chunk, still requiring protocol framing
     * @param terminated receives the stream close cause, or null for orderly termination
     * @return the encoded packet writer and stream close handle
     */
    public static ReliablePacketStream attach(ReliableStream stream, Consumer<byte[]> inbound,
                                          Consumer<Throwable> terminated) {
        return attach(stream, inbound, terminated, new OrderedReliablePacketWriter(stream));
    }

    static ReliablePacketStream attachBounded(ReliableStream stream, Consumer<byte[]> inbound,
            Consumer<Throwable> terminated, int maxWrites, int maxWriteBytes) {
        return attach(stream, inbound, terminated,
                new OrderedReliablePacketWriter(stream, maxWrites, maxWriteBytes));
    }

    private static ReliablePacketStream attach(ReliableStream stream, Consumer<byte[]> inbound,
            Consumer<Throwable> terminated, OrderedReliablePacketWriter writer) {
        Objects.requireNonNull(inbound, "inbound");
        Objects.requireNonNull(terminated, "terminated");
        ReliablePacketStream bridge = new ReliablePacketStream(writer);
        AtomicBoolean closed = new AtomicBoolean();
        stream.setListener(new StreamListener() {
            @Override
            public void onData(ByteBuffer data) {
                if (!closed.get() && data.hasRemaining()) {
                    byte[] bytes = new byte[data.remaining()];
                    data.asReadOnlyBuffer().get(bytes);
                    inbound.accept(bytes);
                }
            }

            @Override
            public void onClosed(Throwable cause) {
                if (closed.compareAndSet(false, true)) {
                    terminated.accept(cause);
                }
            }
        });
        return bridge;
    }

    @Override
    public CompletionStage<Void> write(ByteBuffer encodedPacket) {
        return writer.write(encodedPacket);
    }

    /**
     * Reports completion of accepted writes and local stream close.
     *
     * @return completion of accepted writes and local stream close
     */
    public CompletionStage<Void> closeAsync() {
        return writer.closeAsync();
    }
}

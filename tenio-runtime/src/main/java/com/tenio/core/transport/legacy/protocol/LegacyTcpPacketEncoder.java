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

package com.tenio.core.transport.legacy.protocol;

import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.outbound.packet.Packet;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.function.Function;

/**
 * Encodes a queued packet using TenIO's existing TCP wire format without mutating
 * the packet retained by the outbound queue. The legacy encoder owns the exact
 * header, encryption and compression ordering.
 *
 * @since 2.0.0
 */
public final class LegacyTcpPacketEncoder implements Function<Packet, ByteBuffer> {

  private final BinaryPacketEncoder encoder;

  /**
   * Creates the adapter around the existing runtime binary encoder.
   *
   * @param encoder packet encoder for the selected wire representation
   */
  public LegacyTcpPacketEncoder(BinaryPacketEncoder encoder) {
    this.encoder = Objects.requireNonNull(encoder, "encoder");
  }

  @Override
  public ByteBuffer apply(Packet queuedPacket) {
    Objects.requireNonNull(queuedPacket, "queuedPacket");
    Packet encodingCopy = Objects.requireNonNull(queuedPacket.deepCopy(), "packet deep copy");
    encodingCopy.hasLengthPrefixed(true);
    Packet encodedPacket = Objects.requireNonNull(encoder.encode(encodingCopy), "encoded packet");
    byte[] data = Objects.requireNonNull(encodedPacket.getData(), "encoded packet data");
    if (data.length == 0) {
      throw new IllegalArgumentException("Encoded TCP packet is empty");
    }
    return ByteBuffer.wrap(data).asReadOnlyBuffer();
  }
}

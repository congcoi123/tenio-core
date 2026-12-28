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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.codec.encoder.StreamPacketEncoder;
import com.tenio.core.network.entity.outbound.packet.Packet;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

/**
 * Exercises legacy stream packet encoder behavior through {@code usesLegacyEncoderOnCopyAndEnablesStreamLengthPrefix}.
 */
class StreamPacketEncoderTest {

    /**
     * Creates a test instance for JUnit.
     */
    StreamPacketEncoderTest() {
    }

  /**
   * Tests uses legacy encoder on copy and enables stream length prefix.
   */
  @Test
  void usesLegacyEncoderOnCopyAndEnablesStreamLengthPrefix() {
    Packet queued = mock(Packet.class);
    Packet copy = mock(Packet.class);
    Packet encoded = mock(Packet.class);
    BinaryPacketEncoder binaryEncoder = mock(BinaryPacketEncoder.class);
    byte[] wireBytes = new byte[] {0x11, 0x00, 0x02, 0x41, 0x42};
    when(queued.deepCopy()).thenReturn(copy);
    when(binaryEncoder.encode(copy)).thenReturn(encoded);
    when(encoded.getData()).thenReturn(wireBytes);

    ByteBuffer result = new StreamPacketEncoder(binaryEncoder).apply(queued);

    byte[] actual = new byte[result.remaining()];
    result.get(actual);
    assertArrayEquals(wireBytes, actual);
    assertTrue(result.isReadOnly());
    verify(copy).hasLengthPrefixed(true);
    verify(binaryEncoder).encode(copy);
  }
}

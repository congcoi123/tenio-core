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

package com.tenio.core.network.ingress.frame;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.packet.PacketHeader;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Exercises binary packet framer regression behavior through {@code
 * fragmentedBodyAndCoalescedNextFrameDecodeOnlyTheirOwnPayload}, {@code
 * unsignedNormalLengthWorksForWholeAndFragmentedHeaders}.
 */
class BinaryPacketFramerRegressionTest {

  /**
   * Creates a test instance for JUnit.
   */
  BinaryPacketFramerRegressionTest() {
  }
  /**
   * Fixture framing connection type used by {@code BinaryPacketFramerRegressionTest}.
   */
  private static final class FramingConnection extends ManagedConnection {
    FramingConnection() { createPacketSocketHandler(); }
  }

  /** Rejects invalid declared lengths before any body is passed to the decoder. */
  @Test
  void rejectsOutOfRangeLengthsAcrossHeaderSplits() {
    for (int length : new int[] {0, -1, 5}) {
      var header = new PacketHeader(true, false, true, false, DataType.ZERO);
      var bytes = ByteBuffer.allocate(1 + Integer.BYTES)
          .put(CodecUtility.encodeFirstHeaderByte(header)).putInt(length).array();
      for (int split = 0; split < bytes.length; split++) {
        var connection = new FramingConnection();
        var framer = new BinaryPacketFramer(4);
        var decoder = mock(BinaryPacketDecoder.class);
        framer.setBinaryPacketDecoder(decoder);
        framer.framing(connection, Arrays.copyOf(bytes, split));
        int offset = split;
        assertThrows(BinaryPacketFramer.InvalidFrameLength.class,
            () -> framer.framing(connection, Arrays.copyOfRange(bytes, offset, bytes.length)));
        verifyNoInteractions(decoder);
        assertNull(connection.getPendingPacket().getBuffer());
        assertNull(connection.getProcessedPacket().getData());
      }
    }
  }

  private byte[] frame(byte[] data) {
    var header = new PacketHeader(true, false, false, false, DataType.ZERO);
    return ByteBuffer.allocate(data.length + 3)
        .put(CodecUtility.encodeFirstHeaderByte(header)).putShort((short) data.length)
        .put(data).array();
  }

  /**
   * Tests fragmented body and coalesced next frame decode only their own payload.
   */
  @Test
  void fragmentedBodyAndCoalescedNextFrameDecodeOnlyTheirOwnPayload() {
    var connection = new FramingConnection();
    var framer = new BinaryPacketFramer(4);
    var decoder = mock(BinaryPacketDecoder.class);
    var decoded = new ArrayList<byte[]>();
    when(decoder.decodeWithSize(any(PacketHeader.class), any(byte[].class))).thenAnswer(call -> {
      decoded.add(call.getArgument(1));
      return new BinaryPacketDecoder.DecodedPacket(mock(DataCollection.class), ((byte[]) call.getArgument(1)).length);
    });
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult((it, message) -> { });
    byte[] first = frame(new byte[] {1, 2, 3, 4});
    byte[] next = frame(new byte[] {5, 6});
    framer.framing(connection, Arrays.copyOf(first, 5));
    assertTrue(decoded.isEmpty());
    byte[] rest = ByteBuffer.allocate(2 + next.length).put(first, 5, 2).put(next).array();
    framer.framing(connection, rest);
    assertEquals(2, decoded.size());
    assertNull(connection.getPendingPacket().getBuffer());
    assertNull(connection.getProcessedPacket().getData());
    assertArrayEquals(new byte[] {1, 2, 3, 4}, decoded.get(0));
    assertArrayEquals(new byte[] {5, 6}, decoded.get(1));
  }

  /**
   * Tests unsigned normal length works for whole and fragmented headers.
   */
  @Test
  void unsignedNormalLengthWorksForWholeAndFragmentedHeaders() {
    for (boolean fragmented : new boolean[] {false, true}) {
      var connection = new FramingConnection();
        var framer = new BinaryPacketFramer();
      var decoder = mock(BinaryPacketDecoder.class);
      var lengths = new ArrayList<Integer>();
      when(decoder.decodeWithSize(any(PacketHeader.class), any(byte[].class))).thenAnswer(call -> {
        lengths.add(((byte[]) call.getArgument(1)).length);
        return new BinaryPacketDecoder.DecodedPacket(mock(DataCollection.class), ((byte[]) call.getArgument(1)).length);
      });
      framer.setBinaryPacketDecoder(decoder);
      framer.setPacketFramingResult((it, message) -> { });
      byte[] data = frame(new byte[40000]);
      if (fragmented) {
        framer.framing(connection, Arrays.copyOf(data, 2));
        framer.framing(connection, Arrays.copyOfRange(data, 2, data.length));
      } else {
        framer.framing(connection, data);
      }
      assertEquals(List.of(40000), lengths);
    }
  }
}

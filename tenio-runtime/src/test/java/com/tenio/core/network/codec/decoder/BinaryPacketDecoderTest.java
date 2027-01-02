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

package com.tenio.core.network.codec.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataType;
import com.tenio.common.data.zero.utility.ZeroUtility;
import com.tenio.core.command.client.CommandDispatcher;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
import com.tenio.core.network.codec.packet.PacketHeader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.msgpack.core.MessageTypeException;

/**
 * Exercises binary packet decoder impl behavior through {@code testDecodeNullData}, {@code testDecodeInvalidData},
 * {@code testDecodeWithPacketHeaderAndNullBinariesReturnsNull} and related scenarios.
 */
@DisplayName("Unit Test Cases For BinaryPacketDecoder")
class BinaryPacketDecoderTest {

    /**
     * Creates a test instance for JUnit.
     */
    BinaryPacketDecoderTest() {
    }

  /** Maximum fixture wait for bounded concurrent work to complete. */
  private static final long LATCH_WAIT_SECONDS = 5;

  private BinaryPacketDecoder decoder;

  /**
   * Rejects oversized bounded output before the next transform and forwards the configured ceiling.
   *
   * @throws Exception if configuring the codec fixture fails
   */
  @Test
  void limitsEveryInboundTransformStage() throws Exception {
    byte[] input = {1, 2};
    var compressor = mock(BinaryPacketCompressor.Bounded.class);
    var encryptor = mock(BinaryPacketEncryptor.Bounded.class);
    when(compressor.uncompress(input, 3)).thenReturn(new byte[4]);
    decoder.setCompressor(compressor);
    decoder.setEncryptor(encryptor);
    decoder.configureDecodedLimit(3, true);

    var header = new PacketHeader(false, true, false, true, DataType.ZERO);
    assertThrows(IllegalArgumentException.class, () -> decoder.decode(header, input));
    verify(compressor).uncompress(input, 3);
    verifyNoInteractions(encryptor);
  }

  /** Refuses installed array-only plugins when bounded inbound output is mandatory. */
  @Test
  void strictModeRejectsLegacyTransform() {
    decoder.setCompressor(mock(BinaryPacketCompressor.class));
    assertThrows(IllegalArgumentException.class, () -> decoder.configureDecodedLimit(8, true));
  }

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    decoder = new BinaryPacketDecoder();
  }

  /**
   * Tests decode null data should throw an exception.
   */
  @Test
  @DisplayName("Decode null data should throw an exception")
  void testDecodeNullData() {
    assertThrows(NullPointerException.class, () -> decoder.decode(null));
  }

  /**
   * Tests decode invalid data should throw an exception.
   */
  @Test
  @DisplayName("Decode invalid data should throw an exception")
  void testDecodeInvalidData() {
    byte[] binaries = new byte[] {1, 2, 3};
    assertThrows(MessageTypeException.class, () -> decoder.decode(binaries));
  }

  /**
   * Tests decode(PacketHeader, null) returns null.
   */
  @Test
  @DisplayName("decode(PacketHeader, null) returns null")
  void testDecodeWithPacketHeaderAndNullBinariesReturnsNull() {
    PacketHeader header = new PacketHeader(true, false, false, false, DataType.ZERO);
    assertNull(decoder.decode(header, null));
  }

  /**
   * Tests decode(PacketHeader, empty array) returns null.
   */
  @Test
  @DisplayName("decode(PacketHeader, empty array) returns null")
  void testDecodeWithPacketHeaderAndEmptyBinariesReturnsNull() {
    PacketHeader header = new PacketHeader(true, false, false, false, DataType.ZERO);
    assertNull(decoder.decode(header, new byte[0]));
  }

  /**
   * Tests decode with compressed=true and no compressor throws IllegalStateException.
   */
  @Test
  @DisplayName("decode with compressed=true and no compressor throws IllegalStateException")
  void testDecodeCompressedWithoutCompressorThrows() {
    PacketHeader header = new PacketHeader(true, true, false, false, DataType.ZERO);
    assertThrows(IllegalStateException.class, () -> decoder.decode(header, new byte[]{1, 2, 3}));
  }

  /**
   * Tests decode with encrypted=true and no encryptor throws IllegalStateException.
   */
  @Test
  @DisplayName("decode with encrypted=true and no encryptor throws IllegalStateException")
  void testDecodeEncryptedWithoutEncryptorThrows() {
    PacketHeader header = new PacketHeader(true, false, false, true, DataType.ZERO);
    assertThrows(IllegalStateException.class, () -> decoder.decode(header, new byte[]{1, 2, 3}));
  }

  /**
   * Tests setCompressor stores the compressor for use in decode.
   */
  @Test
  @DisplayName("setCompressor stores the compressor for use in decode")
  void testSetCompressorIsUsedDuringDecode() {
    BinaryPacketCompressor compressor = mock(BinaryPacketCompressor.class);
    when(compressor.uncompress(new byte[]{1, 2, 3})).thenReturn(new byte[]{1, 2, 3});

    decoder.setCompressor(compressor);
    PacketHeader header = new PacketHeader(true, true, false, false, DataType.ZERO);

    // The uncompressed bytes go to DataUtility, which may throw - we just verify the compressor
    // is invoked; the downstream exception is expected
    assertThrows(Exception.class, () -> decoder.decode(header, new byte[]{1, 2, 3}));
    verify(compressor).uncompress(new byte[]{1, 2, 3});
  }

  /**
   * Tests setEncryptor stores the encryptor for use in decode.
   */
  @Test
  @DisplayName("setEncryptor stores the encryptor for use in decode")
  void testSetEncryptorIsUsedDuringDecode() {
    BinaryPacketEncryptor encryptor = mock(BinaryPacketEncryptor.class);
    when(encryptor.decrypt(new byte[]{1, 2, 3})).thenReturn(new byte[]{1, 2, 3});

    decoder.setEncryptor(encryptor);
    PacketHeader header = new PacketHeader(true, false, false, true, DataType.ZERO);

    // The decrypted bytes go to DataUtility, which may throw - we just verify the encryptor
    // is invoked; the downstream exception is expected
    assertThrows(Exception.class, () -> decoder.decode(header, new byte[]{1, 2, 3}));
    verify(encryptor).decrypt(new byte[]{1, 2, 3});
  }

  /**
   * Tests decode(PacketHeader, validZeroBytes) succeeds and returns non-null (covers line 79).
   */
  @Test
  @DisplayName("decode(PacketHeader, validZeroBytes) succeeds and returns non-null (covers line 79)")
  void testDecodeWithValidZeroBytesReturnsNonNull() {
    byte[] validBytes = ZeroUtility.newZeroMap().putBoolean("ok", true).toBinaries();
    PacketHeader header = new PacketHeader(true, false, false, false, DataType.ZERO);
    assertNotNull(decoder.decode(header, validBytes));
  }

  /**
   * Tests decode(byte[]) with valid zero-encoded bytes succeeds (covers line 48).
   */
  @Test
  @DisplayName("decode(byte[]) with valid zero-encoded bytes succeeds (covers line 48)")
  void testDecodeBytesArrayWithValidZeroEncodedData() {
    PacketHeader header = new PacketHeader(true, false, false, false, DataType.ZERO);
    byte headerByte = CodecUtility.encodeFirstHeaderByte(header);
    byte[] zeroBytes = ZeroUtility.newZeroMap().putBoolean("x", true).toBinaries();
    byte[] encoded = new byte[1 + zeroBytes.length];
    encoded[0] = headerByte;
    System.arraycopy(zeroBytes, 0, encoded, 1, zeroBytes.length);
    assertNotNull(decoder.decode(encoded));
  }

  /**
   * Tests decode with both compressed and encrypted set invokes compressor then encryptor.
   */
  @Test
  @DisplayName("decode with both compressed and encrypted set invokes compressor then encryptor")
  void testDecodeCompressedAndEncryptedBothSet() {
    BinaryPacketCompressor compressor = mock(BinaryPacketCompressor.class);
    BinaryPacketEncryptor encryptor = mock(BinaryPacketEncryptor.class);
    byte[] input = new byte[]{1, 2, 3};
    when(compressor.uncompress(input)).thenReturn(input);
    when(encryptor.decrypt(input)).thenReturn(input);

    decoder.setCompressor(compressor);
    decoder.setEncryptor(encryptor);

    PacketHeader header = new PacketHeader(true, true, false, true, DataType.ZERO);
    assertThrows(Exception.class, () -> decoder.decode(header, input));
    verify(compressor).uncompress(input);
    verify(encryptor).decrypt(input);
  }

  /** Tiny valid transformed bodies consume their actual serialized bytes, not the decode ceiling. */
  @Test
  void transformedPacketReportsActualDecodedSize() throws Exception {
    byte[] input = {1, 2};
    byte[] output = ZeroUtility.newZeroMap().putBoolean("ok", true).toBinaries();
    var compressor = mock(BinaryPacketCompressor.Bounded.class);
    var encryptor = mock(BinaryPacketEncryptor.Bounded.class);
    decoder.setCompressor(compressor);
    decoder.setEncryptor(encryptor);
    decoder.configureDecodedLimit(1024, true);
    when(compressor.uncompress(input, 1024)).thenReturn(input);
    when(encryptor.decrypt(input, 1024)).thenReturn(output);
    var header = new PacketHeader(true, true, false, true, DataType.ZERO);
    var decoded = decoder.decodeWithSize(header, input);
    assertNotNull(decoded.data());
    assertEquals(output.length, decoded.serializedBytes());
    verify(compressor).uncompress(input, 1024);
    verify(encryptor).decrypt(input, 1024);
    // A real dispatcher can admit the actual bytes and a secondary detached invocation even
    // when its whole budget is much smaller than the configured maximum decoded packet size.
    try (var dispatcher = new CommandDispatcher(2, 2)) {
      dispatcher.configureByteCapacity(2 * decoded.serializedBytes());
      var completed = new CountDownLatch(1);
      assertFalse(dispatcher.submit("too-large", 1, 2 * decoded.serializedBytes() + 1, () -> { }));
      assertTrue(dispatcher.submit("player", 1, decoded.serializedBytes(), () -> {
        assertTrue(dispatcher.submit("room", 1, dispatcher.currentPayloadBytes(), completed::countDown));
      }));
      assertTrue(completed.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
    }
  }
}

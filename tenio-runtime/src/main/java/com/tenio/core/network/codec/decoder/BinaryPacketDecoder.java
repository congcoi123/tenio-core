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

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.utility.ByteUtility;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
import com.tenio.core.network.codec.packet.PacketHeader;

/**
 * The APIs designed for decoding binary packets.
 */
public final class BinaryPacketDecoder {

  /**
   * Creates a decoder for TenIO binary packets.
   */
  public BinaryPacketDecoder() {
    maximumDecodedBytes = DEFAULT_MAX_DECODED_BYTES;
  }

  /** Default maximum bytes after an inbound transformation and before object decoding. */
  public static final int DEFAULT_MAX_DECODED_BYTES = 8_388_608;

  /** Maximum configurable inbound decoded byte ceiling. */
  public static final int MAX_DECODED_BYTES = 67_108_864;

  private int maximumDecodedBytes;
  private BinaryPacketCompressor.Bounded boundedCompressor;
  private BinaryPacketEncryptor.Bounded boundedEncryptor;
  private BinaryPacketCompressor compressor;
  private BinaryPacketEncryptor encryptor;

  /**
   * Configures transformation limits after codec registration and before listener startup.
   *
   * @param maximumBytes positive serialized output ceiling
   * @param requireBounded whether to refuse legacy codecs that cannot enforce the limit internally
   */
  public void configureDecodedLimit(int maximumBytes, boolean requireBounded) {
    if (maximumBytes < 1 || maximumBytes > MAX_DECODED_BYTES) {
      throw new IllegalArgumentException("Invalid decoded packet byte limit");
    }
    if (requireBounded && ((compressor != null && boundedCompressor == null)
        || (encryptor != null && boundedEncryptor == null))) {
      throw new IllegalArgumentException("Bounded inbound packet transforms are required");
    }
    maximumDecodedBytes = maximumBytes;
  }

  /**
   * Estimates the logical serialized bytes retained by an admitted command.
   *
   * @param header decoded packet flags
   * @param encodedBytes encoded body size
   * @return the encoded size for plain packets or the configured ceiling for transformed input
   */
  public int commandCharge(PacketHeader header, int encodedBytes) {
    return header.isEncrypted() || header.isCompressed() ? maximumDecodedBytes : encodedBytes;
  }

  /**
   * Estimates the logical charge for a complete unprefixed message.
   *
   * @param packet encoded packet including its leading flags
   * @return logical serialized byte charge
   */
  public int commandCharge(byte[] packet) {
    return commandCharge(CodecUtility.decodeFirstHeaderByte(packet[0]), packet.length - 1);
  }

  /**
   * Decoded data and its validated serialized byte length, before object decoding.
   *
   * @param data decoded collection, or null for an empty body
   * @param serializedBytes exact decoded serialized byte length
   * @since 2.0.0
   */
  public record DecodedPacket(DataCollection data, int serializedBytes) {
  }

  private void checkSize(byte[] data) {
    if (data == null || data.length == 0 || data.length > maximumDecodedBytes) {
      throw new IllegalArgumentException("Decoded packet exceeds its permitted size or is empty");
    }
  }

  /**
   * Decodes binaries data.
   *
   * @param binaries the receiving {@code byte} data
   * @return an instance of {@link DataCollection}, or {@code null} if the binaries' length is 0
   * @throws RuntimeException whenever an issue occurred
   * @since 0.6.7
   */
  public DataCollection decode(byte[] binaries) throws RuntimeException {
    return decodeWithSize(binaries).data();
  }

  /**
   * Decodes a complete unprefixed message and returns the actual serialized charge.
   *
   * @param binaries packet including its leading flags
   * @return the decoded data and its validated serialized size
   */
  public DecodedPacket decodeWithSize(byte[] binaries) {
    var packetHeader = CodecUtility.decodeFirstHeaderByte(binaries[0]);
    return decodeWithSize(packetHeader, ByteUtility.resizeBytesArray(binaries, 1, binaries.length - 1));
  }

  /**
   * Decodes binaries data.
   *
   * @param packetHeader instance of {@link PacketHeader}
   * @param binaries     the receiving {@code byte} data
   * @return an instance of {@link DataCollection}, or {@code null} if the binaries' length is 0
   * @throws RuntimeException whenever an issue occurred
   * @since 0.6.7
   */
  public DataCollection decode(PacketHeader packetHeader, byte[] binaries) throws RuntimeException {
    return decodeWithSize(packetHeader, binaries).data();
  }

  /**
   * Decodes a packet body and returns the exact validated length after transformations.
   * No mutable per-packet size is retained by this shared decoder.
   *
   * @param packetHeader decoded flags
   * @param binaries packet body
   * @return the decoded data and its validated serialized size
   */
  public DecodedPacket decodeWithSize(PacketHeader packetHeader, byte[] binaries) {
    if (binaries == null || binaries.length == 0) {
      return new DecodedPacket(null, 0);
    }

    // Order: uncompression -> decryption (It must be reversed in Encoder)
    // 1. checks if data needs to be uncompressed
    if (packetHeader.isCompressed()) {
      if (compressor != null) {
        binaries = boundedCompressor == null ? compressor.uncompress(binaries)
            : boundedCompressor.uncompress(binaries, maximumDecodedBytes);
        checkSize(binaries);
      } else {
        throw new IllegalStateException("Expected the interface BinaryPacketCompressor was " +
            "implemented due to the packet-compression-threshold-bytes configuration, but it is" +
            " null");
      }
    }

    // 2. checks if data needs to be unencrypted
    if (packetHeader.isEncrypted()) {
      if (encryptor != null) {
        binaries = boundedEncryptor == null ? encryptor.decrypt(binaries)
            : boundedEncryptor.decrypt(binaries, maximumDecodedBytes);
        checkSize(binaries);
      } else {
        throw new IllegalStateException("Expected the interface BinaryPacketEncryptor was " +
            "implemented, but it is null");
      }
    }

    checkSize(binaries);
    return new DecodedPacket(DataUtility.binariesToCollection(packetHeader.getDataType(), binaries),
        binaries.length);
  }

  /**
   * Sets the compressor for compressing/uncompressing packets.
   *
   * @param compressor the {@link BinaryPacketCompressor} instance
   */
  public void setCompressor(BinaryPacketCompressor compressor) {
    this.compressor = compressor;
    boundedCompressor = compressor instanceof BinaryPacketCompressor.Bounded bounded ? bounded : null;
  }

  /**
   * Sets the encryptor for encrypting/encrypting packets.
   *
   * @param encryptor the {@link BinaryPacketEncryptor} instance
   */
  public void setEncryptor(BinaryPacketEncryptor encryptor) {
    this.encryptor = encryptor;
    boundedEncryptor = encryptor instanceof BinaryPacketEncryptor.Bounded bounded ? bounded : null;
  }
}

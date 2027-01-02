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

package com.tenio.core.network.codec.encoder;

import com.tenio.common.logger.SystemLogger;
import com.tenio.core.exception.PacketCompressorException;
import com.tenio.core.exception.PacketEncryptorException;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.network.codec.encryption.BinaryPacketEncryptor;
import com.tenio.core.network.codec.packet.PacketHeader;
import com.tenio.core.network.entity.outbound.packet.Packet;
import java.nio.ByteBuffer;

/**
 * Provides APIs for encoding network packets into binary format.
 * This class defines the contract for converting packet data into a binary
 * representation suitable for network transmission, with support for compression
 * and encryption.
 *
 * <p>Key features:
 * <ul>
 *   <li>Binary packet encoding with compression support</li>
 *   <li>Encryption integration for secure transmission</li>
 *   <li>Configurable compression thresholds</li>
 *   <li>Support for different packet types</li>
 *   <li>Efficient binary data handling</li>
 *   <li>Extensible encoding pipeline</li>
 * </ul>
 *
 * <p>Thread safety: This class is thread-safe
 * as they may be accessed from multiple threads concurrently. The encoding
 * process should be atomic and not interfere with other encoding operations.
 *
 * <p>Performance considerations:
 * <ul>
 *   <li>Compression should be used judiciously based on packet size</li>
 *   <li>Encryption overhead should be considered for real-time applications</li>
 *   <li>Memory usage should be optimized for high-throughput scenarios</li>
 *   <li>Encoding should be efficient to minimize latency</li>
 * </ul>
 *
 * @see Packet
 * @see BinaryPacketCompressor
 * @see BinaryPacketEncryptor
 * @since 0.3.0
 */
public final class BinaryPacketEncoder extends SystemLogger {

  /**
   * Whenever a packet's size is greater than this value, it should be compressed. However, when
   * the value is 0, the system skips compression.
   */
  public static final int DEFAULT_COMPRESSION_THRESHOLD_BYTES = 0;

  /**
   * The maximum value in bytes of a normal size packet. If a packet has its size to be greater
   * than this value, it should be considered as a big size packet.
   */
  public static final int MAX_BYTES_FOR_NORMAL_SIZE = Short.MAX_VALUE * 2 + 1;

  private BinaryPacketCompressor compressor;
  private BinaryPacketEncryptor encryptor;
  private int compressionThresholdBytes;

  /**
   * Initialization.
   */
  public BinaryPacketEncoder() {
    compressionThresholdBytes = DEFAULT_COMPRESSION_THRESHOLD_BYTES;
  }

  /**
   * Encodes a packet for transmission to clients. This method performs the complete encoding
   * process including compression and encryption if configured.
   *
   * @param packet the incoming {@link Packet} to be encoded
   * @return the encoded {@link Packet} ready for transmission
   * @throws PacketCompressorException if compression fails
   * @throws PacketEncryptorException  if encryption fails
   * @since 0.6.7
   */
  public Packet encode(Packet packet) {
    // retrieve the packet original data first
    byte[] binaries = packet.getData();
    if (binaries == null || binaries.length == 0) {
      throw new IllegalArgumentException("Th packet has empty data to encode");
    }

    // Order: encryption -> compression (It must be reversed in Decoder)
    // 1. check if the data needs to be encrypted
    boolean needsEncrypted = packet.needsEncrypted();
    if (needsEncrypted) {
      if (encryptor != null) {
        try {
          binaries = encryptor.encrypt(binaries.clone());
        } catch (Exception exception) {
          throw new IllegalStateException("Required packet encryption failed", exception);
        }
        if (binaries == null || binaries.length == 0) {
          throw new IllegalStateException("Required packet encryption returned an empty payload");
        }
      } else {
        throw new IllegalStateException("Expected the interface BinaryPacketEncryptor was " +
            "implemented, but it is null");
      }
    }

    // 2. check if the data needs to be compressed
    boolean needsCompressed = false;
    if (compressionThresholdBytes > 0 && binaries.length >= compressionThresholdBytes) {
      if (compressor != null) {
        try {
          byte[] compressed = compressor.compress(binaries.clone());
          if (compressed == null || compressed.length == 0) {
            throw new IllegalStateException("Packet compression returned an empty payload");
          }
          binaries = compressed;
          needsCompressed = true;
        } catch (Exception failure) {
          if (isErrorEnabled()) {
            error("Packet compression failed: ", failure.getClass().getSimpleName());
          }
        }
      } else {
        throw new IllegalStateException("Expected the interface BinaryPacketCompressor was " +
            "implemented due to the packet-compression-threshold-bytes configuration, but it is" +
            " null");
      }
    }

    // in default, there is no header size
    int headerSize = 0;
    // in case of stream-oriented type
    if (packet.hasLengthPrefixed()) {
      // if the original size of data exceeded threshold, it needs to be resized the
      // header bytes value
      headerSize = Short.BYTES;
      if (binaries.length > MAX_BYTES_FOR_NORMAL_SIZE) {
        headerSize = Integer.BYTES;
      }
    }

    // create new packet header and encode the first indicated byte
    PacketHeader packetHeader =
        new PacketHeader(packet.hasLengthPrefixed(), needsCompressed,
            headerSize > Short.BYTES, needsEncrypted, packet.getDataType());
    byte headerByte = CodecUtility.encodeFirstHeaderByte(packetHeader);

    // allocate bytes for the new data and put all value to form a new packet
    var packetBuffer = ByteBuffer.allocate(Byte.BYTES + headerSize + binaries.length);

    // 1. put header byte indicator
    packetBuffer.put(headerByte);

    // 2. put original data size for header bases on its length (in case of stream-oriented type)
    if (packetHeader.hasLengthPrefixed()) {
      if (headerSize > Short.BYTES) {
        packetBuffer.putInt(binaries.length);
      } else {
        packetBuffer.putShort((short) binaries.length);
      }
    }

    // 3. put original data
    packetBuffer.put(binaries);

    // form new data for the packet
    packet.setData(packetBuffer.array());

    return packet;
  }

  /**
   * Sets the compressor for packet compression/decompression.
   * The compressor is used to reduce packet size before transmission.
   *
   * @param compressor the {@link BinaryPacketCompressor} instance to use
   */
  public void setCompressor(BinaryPacketCompressor compressor) {
    this.compressor = compressor;
  }

  /**
   * Sets the encryptor for packet encryption/decryption.
   * The encryptor is used to secure packet data during transmission.
   *
   * @param encryptor the {@link BinaryPacketEncryptor} instance to use
   */
  public void setEncryptor(BinaryPacketEncryptor encryptor) {
    this.encryptor = encryptor;
  }

  /**
   * Sets the compression threshold in bytes.
   * Packets smaller than this threshold will not be compressed
   * to avoid compression overhead for small packets.
   *
   * @param numberBytes the minimum packet size in bytes to trigger compression
   */
  public void setCompressionThresholdBytes(int numberBytes) {
    compressionThresholdBytes = numberBytes;
  }


}

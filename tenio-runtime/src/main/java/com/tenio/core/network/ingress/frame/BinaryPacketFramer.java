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

import com.tenio.common.data.DataCollection;
import com.tenio.common.utility.ByteUtility;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.packet.PacketHeader;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import java.nio.ByteBuffer;

/**
 * Streaming packets must be processed in this framing steps.
 *
 * @since 0.6.7
 */
public final class BinaryPacketFramer {

  /** Default encoded Stream body ceiling, excluding framing bytes. */
  public static final int DEFAULT_MAX_FRAME_BYTES = 1_048_576;

  /** Largest configurable encoded Stream body ceiling. */
  public static final int MAX_FRAME_BYTES = 67_108_864;

  private final int maximumFrameBytes;

  /**
   * Creates a framer for TenIO packets carried over a byte stream.
   */
  public BinaryPacketFramer() {
    this(DEFAULT_MAX_FRAME_BYTES);
  }

  /**
   * Creates a framer with a validated encoded body limit.
   *
   * @param maximumFrameBytes positive maximum body size in bytes
   * @throws IllegalArgumentException if the limit is outside the supported range
   */
  public BinaryPacketFramer(int maximumFrameBytes) {
    if (maximumFrameBytes < 1 || maximumFrameBytes > MAX_FRAME_BYTES) {
      throw new IllegalArgumentException("Invalid maximum Stream frame size");
    }
    this.maximumFrameBytes = maximumFrameBytes;
  }

  private BinaryPacketDecoder binaryPacketDecoder;
  private PacketFramingListener packetFramingListener;

  /**
   * Processes streaming binaries data sent from connections.
   *
   * @param connection  the {@link ReliableConnection} sends data
   * @param binaries the binaries data is being sent. This might not be completed, so the process
   *                 will ensure it chunks or waits for the data to finally provide a full packet
   */
  public void framing(ReliableConnection connection, byte[] binaries) {
    ManagedConnection context = ManagedConnection.require(connection);
    PacketReadState readState = context.getPacketReadState();

    try {
      while (binaries.length > 0) {
        ProcessedPacket processedPacket;
        if (readState == PacketReadState.WAIT_NEW_PACKET) {
          processedPacket = handleNewPacket(context, binaries);
          readState = processedPacket.getPacketReadState();
          binaries = processedPacket.getData();
        }

        if (readState == PacketReadState.WAIT_DATA_SIZE) {
          processedPacket = handleDataSize(context, binaries);
          readState = processedPacket.getPacketReadState();
          binaries = processedPacket.getData();
        }

        if (readState == PacketReadState.WAIT_DATA_SIZE_FRAGMENT) {
          processedPacket = handleDataSizeFragment(context, binaries);
          readState = processedPacket.getPacketReadState();
          binaries = processedPacket.getData();
        }

        if (readState == PacketReadState.WAIT_DATA) {
          processedPacket = handlePacketData(context, binaries);
          readState = processedPacket.getPacketReadState();
          binaries = processedPacket.getData();
        }
      }
    } catch (InvalidFrameLength failure) {
      readState = PacketReadState.WAIT_NEW_PACKET;
      discardPending(context);
      throw failure;
    } catch (Exception exception) {
      discardPending(context);
      // swallows the exception as it's expected
      readState = PacketReadState.WAIT_NEW_PACKET;
    } finally {
      if (context.getProcessedPacket() != null) {
        context.getProcessedPacket().setData(null);
      }
      context.setPacketReadState(readState);
    }
  }

  /**
   * Retrieves a packet decoder.
   *
   * @return an instance of {@link BinaryPacketDecoder}
   */
  public BinaryPacketDecoder getBinaryPacketDecoder() {
    return binaryPacketDecoder;
  }

  /**
   * Sets the packet decoder.
   *
   * @param packetDecoder an instance of {@link BinaryPacketDecoder}
   */
  public void setBinaryPacketDecoder(BinaryPacketDecoder packetDecoder) {
    this.binaryPacketDecoder = packetDecoder;
  }

  /**
   * Sets the framing result listener.
   *
   * @param packetFramingListener the {@link PacketFramingListener}
   */
  public void setPacketFramingResult(PacketFramingListener packetFramingListener) {
    this.packetFramingListener = packetFramingListener;
  }

  /**
   * Releases pending assembly on the serial ingress owner or after that owner finishes.
   *
   * @param connection connection whose pending frame should be discarded
   */
  public void discard(ReliableConnection connection) {
    discardPending(ManagedConnection.require(connection));
  }

  private void discardPending(ManagedConnection connection) {
    var pending = connection.getPendingPacket();
    if (pending != null) {
      pending.setBuffer(null);
      pending.setPacketHeader(null);
      pending.setExpectedLength(0);
    }
  }

  private void allocateBody(PendingPacket pending, int length) {
    if (length < 1 || length > maximumFrameBytes) {
      throw new InvalidFrameLength();
    }
    pending.setExpectedLength(length);
    pending.setBuffer(ByteBuffer.allocate(length));
  }

  /** Signals that the Stream route cannot safely continue framing the input. */
  public static final class InvalidFrameLength extends IllegalArgumentException {

    private InvalidFrameLength() {
      super("Stream frame length outside configured bounds");
    }
  }

  private ProcessedPacket handleNewPacket(ManagedConnection connection, byte[] binaries) {
    PacketHeader packetHeader = CodecUtility.decodeFirstHeaderByte(binaries[0]);
    if (!packetHeader.hasLengthPrefixed()) {
      throw new IllegalArgumentException("The packet must have data length prefixed value " +
          "attached in the header to process");
    }
    connection.getPendingPacket().setPacketHeader(packetHeader);
    binaries = ByteUtility.resizeBytesArray(binaries, 1, binaries.length - 1);

    ProcessedPacket processedPacket = connection.getProcessedPacket();
    processedPacket.setPacketReadState(PacketReadState.WAIT_DATA_SIZE);
    processedPacket.setData(binaries);

    return processedPacket;
  }

  private ProcessedPacket handleDataSize(ManagedConnection connection, byte[] binaries) {
    PacketReadState packetReadState = PacketReadState.WAIT_DATA;

    PendingPacket pendingPacket = connection.getPendingPacket();
    boolean wide = pendingPacket.getPacketHeader().isBigSized();
    int headerBytes = wide ? Integer.BYTES : Short.BYTES;
    if (binaries.length >= headerBytes) {
      int dataSize = wide
          ? ByteUtility.bytesToInt(binaries) : Short.toUnsignedInt(ByteUtility.bytesToShort(binaries));
      allocateBody(pendingPacket, dataSize);
      binaries = ByteUtility.resizeBytesArray(binaries, headerBytes, binaries.length - headerBytes);
    } else {
      // still need to wait to know the length of packet data
      packetReadState = PacketReadState.WAIT_DATA_SIZE_FRAGMENT;
      // put the current data bytes to the pending packet to use later
      ByteBuffer headerBytesBuffer = ByteBuffer.allocate(headerBytes);
      headerBytesBuffer.put(binaries);
      pendingPacket.setBuffer(headerBytesBuffer);
      // now we should create an empty array to prevent processing later
      // we need to wait until the socket reads more bytes
      binaries = new byte[0];
    }

    ProcessedPacket processedPacket = connection.getProcessedPacket();
    processedPacket.setPacketReadState(packetReadState);
    processedPacket.setData(binaries);

    return processedPacket;
  }

  private ProcessedPacket handleDataSizeFragment(ManagedConnection connection, byte[] binaries) {
    PacketReadState packetReadState = PacketReadState.WAIT_DATA_SIZE_FRAGMENT;
    PendingPacket pendingPacket = connection.getPendingPacket();
    ByteBuffer headerBytesBuffer = pendingPacket.getBuffer();

    int remainingBytesNeedForHeader = pendingPacket.getPacketHeader().isBigSized()
        ? Integer.BYTES - headerBytesBuffer.position()
        : Short.BYTES - headerBytesBuffer.position();

    // can retrieve left necessary bytes to form a headerBytes
    if (binaries.length >= remainingBytesNeedForHeader) {
      // put more bytes
      headerBytesBuffer.put(binaries, 0, remainingBytesNeedForHeader);
      // now can get bytes array from buffer
      headerBytesBuffer.flip();

      // we now have exactly the number of bytes in need, no need to use bitwise
      // method here, just feel free to use utility functions of ByteBuffer
      int dataSize = pendingPacket.getPacketHeader().isBigSized() ? headerBytesBuffer.getInt()
          : Short.toUnsignedInt(headerBytesBuffer.getShort());

      // got data size, can wait to collect packet data bytes
      allocateBody(pendingPacket, dataSize);
      packetReadState = PacketReadState.WAIT_DATA;

      // the left bytes, that no need for the header bytes must be saved for the next
      // process
      if (binaries.length > remainingBytesNeedForHeader) {
        binaries = ByteUtility.resizeBytesArray(binaries, remainingBytesNeedForHeader,
            binaries.length - remainingBytesNeedForHeader);
      } else {
        binaries = new byte[0];
      }
    } else {
      // still need to wait more bytes for forming headerBytes
      headerBytesBuffer.put(binaries);
      // ignore the current data of this method, wait for more bytes come from socket
      binaries = new byte[0];
    }

    ProcessedPacket processedPacket = connection.getProcessedPacket();
    processedPacket.setPacketReadState(packetReadState);
    processedPacket.setData(binaries);

    return processedPacket;
  }

  private ProcessedPacket handlePacketData(ManagedConnection connection, byte[] binaries) {
    PacketReadState packetReadState = PacketReadState.WAIT_DATA;
    PendingPacket pendingPacket = connection.getPendingPacket();
    PacketHeader packetHeader = pendingPacket.getPacketHeader();
    ByteBuffer dataBuffer = pendingPacket.getBuffer();

    int inNeedPacketLength = dataBuffer.remaining();
    boolean isThereMore = binaries.length > inNeedPacketLength;

    // when we receive enough bytes to create packet data
    if (binaries.length >= inNeedPacketLength) {
      // put bytes data to buffer, from position 0 with the length of packet data
      dataBuffer.put(binaries, 0, inNeedPacketLength);

      // something went wrong here
      if (pendingPacket.getExpectedLength() != dataBuffer.capacity()) {
        throw new IllegalStateException(
            "Expected data size differs from the buffer capacity! Expected: "
                + pendingPacket.getExpectedLength() + ", Buffer size: " + dataBuffer.capacity());
      }

      // now the packet data is completely collected
      discardPending(connection);
      DataCollection dataCollection = binaryPacketDecoder.decode(packetHeader, dataBuffer.array());

      // result a framed packet data
      packetFramingListener.onFramedResult(connection, dataCollection,
          binaryPacketDecoder.commandCharge(packetHeader, dataBuffer.capacity()));

      // change state for the next process, a new cycle
      packetReadState = PacketReadState.WAIT_NEW_PACKET;

    } else {
      // need to wait more data to generate packet data
      dataBuffer.put(binaries);
    }

    // in this case, we have more than bytes in need to construct packet data, so
    // save the left bytes for the next step (WAIT_NEW_PACKET)
    // those bytes should be used to produce header bytes for the next packets
    if (isThereMore) {
      binaries =
          ByteUtility.resizeBytesArray(binaries, inNeedPacketLength, binaries.length - inNeedPacketLength);
    } else {
      // reset data to wait more bytes from socket
      binaries = new byte[0];
    }

    ProcessedPacket processedPacket = connection.getProcessedPacket();
    processedPacket.setPacketReadState(packetReadState);
    processedPacket.setData(binaries);

    return processedPacket;
  }
}

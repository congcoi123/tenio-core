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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataType;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import java.nio.ByteBuffer;
import com.tenio.core.network.codec.packet.PacketHeader;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.codec.packet.PendingPacket;
import com.tenio.core.network.codec.packet.ProcessedPacket;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises binary packet framer behavior through {@code testGetBinaryPacketDecoderIsNullBeforeSet}, {@code
 * testSetAndGetBinaryPacketDecoder}, {@code testFramingWithEmptyArrayDoesNothing} and related scenarios.
 */
@DisplayName("Unit Test Cases For BinaryPacketFramer")
class BinaryPacketFramerTest {

    /**
     * Creates a test instance for JUnit.
     */
    BinaryPacketFramerTest() {
    }

  private BinaryPacketFramer framer;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    framer = new BinaryPacketFramer();
  }

  /**
   * Tests getBinaryPacketDecoder returns null before being set.
   */
  @Test
  @DisplayName("getBinaryPacketDecoder returns null before being set")
  void testGetBinaryPacketDecoderIsNullBeforeSet() {
    assertNull(framer.getBinaryPacketDecoder());
  }

  /**
   * Tests setBinaryPacketDecoder and getBinaryPacketDecoder work correctly.
   */
  @Test
  @DisplayName("setBinaryPacketDecoder and getBinaryPacketDecoder work correctly")
  void testSetAndGetBinaryPacketDecoder() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    framer.setBinaryPacketDecoder(decoder);
    assertEquals(decoder, framer.getBinaryPacketDecoder());
  }

  /**
   * Tests framing with empty byte array does not alter connection state.
   */
  @Test
  @DisplayName("framing with empty byte array does not alter connection state")
  void testFramingWithEmptyArrayDoesNothing() {
    ReliableConnection connection = mock(ManagedConnection.class);
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);

    framer.framing(connection, new byte[0]);

    // The empty array exits the while loop immediately; setPacketReadState is still called
    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
    verify(ManagedConnection.require(connection), never()).getPendingPacket();
  }

  /**
   * Tests framing with header missing LENGTH_PREFIXED swallows exception and resets state.
   */
  @Test
  @DisplayName("framing with header missing LENGTH_PREFIXED swallows exception and resets state")
  void testFramingWithMissingLengthPrefixedFlagResetsState() {
    ReliableConnection connection = mock(ManagedConnection.class);
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);

    // 0x00: no LENGTH_PREFIXED bit, DataType=ZERO (bits 0-1 = 0)
    framer.framing(connection, new byte[]{0x00});

    // Exception thrown in handleNewPacket is swallowed; state is reset to WAIT_NEW_PACKET
    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
  }

  /**
   * Tests framing with unsupported DataType swallows exception and resets state.
   */
  @Test
  @DisplayName("framing with unsupported DataType swallows exception and resets state")
  void testFramingWithUnsupportedDataTypeResetsState() {
    ReliableConnection connection = mock(ManagedConnection.class);
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);

    // 0b10000010 = LENGTH_PREFIXED + DataType value 2 (0b10), which has no DataType mapping
    framer.framing(connection, new byte[]{(byte) 0b10000010});

    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
  }

  /**
   * Tests framing a complete small packet calls onFramedResult on the listener.
   */
  @Test
  @DisplayName("framing a complete small packet calls onFramedResult on the listener")
  void testFramingCompleteSmallPacketCallsListener() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    DataCollection decodedMessage = mock(DataCollection.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    // Set up a real connection state machine using real PendingPacket and ProcessedPacket
    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);
    when(decoder.decodeWithSize(any(PacketHeader.class), any(byte[].class)))
        .thenReturn(new BinaryPacketDecoder.DecodedPacket(decodedMessage, 0));

    // Construct a valid binary packet:
    //   Byte 0:    0x80 = LENGTH_PREFIXED flag (bit 7) + DataType ZERO (bits 0-1 = 0)
    //   Bytes 1-2: data size as a short big-endian = 3 (0x00, 0x03)
    //   Bytes 3-5: payload data
    byte[] packet = {(byte) 0x80, 0x00, 0x03, 0x01, 0x02, 0x03};

    framer.framing(connection, packet);

    verify(listener).onFramedResult(connection, decodedMessage, 0);
    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
  }

  /**
   * Tests framing a complete big-sized packet calls onFramedResult on the listener.
   */
  @Test
  @DisplayName("framing a complete big-sized packet calls onFramedResult on the listener")
  void testFramingCompleteBigPacketCallsListener() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    DataCollection decodedMessage = mock(DataCollection.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);
    when(decoder.decodeWithSize(any(PacketHeader.class), any(byte[].class)))
        .thenReturn(new BinaryPacketDecoder.DecodedPacket(decodedMessage, 0));

    // Byte 0: 0xC0 = LENGTH_PREFIXED (0x80) | BIG_SIZE (0x40) | DataType ZERO (0x00)
    // Bytes 1-4: int big-endian data size = 3 (0x00, 0x00, 0x00, 0x03)
    // Bytes 5-7: payload data
    byte[] packet = {(byte) 0xC0, 0x00, 0x00, 0x00, 0x03, 0x01, 0x02, 0x03};

    framer.framing(connection, packet);

    verify(listener).onFramedResult(connection, decodedMessage, 0);
    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
  }

  /**
   * Tests framing a big-sized packet with partial size bytes transitions to WAIT_DATA_SIZE_FRAGMENT.
   */
  @Test
  @DisplayName(
      "framing a big-sized packet with partial size bytes transitions to WAIT_DATA_SIZE_FRAGMENT")
  void testFramingBigPacketWithPartialSizeBytesTransitionsToFragment() {
    framer.setBinaryPacketDecoder(mock(BinaryPacketDecoder.class));
    framer.setPacketFramingResult(mock(PacketFramingListener.class));

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);

    // Byte 0: 0xC0 = LENGTH_PREFIXED | BIG_SIZE | DataType ZERO
    // Bytes 1-2: only 2 of the 4 required int-size bytes — header is incomplete
    byte[] partial = {(byte) 0xC0, 0x00, 0x00};

    framer.framing(connection, partial);

    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_DATA_SIZE_FRAGMENT);
  }

  /**
   * Tests framing in WAIT_DATA_SIZE_FRAGMENT state completes size and calls listener.
   */
  @Test
  @DisplayName("framing in WAIT_DATA_SIZE_FRAGMENT state completes size and calls listener")
  void testFramingDataSizeFragmentCompletionCallsListener() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    DataCollection decodedMessage = mock(DataCollection.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    // Small-packet header: not big-sized; partial 2-byte size buffer with 1 byte already present
    pendingPacket.setPacketHeader(
        new PacketHeader(true, false, false, false, DataType.ZERO));
    ByteBuffer headerBuffer = ByteBuffer.allocate(Short.BYTES);
    headerBuffer.put((byte) 0x00); // first size byte already received
    pendingPacket.setBuffer(headerBuffer);

    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_DATA_SIZE_FRAGMENT);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);
    when(decoder.decodeWithSize(any(PacketHeader.class), any(byte[].class)))
        .thenReturn(new BinaryPacketDecoder.DecodedPacket(decodedMessage, 0));

    // Byte 0: second size byte → short(0x00, 0x05) = 5
    // Bytes 1-5: the 5 payload bytes
    byte[] incoming = {0x05, 0x01, 0x02, 0x03, 0x04, 0x05};

    framer.framing(connection, incoming);

    verify(listener).onFramedResult(connection, decodedMessage, 0);
    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
  }

  /**
   * Tests framing in WAIT_DATA_SIZE_FRAGMENT with too few bytes stays in fragment state.
   */
  @Test
  @DisplayName("framing in WAIT_DATA_SIZE_FRAGMENT with too few bytes stays in fragment state")
  void testFramingDataSizeFragmentStillIncompleteContinuesWaiting() {
    PacketFramingListener listener = mock(PacketFramingListener.class);
    framer.setBinaryPacketDecoder(mock(BinaryPacketDecoder.class));
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    // Big-sized header: needs Integer.BYTES (4) for size; 1 byte already put, 3 more needed
    pendingPacket.setPacketHeader(
        new PacketHeader(true, false, true, false, DataType.ZERO));
    ByteBuffer headerBuffer = ByteBuffer.allocate(Integer.BYTES);
    headerBuffer.put((byte) 0x00); // 1 byte already received
    pendingPacket.setBuffer(headerBuffer);

    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_DATA_SIZE_FRAGMENT);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);

    // Only 1 byte — fewer than the 3 still needed to complete the size field
    framer.framing(connection, new byte[]{(byte) 0x01});

    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_DATA_SIZE_FRAGMENT);
    verify(listener, never()).onFramedResult(any(), any(), anyInt());
  }

  /**
   * Tests framing in WAIT_DATA state with partial data stays in WAIT_DATA.
   */
  @Test
  @DisplayName("framing in WAIT_DATA state with partial data stays in WAIT_DATA")
  void testFramingPartialDataTransitionsToWaitData() {
    PacketFramingListener listener = mock(PacketFramingListener.class);
    framer.setBinaryPacketDecoder(mock(BinaryPacketDecoder.class));
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    pendingPacket.setPacketHeader(
        new PacketHeader(true, false, false, false, DataType.ZERO));
    pendingPacket.setExpectedLength(5);
    pendingPacket.setBuffer(ByteBuffer.allocate(5));

    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_DATA);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);

    // Only 2 bytes — fewer than the 5 needed
    framer.framing(connection, new byte[]{0x01, 0x02});

    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_DATA);
    verify(listener, never()).onFramedResult(any(), any(), anyInt());
  }

  /**
   * Tests framing two concatenated packets in one call invokes listener twice.
   */
  @Test
  @DisplayName("framing two concatenated packets in one call invokes listener twice")
  void testFramingTwoConsecutivePacketsInOneCallCallsListenerTwice() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    DataCollection decodedMessage = mock(DataCollection.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);
    when(decoder.decodeWithSize(any(PacketHeader.class), any(byte[].class)))
        .thenReturn(new BinaryPacketDecoder.DecodedPacket(decodedMessage, 0));

    // Two back-to-back small packets: 0x80 | size(short)=3 | 3 data bytes each
    byte[] twoPackets = {
        (byte) 0x80, 0x00, 0x03, 0x01, 0x02, 0x03,  // packet 1
        (byte) 0x80, 0x00, 0x03, 0x04, 0x05, 0x06   // packet 2
    };

    framer.framing(connection, twoPackets);

    verify(listener, times(2)).onFramedResult(connection, decodedMessage, 0);
  }

  /**
   * Tests big-sized fragment completes size field using getInt and transitions to WAIT_DATA.
   */
  @Test
  @DisplayName("big-sized fragment completes size field using getInt and transitions to WAIT_DATA")
  void testFramingDataSizeFragmentBigSizedCompletesTransitionsToWaitData() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    pendingPacket.setPacketHeader(
        new PacketHeader(true, false, true, false, DataType.ZERO));
    ByteBuffer headerBuffer = ByteBuffer.allocate(Integer.BYTES);
    headerBuffer.put((byte) 0x00); // 1 byte already received
    pendingPacket.setBuffer(headerBuffer);

    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_DATA_SIZE_FRAGMENT);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);

    // Exactly 3 more bytes to complete 4-byte int size field (value = 5)
    framer.framing(connection, new byte[]{0x00, 0x00, 0x05});

    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_DATA);
    verify(listener, never()).onFramedResult(any(), any(), anyInt());
  }

  /**
   * Tests handlePacketData throws IllegalStateException when expectedLength != buffer capacity.
   */
  @Test
  @DisplayName("handlePacketData throws IllegalStateException when expectedLength != buffer capacity")
  void testHandlePacketDataThrowsWhenExpectedLengthMismatch() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    pendingPacket.setPacketHeader(
        new PacketHeader(true, false, false, false, DataType.ZERO));
    // Mismatch: expectedLength=5 but buffer capacity=3
    pendingPacket.setExpectedLength(5);
    pendingPacket.setBuffer(ByteBuffer.allocate(3));

    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_DATA);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);

    // framing() swallows the IllegalStateException and resets state to WAIT_NEW_PACKET
    framer.framing(connection, new byte[]{0x01, 0x02, 0x03});

    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
    verify(listener, never()).onFramedResult(any(), any(), anyInt());
  }

  /**
   * Tests framing a packet with only partial size bytes transitions to WAIT_DATA_SIZE_FRAGMENT.
   */
  @Test
  @DisplayName("framing a packet with only partial size bytes transitions to WAIT_DATA_SIZE_FRAGMENT")
  void testFramingWithPartialSizeBytesTransitionsToWaitDataSizeFragment() {
    BinaryPacketDecoder decoder = mock(BinaryPacketDecoder.class);
    PacketFramingListener listener = mock(PacketFramingListener.class);
    framer.setBinaryPacketDecoder(decoder);
    framer.setPacketFramingResult(listener);

    ReliableConnection connection = mock(ManagedConnection.class);
    PendingPacket pendingPacket = new PendingPacket();
    ProcessedPacket processedPacket = new ProcessedPacket();
    when(ManagedConnection.require(connection).getPacketReadState()).thenReturn(PacketReadState.WAIT_NEW_PACKET);
    when(ManagedConnection.require(connection).getPendingPacket()).thenReturn(pendingPacket);
    when(ManagedConnection.require(connection).getProcessedPacket()).thenReturn(processedPacket);

    // Only header byte + 1 byte of the 2-byte size field: size is incomplete
    // 0x80 = LENGTH_PREFIXED + ZERO type; 0x00 = partial first size byte
    byte[] partial = {(byte) 0x80, 0x00};

    framer.framing(connection, partial);

    // The loop exits due to empty binaries; final state should be WAIT_DATA_SIZE_FRAGMENT
    verify(ManagedConnection.require(connection)).setPacketReadState(PacketReadState.WAIT_DATA_SIZE_FRAGMENT);
    // Listener should NOT be called since packet is incomplete
    verify(listener, never()).onFramedResult(any(), any(), anyInt());
  }
}

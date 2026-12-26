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

package com.tenio.core.network.codec.packet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.common.data.DataType;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises pending packet behavior through {@code testNewInstanceNotNull}, {@code testInitialPacketHeaderIsNull},
 * {@code testInitialBufferIsNull} and related scenarios.
 */
@DisplayName("Unit Test Cases For PendingPacket")
class PendingPacketTest {

    /**
     * Creates a test instance for JUnit.
     */
    PendingPacketTest() {
    }

  private PendingPacket packet;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    packet = PendingPacket.newInstance();
  }

  /**
   * Tests newInstance returns a non-null PendingPacket.
   */
  @Test
  @DisplayName("newInstance returns a non-null PendingPacket")
  void testNewInstanceNotNull() {
    assertNotNull(packet);
  }

  /**
   * Tests initial packetHeader is null.
   */
  @Test
  @DisplayName("initial packetHeader is null")
  void testInitialPacketHeaderIsNull() {
    assertNull(packet.getPacketHeader());
  }

  /**
   * Tests initial buffer is null.
   */
  @Test
  @DisplayName("initial buffer is null")
  void testInitialBufferIsNull() {
    assertNull(packet.getBuffer());
  }

  /**
   * Tests initial expectedLength is zero.
   */
  @Test
  @DisplayName("initial expectedLength is zero")
  void testInitialExpectedLengthIsZero() {
    assertEquals(0, packet.getExpectedLength());
  }

  /**
   * Tests setPacketHeader and getPacketHeader round-trip.
   */
  @Test
  @DisplayName("setPacketHeader and getPacketHeader round-trip")
  void testSetAndGetPacketHeader() {
    var header = PacketHeader.newInstance(true, false, false, false, DataType.ZERO);
    packet.setPacketHeader(header);
    assertEquals(header, packet.getPacketHeader());
  }

  /**
   * Tests setBuffer and getBuffer round-trip.
   */
  @Test
  @DisplayName("setBuffer and getBuffer round-trip")
  void testSetAndGetBuffer() {
    var buf = ByteBuffer.allocate(64);
    packet.setBuffer(buf);
    assertEquals(buf, packet.getBuffer());
  }

  /**
   * Tests setExpectedLength and getExpectedLength round-trip.
   */
  @Test
  @DisplayName("setExpectedLength and getExpectedLength round-trip")
  void testSetAndGetExpectedLength() {
    packet.setExpectedLength(128);
    assertEquals(128, packet.getExpectedLength());
  }

  /**
   * Tests toString contains field names.
   */
  @Test
  @DisplayName("toString contains field names")
  void testToStringContainsFields() {
    var str = packet.toString();
    assertTrue(str.contains("packetHeader="));
    assertTrue(str.contains("byteBuffer="));
    assertTrue(str.contains("expectedLength="));
  }
}

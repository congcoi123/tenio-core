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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises processed packet behavior through {@code testNewInstanceNotNull}, {@code testInitialDataIsNull}, {@code
 * testInitialPacketReadStateIsNull} and related scenarios.
 */
@DisplayName("Unit Test Cases For ProcessedPacket")
class ProcessedPacketTest {

    /**
     * Creates a test instance for JUnit.
     */
    ProcessedPacketTest() {
    }

  private ProcessedPacket packet;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    packet = ProcessedPacket.newInstance();
  }

  /**
   * Tests newInstance returns a non-null ProcessedPacket.
   */
  @Test
  @DisplayName("newInstance returns a non-null ProcessedPacket")
  void testNewInstanceNotNull() {
    assertNotNull(packet);
  }

  /**
   * Tests initial data is null.
   */
  @Test
  @DisplayName("initial data is null")
  void testInitialDataIsNull() {
    assertNull(packet.getData());
  }

  /**
   * Tests initial packetReadState is null.
   */
  @Test
  @DisplayName("initial packetReadState is null")
  void testInitialPacketReadStateIsNull() {
    assertNull(packet.getPacketReadState());
  }

  /**
   * Tests setData and getData round-trip.
   */
  @Test
  @DisplayName("setData and getData round-trip")
  void testSetAndGetData() {
    byte[] data = {1, 2, 3};
    packet.setData(data);
    assertArrayEquals(data, packet.getData());
  }

  /**
   * Tests setPacketReadState and getPacketReadState round-trip.
   */
  @Test
  @DisplayName("setPacketReadState and getPacketReadState round-trip")
  void testSetAndGetPacketReadState() {
    packet.setPacketReadState(PacketReadState.WAIT_DATA);
    assertEquals(PacketReadState.WAIT_DATA, packet.getPacketReadState());
  }

  /**
   * Tests toString reports null when data is null.
   */
  @Test
  @DisplayName("toString reports null when data is null")
  void testToStringWithNullData() {
    var str = packet.toString();
    assertTrue(str.contains("null"));
  }

  /**
   * Tests toString reports byte count when data is set.
   */
  @Test
  @DisplayName("toString reports byte count when data is set")
  void testToStringWithData() {
    packet.setData(new byte[5]);
    var str = packet.toString();
    assertTrue(str.contains("5"));
  }

  /**
   * Tests toString contains packetReadState field.
   */
  @Test
  @DisplayName("toString contains packetReadState field")
  void testToStringContainsState() {
    packet.setPacketReadState(PacketReadState.WAIT_NEW_PACKET);
    var str = packet.toString();
    assertTrue(str.contains("WAIT_NEW_PACKET"));
  }
}

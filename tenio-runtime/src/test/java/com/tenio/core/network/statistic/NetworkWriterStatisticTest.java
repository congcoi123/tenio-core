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

package com.tenio.core.network.statistic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Exercises network writer statistic behavior through {@code testNewInstance}, {@code testNewInstance2}, {@code
 * testGetWrittenDroppedPackets} and related scenarios.
 */
class NetworkWriterStatisticTest {

  /**
   * Creates a test instance for JUnit.
   */
  NetworkWriterStatisticTest() {
  }

  /**
   * Verifies that the factory creates an instance.
   */
  @Test
  void testNewInstance() {
    NetworkWriterStatistic actualNewInstanceResult = NetworkWriterStatistic.newInstance();
    actualNewInstanceResult.updateWrittenBytes(1L);
    actualNewInstanceResult.updateWrittenDroppedPacketsByFull(1L);
    actualNewInstanceResult.updateWrittenDroppedPacketsByPolicy(1L);
    actualNewInstanceResult.updateWrittenPackets(1L);
    assertEquals(1L, actualNewInstanceResult.getWrittenBytes());
    assertEquals(1L, actualNewInstanceResult.getWrittenDroppedPacketsByFull());
    assertEquals(1L, actualNewInstanceResult.getWrittenDroppedPacketsByPolicy());
    assertEquals(1L, actualNewInstanceResult.getWrittenPackets());
  }

  /**
   * Tests new Instance2.
   */
  @Test
  void testNewInstance2() {
    NetworkWriterStatistic actualNewInstanceResult = NetworkWriterStatistic.newInstance();
    assertEquals(0L, actualNewInstanceResult.getWrittenBytes());
    assertEquals(0L, actualNewInstanceResult.getWrittenPackets());
    assertEquals(0L, actualNewInstanceResult.getWrittenDroppedPacketsByPolicy());
    assertEquals(0L, actualNewInstanceResult.getWrittenDroppedPacketsByFull());
  }

  /**
   * Tests get written dropped packets.
   */
  @Test
  void testGetWrittenDroppedPackets() {
    assertEquals(0L, NetworkWriterStatistic.newInstance().getWrittenDroppedPackets());
  }

  /**
   * Tests get written dropped packets is sum of both counters.
   */
  @Test
  void testGetWrittenDroppedPacketsIsSumOfBothCounters() {
    NetworkWriterStatistic stat = NetworkWriterStatistic.newInstance();
    stat.updateWrittenDroppedPacketsByPolicy(3L);
    stat.updateWrittenDroppedPacketsByFull(2L);
    assertEquals(5L, stat.getWrittenDroppedPackets());
  }

  /**
   * Tests update written bytes accumulates.
   */
  @Test
  void testUpdateWrittenBytesAccumulates() {
    NetworkWriterStatistic stat = NetworkWriterStatistic.newInstance();
    stat.updateWrittenBytes(512L);
    stat.updateWrittenBytes(256L);
    assertEquals(768L, stat.getWrittenBytes());
  }

  /**
   * Tests update written packets accumulates.
   */
  @Test
  void testUpdateWrittenPacketsAccumulates() {
    NetworkWriterStatistic stat = NetworkWriterStatistic.newInstance();
    stat.updateWrittenPackets(10L);
    stat.updateWrittenPackets(5L);
    assertEquals(15L, stat.getWrittenPackets());
  }

  /**
   * Tests to string contains class name.
   */
  @Test
  void testToStringContainsClassName() {
    NetworkWriterStatistic stat = NetworkWriterStatistic.newInstance();
    assertNotNull(stat.toString());
    assertTrue(stat.toString().contains("NetworkWriterStatistic"));
  }
}

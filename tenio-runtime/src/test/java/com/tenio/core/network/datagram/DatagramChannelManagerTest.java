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

package com.tenio.core.network.datagram;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Verifies the initial convey identifier and increments of a Datagram channel manager.
 */
@DisplayName("Unit Test Cases For DatagramChannelManager")
class DatagramChannelManagerTest {

    /**
     * Creates a test instance for JUnit.
     */
    DatagramChannelManagerTest() {
    }

  private DatagramChannelManager manager;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    manager = DatagramChannelManager.newInstance();
  }

  /**
   * Tests nextDatagramConveyId should start at zero.
   */
  @Test
  @DisplayName("nextDatagramConveyId should start at zero")
  void testGetCurrentDatagramConveyIdStartsAtZero() {
    assertEquals(0, manager.nextDatagramConveyId());
  }

  /**
   * Tests nextDatagramConveyId should increment on each call.
   */
  @Test
  @DisplayName("nextDatagramConveyId should increment on each call")
  void testGetCurrentDatagramConveyIdIncrements() {
    manager.nextDatagramConveyId(); // 0
    assertEquals(1, manager.nextDatagramConveyId());
    assertEquals(2, manager.nextDatagramConveyId());
  }

  /**
   * Tests Datagram Convey ID counters are independent.
   */
  @Test
  @DisplayName("DATAGRAM Convey ID counters are independent")
  void testDatagramConveyIdsAreIndependent() {
    manager.nextDatagramConveyId(); // advance DATAGRAM to 1
    manager.nextDatagramConveyId(); // advance DATAGRAM to 2
    // DATAGRAM counter should now be at 2
    assertEquals(2, manager.nextDatagramConveyId());
  }
}

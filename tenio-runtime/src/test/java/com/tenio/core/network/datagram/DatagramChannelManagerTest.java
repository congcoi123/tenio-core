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
 * Verifies the initial routing identifier and increments of a Datagram channel manager.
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
   * Tests nextDatagramRoutingId should start at zero.
   */
  @Test
  @DisplayName("nextDatagramRoutingId should start at zero")
  void testGetCurrentDatagramRoutingIdStartsAtZero() {
    assertEquals(0, manager.nextDatagramRoutingId());
  }

  /**
   * Tests nextDatagramRoutingId should increment on each call.
   */
  @Test
  @DisplayName("nextDatagramRoutingId should increment on each call")
  void testGetCurrentDatagramRoutingIdIncrements() {
    manager.nextDatagramRoutingId(); // 0
    assertEquals(1, manager.nextDatagramRoutingId());
    assertEquals(2, manager.nextDatagramRoutingId());
  }

  /**
   * Tests Datagram Routing ID counters are independent.
   */
  @Test
  @DisplayName("DATAGRAM Routing ID counters are independent")
  void testDatagramRoutingIdsAreIndependent() {
    manager.nextDatagramRoutingId(); // advance DATAGRAM to 1
    manager.nextDatagramRoutingId(); // advance DATAGRAM to 2
    // DATAGRAM counter should now be at 2
    assertEquals(2, manager.nextDatagramRoutingId());
  }

  /** Verifies that exhaustion never emits a negative wire ID or recycles an earlier ID. */
  @Test
  void testRoutingIdsStayExhaustedAfterLastId() {
    var nearLimit = new DatagramChannelManager(Integer.MAX_VALUE - 1);
    assertEquals(Integer.MAX_VALUE - 1, nearLimit.nextDatagramRoutingId());
    assertEquals(Integer.MAX_VALUE, nearLimit.nextDatagramRoutingId());
    assertEquals(DatagramChannelManager.ROUTING_ID_EXHAUSTED, nearLimit.nextDatagramRoutingId());
    assertEquals(DatagramChannelManager.ROUTING_ID_EXHAUSTED, nearLimit.nextDatagramRoutingId());
  }
}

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

package com.tenio.core.network.entity.inbound.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.network.entity.inbound.Request;
import com.tenio.core.transport.channel.DatagramSender;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises datagram request behavior through {@code testNewInstanceCreatesNonNull}, {@code
 * testGetIdReturnsPositiveValue}, {@code testTwoInstancesHaveDifferentIds} and related scenarios.
 */
@DisplayName("Unit Test Cases For DatagramRequest")
class DatagramRequestTest {

    /**
     * Creates a test instance for JUnit.
     */
    DatagramRequestTest() {
    }

  private Request request;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    request = DatagramRequest.newInstance();
  }

  /**
   * Tests newInstance creates a non-null request.
   */
  @Test
  @DisplayName("newInstance creates a non-null request")
  void testNewInstanceCreatesNonNull() {
    assertNotNull(request);
  }

  /**
   * Tests getId returns a positive value.
   */
  @Test
  @DisplayName("getId returns a positive value")
  void testGetIdReturnsPositiveValue() {
    assertTrue(request.getId() > 0);
  }

  /**
   * Tests two consecutive instances have different IDs.
   */
  @Test
  @DisplayName("two consecutive instances have different IDs")
  void testTwoInstancesHaveDifferentIds() {
    Request other = DatagramRequest.newInstance();
    assertNotEquals(request.getId(), other.getId());
  }

  /**
   * Tests getCreatedTimestamp returns a positive value.
   */
  @Test
  @DisplayName("getCreatedTimestamp returns a positive value")
  void testGetCreatedTimestampIsPositive() {
    assertTrue(request.getCreatedTimestamp() > 0);
  }

  /**
   * Tests getSender returns null before setSender is called.
   */
  @Test
  @DisplayName("getSender returns null before setSender is called")
  void testGetSenderReturnsNullInitially() {
    assertNull(request.getSender());
  }

  /**
   * Tests setSender stores the DatagramChannel and getSender returns it.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("setSender stores the DatagramChannel and getSender returns it")
  void testSetAndGetSender() throws Exception {
    DatagramSender channel = Mockito.mock(DatagramSender.class);
    request.setSender(channel);
    assertEquals(channel, request.getSender());
  }

  /**
   * Tests getRemoteAddress returns null before setRemoteAddress is called.
   */
  @Test
  @DisplayName("getRemoteAddress returns null before setRemoteAddress is called")
  void testGetRemoteAddressReturnsNullInitially() {
    assertNull(request.getRemoteAddress());
  }

  /**
   * Tests setRemoteAddress stores the address and getRemoteAddress returns it.
   */
  @Test
  @DisplayName("setRemoteAddress stores the address and getRemoteAddress returns it")
  void testSetAndGetRemoteAddress() {
    SocketAddress address = new InetSocketAddress("127.0.0.1", 9000);
    request.setRemoteAddress(address);
    assertEquals(address, request.getRemoteAddress());
  }

  /**
   * Tests getMessage returns null before setMessage is called.
   */
  @Test
  @DisplayName("getMessage returns null before setMessage is called")
  void testGetMessageReturnsNullInitially() {
    assertNull(request.getMessage());
  }

  /**
   * Tests setMessage stores the message and getMessage returns it.
   */
  @Test
  @DisplayName("setMessage stores the message and getMessage returns it")
  void testSetAndGetMessage() {
    DataCollection message = mock(DataCollection.class);
    request.setMessage(message);
    assertEquals(message, request.getMessage());
  }

  /**
   * Tests getPriority returns 0 by default.
   */
  @Test
  @DisplayName("getPriority returns 0 by default")
  void testGetPriorityDefaultIsZero() {
    assertEquals(0, request.getPriority());
  }

  /**
   * Tests setPriority stores value and getPriority returns it.
   */
  @Test
  @DisplayName("setPriority stores value and getPriority returns it")
  void testSetAndGetPriority() {
    request.setPriority(5);
    assertEquals(5, request.getPriority());
  }

  /**
   * Tests getEvent returns null before setEvent is called.
   */
  @Test
  @DisplayName("getEvent returns null before setEvent is called")
  void testGetEventReturnsNullInitially() {
    assertNull(request.getEvent());
  }

  /**
   * Tests setEvent stores the event and getEvent returns it.
   */
  @Test
  @DisplayName("setEvent stores the event and getEvent returns it")
  void testSetAndGetEvent() {
    request.setEvent(ServerEvent.CONNECTION_READ_MESSAGE);
    assertEquals(ServerEvent.CONNECTION_READ_MESSAGE, request.getEvent());
  }

  /**
   * Tests equals returns true for the same instance.
   */
  @Test
  @DisplayName("equals returns true for the same instance")
  void testEqualsSameInstance() {
    assertEquals(request, request);
  }

  /**
   * Tests equals returns false for two different instances with different IDs.
   */
  @Test
  @DisplayName("equals returns false for two different instances with different IDs")
  void testEqualsReturnsFalseForDifferentInstances() {
    Request other = DatagramRequest.newInstance();
    assertFalse(request.equals(other));
  }

  /**
   * Tests equals returns false for a non-Request object.
   */
  @Test
  @DisplayName("equals returns false for a non-Request object")
  void testEqualsReturnsFalseForNonRequest() {
    assertFalse(request.equals("not a request"));
  }

  /**
   * Tests hashCode is consistent with id.
   */
  @Test
  @DisplayName("hashCode is consistent with id")
  void testHashCodeConsistentWithId() {
    assertEquals(Long.hashCode(request.getId()), request.hashCode());
  }

  /**
   * Tests toString is not null and contains id.
   */
  @Test
  @DisplayName("toString is not null and contains id")
  void testToStringContainsId() {
    String str = request.toString();
    assertNotNull(str);
    assertTrue(str.contains(String.valueOf(request.getId())));
  }
}

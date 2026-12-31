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

package com.tenio.core.network.datagram.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroArray;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.common.data.zero.utility.ZeroUtility;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy.DecodedDatagram;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises default datagram packet policy behavior through {@code testApplyPolicyWithZeroMap}, {@code
 * testApplyPolicyWithZeroArray}, {@code testApplyPolicyWithMsgPackMap} and related scenarios.
 */
@DisplayName("Unit Test Cases For DefaultDatagramPacketPolicy")
class DefaultDatagramPacketPolicyTest {

    /**
     * Creates a test instance for JUnit.
     */
    DefaultDatagramPacketPolicyTest() {
    }

  /**
   * Tests applying policy with ZeroMap.
   */
  @Test
  @DisplayName("Test applying policy with ZeroMap")
  void testApplyPolicyWithZeroMap() {
    ZeroMap zeroMap = ZeroUtility.newZeroMap();
    zeroMap.putInteger(DefaultDatagramPacketPolicy.DEFAULT_KEY_DATAGRAM_ROUTING_ID, 42);
    ZeroMap messageData = ZeroUtility.newZeroMap();
    messageData.putString("key", "value");
    zeroMap.putZeroMap(DefaultDatagramPacketPolicy.DEFAULT_KEY_DATAGRAM_MESSAGE_DATA, messageData);

    DefaultDatagramPacketPolicy policy = new DefaultDatagramPacketPolicy();
    DecodedDatagram result = policy.applyPolicy(zeroMap);

    assertEquals(42, result.routingId());
    assertEquals(messageData, result.payload());
  }

  /**
   * Tests applying policy with ZeroArray.
   */
  @Test
  @DisplayName("Test applying policy with ZeroArray")
  void testApplyPolicyWithZeroArray() {
    ZeroArray zeroArray = ZeroUtility.newZeroArray();
    zeroArray.addString("data1");
    zeroArray.addInteger(99); // DATAGRAM routing ID at the end

    DefaultDatagramPacketPolicy policy = new DefaultDatagramPacketPolicy();
    DecodedDatagram result = policy.applyPolicy(zeroArray);

    assertEquals(99, result.routingId());
    assertEquals(zeroArray, result.payload()); // The last element should be removed
    assertEquals(1, result.payload().size());
    assertEquals("data1", ((ZeroArray) result.payload()).getString(0));
  }

  /**
   * Tests applying policy with MsgPackMap.
   */
  @Test
  @DisplayName("Test applying policy with MsgPackMap")
  void testApplyPolicyWithMsgPackMap() {
    MsgPackMap msgPackMap = MsgPackMap.newInstance();
    msgPackMap.putInteger(DefaultDatagramPacketPolicy.DEFAULT_KEY_DATAGRAM_ROUTING_ID, 7);
    MsgPackMap messageData = MsgPackMap.newInstance();
    messageData.putString("foo", "bar");
    msgPackMap.putMsgPackMap(DefaultDatagramPacketPolicy.DEFAULT_KEY_DATAGRAM_MESSAGE_DATA, messageData);

    DefaultDatagramPacketPolicy policy = new DefaultDatagramPacketPolicy();
    DecodedDatagram result = policy.applyPolicy(msgPackMap);

    assertEquals(7, result.routingId());
    assertEquals(messageData, result.payload());
  }

  /**
   * Tests applying policy with empty data.
   */
  @Test
  @DisplayName("Test applying policy with empty data")
  void testApplyPolicyWithEmptyData() {
    DefaultDatagramPacketPolicy policy = new DefaultDatagramPacketPolicy();
    DecodedDatagram result = policy.applyPolicy(ZeroUtility.newZeroMap());
    assertNull(result.routingId());
    assertNull(result.payload());
  }

  /**
   * Tests dEFAULT_KEY_DATAGRAM_ROUTING_ID constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_KEY_DATAGRAM_ROUTING_ID constant value")
  void testDefaultKeyDatagramRoutingIdConstant() {
    assertEquals("u", DefaultDatagramPacketPolicy.DEFAULT_KEY_DATAGRAM_ROUTING_ID);
  }
  /**
   * Tests dEFAULT_KEY_DATAGRAM_MESSAGE_DATA constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_KEY_DATAGRAM_MESSAGE_DATA constant value")
  void testDefaultKeyDatagramMessageDataConstant() {
    assertEquals("d", DefaultDatagramPacketPolicy.DEFAULT_KEY_DATAGRAM_MESSAGE_DATA);
  }
}

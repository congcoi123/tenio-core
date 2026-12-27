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

package com.tenio.core.network;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.tenio.core.event.implement.EventManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises network behavior through {@code testNewInstanceIsNetwork}, {@code testGetNetworkReaderStatistic}, {@code
 * testGetNetworkWriterStatistic} and related scenarios.
 */
@DisplayName("Unit Test Cases For Network")
class NetworkTest {

    /**
     * Creates a test instance for JUnit.
     */
    NetworkTest() {
    }

  private Network network;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    network = NetworkImpl.newInstance(EventManager.newInstance());
  }

  /**
   * Tests newInstance returns a Network implementation.
   */
  @Test
  @DisplayName("newInstance returns a Network implementation")
  void testNewInstanceIsNetwork() {
    assertInstanceOf(Network.class, network);
  }

  /**
   * Tests getNetworkReaderStatistic returns non-null.
   */
  @Test
  @DisplayName("getNetworkReaderStatistic returns non-null")
  void testGetNetworkReaderStatistic() {
    assertNotNull(network.getNetworkReaderStatistic());
  }

  /**
   * Tests getNetworkWriterStatistic returns non-null.
   */
  @Test
  @DisplayName("getNetworkWriterStatistic returns non-null")
  void testGetNetworkWriterStatistic() {
    assertNotNull(network.getNetworkWriterStatistic());
  }

  /**
   * Tests getConnectionManager returns non-null.
   */
  @Test
  @DisplayName("getConnectionManager returns non-null")
  void testGetConnectionManager() {
    assertNotNull(network.getConnectionManager());
  }
}

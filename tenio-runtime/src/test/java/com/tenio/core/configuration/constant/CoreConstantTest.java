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

package com.tenio.core.configuration.constant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.http.HttpConstants;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises core constant behavior through {@code testUtf8Constant}, {@code testContentTypeJsonConstant}, {@code
 * testContentTypeTextConstant} and related scenarios.
 */
@DisplayName("Unit Test Cases For CoreConstant")
class CoreConstantTest {

    /**
     * Creates a test instance for JUnit.
     */
    CoreConstantTest() {
    }

  /**
   * Tests uTF_8 constant value.
   */
  @Test
  @DisplayName("Test UTF_8 constant value")
  void testUtf8Constant() {
    assertEquals("UTF-8", CoreConstant.UTF_8);
  }

  /**
   * Tests cONTENT_TYPE_JSON constant value.
   */
  @Test
  @DisplayName("Test CONTENT_TYPE_JSON constant value")
  void testContentTypeJsonConstant() {
    assertEquals("application/json", HttpConstants.CONTENT_TYPE_JSON);
  }

  /**
   * Tests cONTENT_TYPE_TEXT constant value.
   */
  @Test
  @DisplayName("Test CONTENT_TYPE_TEXT constant value")
  void testContentTypeTextConstant() {
    assertEquals("text/html", HttpConstants.CONTENT_TYPE_TEXT);
  }

  /**
   * Tests dEFAULT_CONFIGURATION_FILE constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_CONFIGURATION_FILE constant value")
  void testDefaultConfigurationFileConstant() {
    assertEquals("configuration.tenio.xml", CoreConstant.DEFAULT_CONFIGURATION_FILE);
  }

  /**
   * Tests dEFAULT_KEY_DATAGRAM_ROUTING_ID constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_KEY_DATAGRAM_ROUTING_ID constant value")
  void testDefaultKeyDatagramRoutingIdConstant() {
    assertEquals("u", CoreConstant.DEFAULT_KEY_DATAGRAM_ROUTING_ID);
  }

  /**
   * Tests dEFAULT_KEY_DATAGRAM_MESSAGE_DATA constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_KEY_DATAGRAM_MESSAGE_DATA constant value")
  void testDefaultKeyDatagramMessageDataConstant() {
    assertEquals("d", CoreConstant.DEFAULT_KEY_DATAGRAM_MESSAGE_DATA);
  }

  /**
   * Tests nULL_PORT_VALUE constant value.
   */
  @Test
  @DisplayName("Test NULL_PORT_VALUE constant value")
  void testNullPortValueConstant() {
    assertEquals(-1, CoreConstant.NULL_PORT_VALUE);
  }

  /**
   * Tests dEFAULT_ENGINE_THREAD_POOL_SIZE constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_ENGINE_THREAD_POOL_SIZE constant value")
  void testDefaultEngineThreadPoolSizeConstant() {
    assertEquals(1, CoreConstant.DEFAULT_ENGINE_THREAD_POOL_SIZE);
  }

  /**
   * Tests dEFAULT_NUMBER_HTTP_WORKERS constant value.
   */
  @Test
  @DisplayName("Test DEFAULT_NUMBER_HTTP_WORKERS constant value")
  void testDefaultNumberHttpWorkersConstant() {
    assertEquals(8, HttpConstants.DEFAULT_NUMBER_HTTP_WORKERS);
  }

  /**
   * Tests dEFAULT_BOOTSTRAP_PACKAGE constant is non-empty.
   */
  @Test
  @DisplayName("Test DEFAULT_BOOTSTRAP_PACKAGE constant is non-empty")
  void testDefaultBootstrapPackageConstant() {
    assertTrue(CoreConstant.DEFAULT_BOOTSTRAP_PACKAGE.startsWith("com.tenio"));
  }

  /**
   * Tests private constructor throws UnsupportedOperationException.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test private constructor throws UnsupportedOperationException")
  void testPrivateConstructorThrows() throws Exception {
    Constructor<CoreConstant> constructor = CoreConstant.class.getDeclaredConstructor();
    constructor.setAccessible(true);
    assertThrows(InvocationTargetException.class, constructor::newInstance);
  }
}

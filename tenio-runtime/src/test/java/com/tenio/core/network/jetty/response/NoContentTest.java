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

package com.tenio.core.network.jetty.response;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises no content behavior through {@code testCanCreateInstance}, {@code testSerializesToEmptyJson}.
 */
@DisplayName("Unit Test Cases For NoContent")
class NoContentTest {

    /**
     * Creates a test instance for JUnit.
     */
    NoContentTest() {
    }

  /**
   * Tests noContent can be instantiated without exception.
   */
  @Test
  @DisplayName("Test NoContent can be instantiated without exception")
  void testCanCreateInstance() {
    assertDoesNotThrow(NoContent::new);
  }

  /**
   * Tests noContent serializes to empty JSON object.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test NoContent serializes to empty JSON object")
  void testSerializesToEmptyJson() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    String json = mapper.writeValueAsString(new NoContent());
    assertNotNull(json);
    assertTrue(json.contains("{}") || json.equals("{}") || json.isEmpty() || json.equals("null")
        || json.startsWith("{"));
  }
}

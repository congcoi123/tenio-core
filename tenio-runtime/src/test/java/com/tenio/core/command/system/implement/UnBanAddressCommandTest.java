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

package com.tenio.core.command.system.implement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Collections;
import java.util.List;

import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises un ban address command behavior through {@code testGetLabel}, {@code testGetDescription}, {@code
 * testGetUsage} and related scenarios.
 */
@DisplayName("Unit Test Cases For UnBanAddressCommand")
class UnBanAddressCommandTest {

    /**
     * Creates a test instance for JUnit.
     */
    UnBanAddressCommandTest() {
    }

  private UnBanAddressCommand unBanAddressCommand;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    unBanAddressCommand = new UnBanAddressCommand();
  }

  /**
   * Tests get label.
   */
  @Test
  @DisplayName("getLabel returns 'unban'")
  void testGetLabel() {
    assertEquals("unban", unBanAddressCommand.getLabel());
  }

  /**
   * Tests getDescription returns the unban command description.
   */
  @Test
  @DisplayName("getDescription returns the unban command description")
  void testGetDescription() {
    assertEquals("Removes an IP address from the ban list",
        unBanAddressCommand.getDescription());
  }

  /**
   * Tests getUsage returns the usage pattern.
   */
  @Test
  @DisplayName("getUsage returns the usage pattern")
  void testGetUsage() {
    assertArrayEquals(new String[]{"<ip-address>"},
        unBanAddressCommand.getUsage());
  }

  /**
   * Tests isRunningBackground is false.
   */
  @Test
  @DisplayName("isRunningBackground is false")
  void testIsRunningBackgroundIsFalse() {
    assertFalse(unBanAddressCommand.isRunningBackground());
  }

  /**
   * Tests execute removes only the requested address.
   */
  @Test
  @DisplayName("execute removes only the requested address")
  void testExecuteWithAddressDoesNotThrow() {
    var filter = new DefaultConnectionFilter();
    filter.addBannedAddress("192.168.1.1");
    filter.addBannedAddress("192.168.1.2");
    new UnBanAddressCommand(() -> filter).execute(List.of("192.168.1.1"));
    assertArrayEquals(new String[]{"192.168.1.2"}, filter.getBannedAddresses());
  }

  /**
   * Tests execute with empty args does not throw.
   */
  @Test
  @DisplayName("execute with empty args does not throw")
  void testExecuteEmptyArgsDoesNotThrow() {
    assertDoesNotThrow(() -> unBanAddressCommand.execute(Collections.emptyList()));
  }
}

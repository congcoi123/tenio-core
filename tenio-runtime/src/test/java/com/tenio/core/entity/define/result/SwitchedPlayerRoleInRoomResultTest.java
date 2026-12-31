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

package com.tenio.core.entity.define.result;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * Exercises switched player role in room result behavior through {@code testValueOf}.
 */
class SwitchedPlayerRoleInRoomResultTest {

  /**
   * Creates a test instance for JUnit.
   */
  SwitchedPlayerRoleInRoomResultTest() {
  }

  /**
   * Verifies enum lookup by the declared constant name.
   */
  @Test
  void testValueOf() {
    assertArrayEquals(new SwitchedPlayerRoleInRoomResult[] {
        SwitchedPlayerRoleInRoomResult.SUCCESS,
        SwitchedPlayerRoleInRoomResult.PLAYER_NOT_IN_ROOM,
        SwitchedPlayerRoleInRoomResult.TARGET_ROLE_FULL,
        SwitchedPlayerRoleInRoomResult.TARGET_SLOT_UNAVAILABLE
    }, SwitchedPlayerRoleInRoomResult.values());
    for (SwitchedPlayerRoleInRoomResult result : SwitchedPlayerRoleInRoomResult.values()) {
      assertEquals(result, SwitchedPlayerRoleInRoomResult.valueOf(result.name()));
      assertEquals(result.name(), result.toString());
    }
  }
}

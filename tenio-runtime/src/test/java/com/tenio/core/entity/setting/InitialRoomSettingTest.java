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

package com.tenio.core.entity.setting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.setting.strategy.RoomCredentialValidatedStrategy;
import com.tenio.core.entity.setting.strategy.RoomPlayerSlotGeneratedStrategy;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomCredentialValidatedStrategy;
import com.tenio.core.entity.setting.strategy.implement.DefaultRoomPlayerSlotGeneratedStrategy;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Exercises initial room setting behavior through {@code testBuilderBuild}, {@code testBuilderNewInstance}, {@code
 * testBuilderNewInstance2} and related scenarios.
 */
class InitialRoomSettingTest {

  /** Verifies diagnostic output does not render the password. */
  @Test
  void diagnosticDescriptionOmitsPassword() {
    var setting = new InitialRoomSetting.Builder().setPassword("room-diagnostic-canary").build();
    assertFalse(setting.toString().contains("room-diagnostic-canary"));
  }

  /**
   * Creates a test instance for JUnit.
   */
  InitialRoomSettingTest() {
  }

  /**
   * Tests builder build.
   */
  @Test
  void testBuilderBuild() {
    InitialRoomSetting actualBuildResult = new InitialRoomSetting.Builder().build();
    assertEquals(0, actualBuildResult.getMaxParticipants());
    assertFalse(actualBuildResult.isActivated());
    assertEquals(RoomRemoveMode.WHEN_EMPTY, actualBuildResult.getRoomRemoveMode());
    assertNull(actualBuildResult.getRoomPlayerSlotGeneratedStrategy());
    assertNull(actualBuildResult.getRoomCredentialValidatedStrategy());
    assertEquals(0, actualBuildResult.getMaxSpectators());
    assertNull(actualBuildResult.getPassword());
    assertNull(actualBuildResult.getName());
  }

  /**
   * Tests builder new instance.
   */
  @Test
  void testBuilderNewInstance() {
    InitialRoomSetting.Builder actualNewInstanceResult = new InitialRoomSetting.Builder();
    actualNewInstanceResult.setActivated(true);
    actualNewInstanceResult.setMaxParticipants(3);
    actualNewInstanceResult.setMaxSpectators(3);
    actualNewInstanceResult.setName("Name");
    actualNewInstanceResult.setPassword("iloveyou");
    actualNewInstanceResult.setRoomRemoveMode(RoomRemoveMode.WHEN_EMPTY);
  }

  /**
   * Tests builder new Instance2.
   */
  @Test
  void testBuilderNewInstance2() {
    new InitialRoomSetting.Builder();
  }

  /**
   * Tests builder set room credential validated strategy.
   */
  @Test
  void testBuilderSetRoomCredentialValidatedStrategy() {
    InitialRoomSetting.Builder newInstanceResult = new InitialRoomSetting.Builder();
    assertSame(newInstanceResult,
        newInstanceResult.setRoomCredentialValidatedStrategy(
            RoomCredentialValidatedStrategy.class));
  }

  /**
   * Tests builder set room credential validated Strategy2.
   */
  @Test
  void testBuilderSetRoomCredentialValidatedStrategy2() {
    InitialRoomSetting.Builder newInstanceResult = new InitialRoomSetting.Builder();
    assertSame(newInstanceResult,
        newInstanceResult.setRoomCredentialValidatedStrategy(
            DefaultRoomCredentialValidatedStrategy.class));
  }

  /**
   * Tests builder set room player slot generated strategy.
   */
  @Test
  void testBuilderSetRoomPlayerSlotGeneratedStrategy() {
    InitialRoomSetting.Builder newInstanceResult = new InitialRoomSetting.Builder();
    assertSame(newInstanceResult,
        newInstanceResult.setRoomPlayerSlotGeneratedStrategy(
            RoomPlayerSlotGeneratedStrategy.class));
  }

  /**
   * Tests getters return expected values.
   */
  @Test
  void testGettersReturnExpectedValues() {
    Map<String, Object> props = Map.of("key", "value");
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setName("room1")
        .setPassword("pass")
        .setMaxParticipants(10)
        .setMaxSpectators(5)
        .setActivated(true)
        .setRoomRemoveMode(RoomRemoveMode.NEVER_REMOVE)
        .setRoomCredentialValidatedStrategy(DefaultRoomCredentialValidatedStrategy.class)
        .setRoomPlayerSlotGeneratedStrategy(DefaultRoomPlayerSlotGeneratedStrategy.class)
        .setProperties(props)
        .build();

    assertEquals("room1", setting.getName());
    assertEquals("pass", setting.getPassword());
    assertEquals(10, setting.getMaxParticipants());
    assertEquals(5, setting.getMaxSpectators());
    assertTrue(setting.isActivated());
    assertEquals(RoomRemoveMode.NEVER_REMOVE, setting.getRoomRemoveMode());
    assertNotNull(setting.getRoomCredentialValidatedStrategy());
    assertNotNull(setting.getRoomPlayerSlotGeneratedStrategy());
    assertEquals(props, setting.getProperties());
    assertNotNull(setting.toString());
    assertTrue(setting.toString().contains("room1"));
  }

  /**
   * Verifies that caching constructor metadata does not share mutable strategy instances between rooms.
   */
  @Test
  void cachedConstructorsCreateIndependentStrategies() {
    var first = new InitialRoomSetting.Builder()
        .setRoomPlayerSlotGeneratedStrategy(DefaultRoomPlayerSlotGeneratedStrategy.class).build();
    var second = new InitialRoomSetting.Builder()
        .setRoomPlayerSlotGeneratedStrategy(DefaultRoomPlayerSlotGeneratedStrategy.class).build();
    assertNotSame(first.getRoomPlayerSlotGeneratedStrategy(), second.getRoomPlayerSlotGeneratedStrategy());
    assertNull(first.getRoomCredentialValidatedStrategy());
    assertNull(second.getRoomCredentialValidatedStrategy());
  }

  /**
   * Tests build when strategies are pre set.
   */
  @Test
  void testBuildWhenStrategiesArePreSet() {
    InitialRoomSetting setting = new InitialRoomSetting.Builder()
        .setRoomCredentialValidatedStrategy(DefaultRoomCredentialValidatedStrategy.class)
        .setRoomPlayerSlotGeneratedStrategy(DefaultRoomPlayerSlotGeneratedStrategy.class)
        .build();

    assertInstanceOf(DefaultRoomCredentialValidatedStrategy.class,
        setting.getRoomCredentialValidatedStrategy());
    assertInstanceOf(DefaultRoomPlayerSlotGeneratedStrategy.class,
        setting.getRoomPlayerSlotGeneratedStrategy());
  }
}

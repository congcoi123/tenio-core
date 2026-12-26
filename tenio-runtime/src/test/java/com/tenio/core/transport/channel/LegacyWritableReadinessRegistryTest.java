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

package com.tenio.core.transport.channel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.channels.SelectionKey;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Exercises legacy writable readiness registry behavior through {@code dispatchesOnlyWritableValidExactKey}, {@code
 * doesNotDispatchNonWritableAndStaleGenerationCannotRetire}, {@code rejectsInvalidGenerationsAndDuplicateKeys}.
 */
class LegacyWritableReadinessRegistryTest {

    /**
     * Creates a test instance for JUnit.
     */
    LegacyWritableReadinessRegistryTest() {
    }

  /**
   * Tests dispatches only writable valid exact key.
   */
  @Test
  void dispatchesOnlyWritableValidExactKey() {
    SelectionKey key = mock(SelectionKey.class);
    when(key.isValid()).thenReturn(true);
    when(key.isWritable()).thenReturn(true);
    AtomicInteger calls = new AtomicInteger();
    LegacyWritableReadinessRegistry registry = new LegacyWritableReadinessRegistry();
    registry.register(key, 41, calls::incrementAndGet);

    assertTrue(registry.dispatchWritable(key));
    assertEquals(1, calls.get());
    assertTrue(registry.retire(key, 41));
    assertFalse(registry.dispatchWritable(key));
    assertEquals(0, registry.size());
  }

  /**
   * Tests does not dispatch non writable and stale generation cannot retire.
   */
  @Test
  void doesNotDispatchNonWritableAndStaleGenerationCannotRetire() {
    SelectionKey key = mock(SelectionKey.class);
    when(key.isValid()).thenReturn(true);
    when(key.isWritable()).thenReturn(false);
    AtomicInteger calls = new AtomicInteger();
    LegacyWritableReadinessRegistry registry = new LegacyWritableReadinessRegistry();
    registry.register(key, 42, calls::incrementAndGet);

    assertFalse(registry.dispatchWritable(key));
    assertFalse(registry.retire(key, 41));
    assertEquals(0, calls.get());
    assertEquals(1, registry.size());
    assertTrue(registry.retire(key, 42));
  }

  /**
   * Tests rejects invalid generations and duplicate keys.
   */
  @Test
  void rejectsInvalidGenerationsAndDuplicateKeys() {
    SelectionKey key = mock(SelectionKey.class);
    when(key.isValid()).thenReturn(true);
    LegacyWritableReadinessRegistry registry = new LegacyWritableReadinessRegistry();
    assertThrows(IllegalArgumentException.class, () -> registry.register(key, 0, () -> { }));
    registry.register(key, 1, () -> { });
    assertThrows(IllegalStateException.class, () -> registry.register(key, 2, () -> { }));
  }
}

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

package com.tenio.core.transport.binding;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises connection binding association behavior through {@code publishesPlayerIncarnation}, {@code
 * delayedOlderAssociationCannotOverwriteReplacement}, {@code staleAssociationCannotClearReplacement}.
 */
@DisplayName("Physical incarnation binding association")
class ConnectionBindingAssociationTest {

    /**
     * Creates a test instance for JUnit.
     */
    ConnectionBindingAssociationTest() {
    }

  /**
   * Tests publishes the player-scoped incarnation without replacing physical identity.
   */
  @Test
  @DisplayName("Publishes the player-scoped incarnation without replacing physical identity")
  void publishesPlayerIncarnation() {
    var binding = new ConnectionBinding();
    var registry = new PlayerIncarnationRegistry();
    var association = registry.bindExisting("player-1", registry.open("player-1"), 10L).orElseThrow();

    assertTrue(binding.incarnation().isEmpty());
    binding.associate(association);

    assertSame(association.incarnation(), binding.incarnation().orElseThrow());
    assertSame(association, binding.playerAssociation().orElseThrow());
  }

  /**
   * Tests a delayed older association cannot overwrite a newer association.
   */
  @Test
  @DisplayName("A delayed older association cannot overwrite a newer association")
  void delayedOlderAssociationCannotOverwriteReplacement() {
    var binding = new ConnectionBinding();
    var registry = new PlayerIncarnationRegistry();
    var older = registry.bindExisting("player-1", registry.open("player-1"), 10L).orElseThrow();
    var newer = registry.bindExisting("player-1", older.incarnation(), 11L).orElseThrow();

    assertTrue(binding.associate(newer));
    assertFalse(binding.associate(older));
    assertSame(newer, binding.playerAssociation().orElseThrow());
    assertSame(newer.incarnation(), binding.incarnation().orElseThrow());
  }

  /**
   * Tests a stale association cleanup cannot clear a later association.
   */
  @Test
  @DisplayName("A stale association cleanup cannot clear a later association")
  void staleAssociationCannotClearReplacement() {
    var binding = new ConnectionBinding();
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bindExisting("player-1", registry.open("player-1"), 10L).orElseThrow();
    var replacement = registry.bindExisting("player-1", first.incarnation(), 11L).orElseThrow();

    binding.associate(first);
    binding.associate(replacement);

    assertFalse(binding.clearAssociation(first));
    assertSame(replacement, binding.playerAssociation().orElseThrow());
    assertTrue(binding.clearAssociation(replacement));
    assertFalse(binding.associate(first));
    assertFalse(binding.associate(replacement));
    assertTrue(binding.incarnation().isEmpty());
  }
}

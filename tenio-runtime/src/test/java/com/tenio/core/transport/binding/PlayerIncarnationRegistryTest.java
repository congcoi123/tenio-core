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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises incarnation registry behavior through {@code keepsLogicalIdentityAcrossReplacement}, {@code
 * staleDisconnectCannotDetachReplacement}, {@code detachedIncarnationCanBeRebound} and related scenarios.
 */
@DisplayName("Logical player incarnation registry")
class PlayerIncarnationRegistryTest {

    /**
     * Creates a test instance for JUnit.
     */
    PlayerIncarnationRegistryTest() {
    }

  /**
   * Tests keeps logical identity stable when a physical connection is replaced.
   */
  @Test
  @DisplayName("Keeps logical identity stable when a physical connection is replaced")
  void keepsLogicalIdentityAcrossReplacement() {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bind("player-1", 10L);
    var second = registry.bind("player-1", 11L);

    assertSame(first.incarnation(), second.incarnation());
    assertEquals(first.incarnation().id(), second.incarnation().id());
    assertTrue(second.incarnation().id().startsWith("player:player-1:"));
    assertEquals(11L, registry.currentBinding("player-1").orElseThrow().physicalConnectionId());
    assertTrue(second.generation() > first.generation());
  }

  /**
   * Tests an old connection cannot detach its replacement.
   */
  @Test
  @DisplayName("An old connection cannot detach its replacement")
  void staleDisconnectCannotDetachReplacement() {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bind("player-1", 10L);
    var second = registry.bind("player-1", 11L);

    assertFalse(registry.unbind("player-1", first.physicalConnectionId(), first.generation()));
    assertEquals(11L, registry.currentBinding("player-1").orElseThrow().physicalConnectionId());
    assertTrue(registry.unbind("player-1", second.physicalConnectionId(), second.generation()));
    assertTrue(registry.currentBinding("player-1").isEmpty());
  }

  /**
   * Tests a detached incarnation can be rebound without changing identity.
   */
  @Test
  @DisplayName("A detached incarnation can be rebound without changing identity")
  void detachedIncarnationCanBeRebound() {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bind("player-1", 10L);
    assertTrue(registry.unbind("player-1", 10L, first.generation()));
    var replacement = registry.bind("player-1", 12L);

    assertSame(first.incarnation(), replacement.incarnation());
    assertTrue(replacement.generation() > first.generation());
  }

  /**
   * Tests recovery transitions are explicit and can be aborted.
   */
  @Test
  @DisplayName("Recovery transitions are explicit and can be aborted")
  void recoveryStateTransitionsAreFencedByRegistryLifecycle() {
    var registry = new PlayerIncarnationRegistry();
    var binding = registry.bind("player-1", 10L);
    var incarnation = binding.incarnation();

    var firstClaim = registry.claimRecovery("player-1").orElseThrow();
    assertEquals(PlayerIncarnation.State.RECOVERING, incarnation.state());
    assertTrue(registry.claimRecovery("player-1").isEmpty());
    assertTrue(registry.abortRecovery(firstClaim));
    assertEquals(PlayerIncarnation.State.ACTIVE, incarnation.state());
    var secondClaim = registry.claimRecovery("player-1").orElseThrow();
    assertTrue(registry.finishRecovery(secondClaim));
    assertEquals(PlayerIncarnation.State.ACTIVE, incarnation.state());
  }

  /**
   * Tests physical replacement preserves an in-flight logical recovery.
   */
  @Test
  @DisplayName("Physical replacement preserves an in-flight logical recovery")
  void replacementPreservesRecoveryState() {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bind("player-1", 10L);
    var claim = registry.claimRecovery("player-1").orElseThrow();

    var replacement = registry.bind("player-1", 11L);

    assertSame(first.incarnation(), replacement.incarnation());
    assertEquals(PlayerIncarnation.State.RECOVERING, replacement.incarnation().state());
    assertTrue(registry.finishRecovery(claim));
    assertEquals(PlayerIncarnation.State.ACTIVE, replacement.incarnation().state());
    assertFalse(registry.unbind("player-1", first.physicalConnectionId(), first.generation()));
  }

  /**
   * Tests permanent close prevents a late recovery completion.
   */
  @Test
  @DisplayName("Permanent close prevents a late recovery completion")
  void closeFencesLateRecoveryCompletion() {
    var registry = new PlayerIncarnationRegistry();
    var binding = registry.bind("player-1", 10L);

    var claim = registry.claimRecovery("player-1").orElseThrow();
    assertTrue(registry.unbind("player-1", 10L, binding.generation()));
    assertTrue(registry.close("player-1"));
    assertFalse(registry.finishRecovery(claim));
    assertEquals(PlayerIncarnation.State.CLOSED, binding.incarnation().state());
  }

  /**
   * Tests a permanently closed incarnation is recreated on a later bind.
   */
  @Test
  @DisplayName("A permanently closed incarnation is recreated on a later bind")
  void closedIncarnationIsNotReused() {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bind("player-1", 10L);
    assertTrue(registry.unbind("player-1", 10L, first.generation()));
    assertTrue(registry.close("player-1"));
    var replacement = registry.bind("player-1", 12L);

    assertNotSame(first.incarnation(), replacement.incarnation());
    assertEquals(PlayerIncarnation.State.CLOSED, first.incarnation().state());
    assertEquals(PlayerIncarnation.State.ACTIVE, replacement.incarnation().state());
  }

  /**
   * Tests a stale recovery claim cannot complete a later incarnation incarnation.
   */
  @Test
  @DisplayName("A stale recovery claim cannot complete a later incarnation incarnation")
  void staleRecoveryClaimCannotCompleteRecreatedIncarnation() {
    var registry = new PlayerIncarnationRegistry();
    var firstPhysical = registry.bind("player-1", 10L);
    var oldClaim = registry.claimRecovery("player-1").orElseThrow();

    assertTrue(registry.unbind("player-1", 10L, firstPhysical.generation()));
    assertTrue(registry.close("player-1"));

    var replacement = registry.bind("player-1", 11L);
    var newClaim = registry.claimRecovery("player-1").orElseThrow();

    assertNotSame(oldClaim.incarnation(), newClaim.incarnation());
    assertNotEquals(oldClaim.incarnation().id(), newClaim.incarnation().id());
    assertFalse(registry.finishRecovery(oldClaim));
    assertEquals(PlayerIncarnation.State.RECOVERING, replacement.incarnation().state());
    assertTrue(registry.finishRecovery(newClaim));
    assertEquals(PlayerIncarnation.State.ACTIVE, replacement.incarnation().state());
  }

  /**
   * Tests a recovery claim remains valid across physical replacement.
   */
  @Test
  @DisplayName("A recovery claim remains valid across physical replacement")
  void recoveryClaimSurvivesPhysicalReplacement() {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bind("player-1", 10L);
    var claim = registry.claimRecovery("player-1").orElseThrow();

    var replacement = registry.bind("player-1", 11L);

    assertSame(first.incarnation(), replacement.incarnation());
    assertTrue(registry.finishRecovery(claim));
    assertEquals(PlayerIncarnation.State.ACTIVE, replacement.incarnation().state());
  }

  /**
   * Tests a superseded recovery claim cannot finish a newer recovery attempt.
   */
  @Test
  @DisplayName("A superseded recovery claim cannot finish a newer recovery attempt")
  void supersededRecoveryClaimCannotFinishNewerAttempt() {
    var registry = new PlayerIncarnationRegistry();
    registry.bind("player-1", 10L);
    var firstClaim = registry.claimRecovery("player-1").orElseThrow();
    assertTrue(registry.finishRecovery(firstClaim));

    var secondClaim = registry.claimRecovery("player-1").orElseThrow();
    assertFalse(registry.abortRecovery(firstClaim));
    assertEquals(PlayerIncarnation.State.RECOVERING, secondClaim.incarnation().state());
    assertTrue(registry.finishRecovery(secondClaim));
  }
}

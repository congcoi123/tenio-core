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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.entity.internal.PlayerIncarnationRegistry;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Deterministic start-barrier tests for lifecycle operations that may race in production. */
@DisplayName("Logical player incarnation lifecycle concurrency")
class PlayerIncarnationConcurrencyTest {

    /**
     * Creates a test instance for JUnit.
     */
    PlayerIncarnationConcurrencyTest() {
    }

  /**
   * Identity used by the concurrent incarnation fixture.
   */
  private static final String PLAYER_ID = "concurrent-player";
  /**
   * Maximum fixture operation wait in seconds.
   */
  private static final long TIMEOUT_SECONDS = 5;

  /**
   * Tests association racing stale cleanup never clears the replacement association.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Association racing stale cleanup never clears the replacement association")
  void associationVersusClose() throws Exception {
    var registry = new PlayerIncarnationRegistry();
    var oldAssociation = registry.bindExisting(PLAYER_ID, registry.open(PLAYER_ID), 1L).orElseThrow();
    var newAssociation = registry.bindExisting(PLAYER_ID, oldAssociation.incarnation(), 2L).orElseThrow();
    var physical = new ConnectionBinding();
    physical.associate(oldAssociation);

    race(() -> physical.associate(newAssociation),
        () -> physical.clearAssociation(oldAssociation));

    assertSame(newAssociation, physical.playerAssociation().orElseThrow());
  }

  /**
   * Tests replacement racing old disconnect preserves the replacement generation.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Replacement racing old disconnect preserves the replacement generation")
  void replacementVersusOldClose() throws Exception {
    var registry = new PlayerIncarnationRegistry();
    var first = registry.bindExisting(PLAYER_ID, registry.open(PLAYER_ID), 1L).orElseThrow();
    var replacement = new AtomicReference<PlayerIncarnationRegistry.Binding>();

    race(() -> replacement.set(registry.bindExisting(PLAYER_ID, first.incarnation(), 2L).orElseThrow()),
        () -> registry.unbind(first));

    var current = registry.currentBinding(PLAYER_ID).orElseThrow();
    assertNotNull(replacement.get());
    assertSame(first.incarnation(), current.incarnation());
    assertTrue(current.physicalConnectionId() == 2L);
    assertFalse(registry.unbind(first));
  }

  /**
   * Tests recovery completion racing permanent close cannot resurrect a closed incarnation.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Recovery completion racing permanent close cannot resurrect a closed incarnation")
  void recoveryVersusClose() throws Exception {
    var registry = new PlayerIncarnationRegistry();
    var physical = registry.bindExisting(PLAYER_ID, registry.open(PLAYER_ID), 1L).orElseThrow();
    var claim = registry.claimRecovery(PLAYER_ID, physical.incarnation()).orElseThrow();
    assertTrue(registry.unbind(physical));

    race(() -> registry.finishRecovery(claim), () -> registry.close(PLAYER_ID, physical.incarnation()));

    assertTrue(registry.find(PLAYER_ID).isEmpty());
    assertTrue(physical.incarnation().state() == PlayerIncarnation.State.CLOSED);
    assertFalse(registry.finishRecovery(claim));
  }

  /**
   * Tests logout racing rebind leaves either a live new binding or a completed logout.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Logout racing rebind leaves either a live new binding or a completed logout")
  void logoutVersusRebind() throws Exception {
    var registry = new PlayerIncarnationRegistry();
    var initial = registry.bindExisting(PLAYER_ID, registry.open(PLAYER_ID), 1L).orElseThrow();
    assertTrue(registry.unbind(initial));
    var rebound = new AtomicReference<PlayerIncarnationRegistry.Binding>();

    race(() -> rebound.set(registry.bindExisting(PLAYER_ID, initial.incarnation(), 2L).orElse(null)),
        () -> registry.close(PLAYER_ID, initial.incarnation()));

    var current = registry.currentBinding(PLAYER_ID);
    if (current.isPresent()) {
      assertNotNull(rebound.get());
      assertSame(initial.incarnation(), current.orElseThrow().incarnation());
      assertSame(rebound.get(), current.orElseThrow());
      assertTrue(current.orElseThrow().incarnation().state() == PlayerIncarnation.State.ACTIVE);
    } else {
      assertTrue(initial.incarnation().state() == PlayerIncarnation.State.CLOSED);
    }
  }

  private static void race(Runnable first, Runnable second) throws Exception {
    var barrier = new CyclicBarrier(3);
    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      Future<?> firstFuture = executor.submit(() -> awaitAndRun(barrier, first));
      Future<?> secondFuture = executor.submit(() -> awaitAndRun(barrier, second));
      barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
      firstFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
      secondFuture.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }
  }

  private static void awaitAndRun(CyclicBarrier barrier, Runnable action) {
    try {
      barrier.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
      action.run();
    } catch (Exception exception) {
      throw new IllegalStateException("Lifecycle race failed", exception);
    }
  }
}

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

package com.tenio.core.event;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.entity.manager.implement.PlayerManagerImpl;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.AddedDuplicatedPlayerException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises event manager behavior through {@code hasTEventSubscribeShouldReturnTrue}, {@code
 * getCCUEventShouldReturnTrueResult}, {@code clearAllTEventShouldReturnZero} and related scenarios.
 */
class EventManagerTest {

    /**
     * Creates a test instance for JUnit.
     */
    EventManagerTest() {
    }

  private EventManager eventManager;
  private PlayerManager playerManager;
  private int testCCU;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  public void initialize() {
    eventManager = EventManager.newInstance();
    playerManager = PlayerManagerImpl.newInstance(eventManager);

    // Create new player
    var player = DefaultPlayer.newInstance("kong");
    try {
      playerManager.addPlayer(player);
    } catch (AddedDuplicatedPlayerException exception) {
      exception.printStackTrace();
    }

    // Handle events
    eventManager.on(ServerEvent.FETCHED_CCU_INFO, params -> {
      testCCU = (int) params[0];
      return null;
    });

    // Start to subscribe
    eventManager.subscribe();

    // Make events listener
    eventManager.emit(ServerEvent.FETCHED_CCU_INFO, playerManager.getSnapshotPlayerCount());

  }

  /**
   * Releases resources allocated by the test.
   */
  @AfterEach
  public void tearDown() {
    playerManager.clear();
    eventManager.clear();
  }

  /**
   * Tests has T event subscribe should return true.
   */
  @Test
  public void hasTEventSubscribeShouldReturnTrue() {
    Assertions.assertTrue(eventManager.hasSubscriber(ServerEvent.FETCHED_CCU_INFO));
  }

  /**
   * Tests get CCU event should return true result.
   */
  @Test
  public void getCCUEventShouldReturnTrueResult() {
    assertAll("CCU", () -> assertEquals(1, testCCU));
  }

  /**
   * Tests clear all T event should return zero.
   */
  @Test
  public void clearAllTEventShouldReturnZero() {
    eventManager.clear();

    Assertions.assertFalse(eventManager.hasSubscriber(ServerEvent.FETCHED_CCU_INFO));
  }

  /**
   * Tests emit tracing event covers branch.
   */
  @Test
  public void emitTracingEventCoversBranch() {
    // CONNECTION_READ_MESSAGE is a tracing event — hits the isEventForTracing(true) branch
    eventManager.on(ServerEvent.CONNECTION_READ_MESSAGE, params -> null);
    eventManager.subscribe();
    Assertions.assertDoesNotThrow(
        () -> eventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, new Object()));
  }

  /**
   * Tests subscribe duplicated event covers has subscriber branch.
   */
  @Test
  public void subscribeDuplicatedEventCoversHasSubscriberBranch() {
    // Subscribing to the same event twice triggers the hasSubscriber(true) branch
    eventManager.on(ServerEvent.FETCHED_CCU_INFO, params -> null);
    Assertions.assertDoesNotThrow(
        () -> eventManager.on(ServerEvent.FETCHED_CCU_INFO, params -> null));
  }

  /**
   * Tests subscribe with no events covers empty branch.
   */
  @Test
  public void subscribeWithNoEventsCoversEmptyBranch() {
    // subscribe() on a fresh EventManager with no subscribers → events.isEmpty() = true
    EventManager emptyManager = EventManager.newInstance();
    Assertions.assertDoesNotThrow(emptyManager::subscribe);
  }

  /**
   * Tests emit non tracing event covers debug branch.
   */
  @Test
  public void emitNonTracingEventCoversDebugBranch() {
    // FETCHED_CCU_INFO is a non-tracing event → hits the else branch in emit()
    Assertions.assertDoesNotThrow(
        () -> eventManager.emit(ServerEvent.FETCHED_CCU_INFO, 0));
  }
}

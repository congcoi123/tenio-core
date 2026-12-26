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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.channels.SelectionKey;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Integration coverage for selector readiness, bounded scheduling and lifecycle retirement. */
class LegacyWritableRetryPipelineTest {

    /**
     * Creates a test instance for JUnit.
     */
    LegacyWritableRetryPipelineTest() {
    }

  /**
   * Tests full scheduler recovers when level triggered writable readiness is dispatched again.
   */
  @Test
  void fullSchedulerRecoversWhenLevelTriggeredWritableReadinessIsDispatchedAgain() {
    SelectionKey occupyingKey = writableKey();
    SelectionKey backpressuredKey = writableKey();
    AtomicInteger occupyingWork = new AtomicInteger();
    AtomicInteger retriedWork = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(1);
    LegacyWritableReadinessRegistry readiness = new LegacyWritableReadinessRegistry();
    scheduler.register(occupyingKey, 1, occupyingWork::incrementAndGet);
    scheduler.register(backpressuredKey, 2, retriedWork::incrementAndGet);
    readiness.register(occupyingKey, 1,
        () -> scheduler.signal(occupyingKey, 1));
    readiness.register(backpressuredKey, 2,
        () -> scheduler.signal(backpressuredKey, 2));

    assertTrue(readiness.dispatchWritable(occupyingKey));
    assertEquals(1, scheduler.pendingCount());
    assertTrue(readiness.dispatchWritable(backpressuredKey));
    assertEquals(1, scheduler.pendingCount(), "full must not overrun bounded capacity");
    assertEquals(0, retriedWork.get());

    assertTrue(scheduler.dispatchOne());
    assertEquals(1, occupyingWork.get());
    assertTrue(readiness.dispatchWritable(backpressuredKey),
        "level-triggered writable readiness can signal again after capacity recovers");
    assertTrue(scheduler.dispatchOne());
    assertEquals(1, retriedWork.get());
    assertEquals(0, scheduler.pendingCount());
  }

  /**
   * Tests retirement drops queued retry and prevents old generation from reaching replacement.
   */
  @Test
  void retirementDropsQueuedRetryAndPreventsOldGenerationFromReachingReplacement() {
    SelectionKey key = writableKey();
    AtomicInteger oldWork = new AtomicInteger();
    AtomicInteger newWork = new AtomicInteger();
    LegacyWritableRetryScheduler scheduler = new LegacyWritableRetryScheduler(2);
    LegacyWritableReadinessRegistry readiness = new LegacyWritableReadinessRegistry();
    scheduler.register(key, 9, oldWork::incrementAndGet);
    readiness.register(key, 9, () -> scheduler.signal(key, 9));

    assertTrue(readiness.dispatchWritable(key));
    assertEquals(1, scheduler.pendingCount());
    assertTrue(readiness.retire(key, 9));
    assertTrue(scheduler.retire(key, 9));
    scheduler.register(key, 10, newWork::incrementAndGet);
    readiness.register(key, 10, () -> scheduler.signal(key, 10));

    assertTrue(scheduler.dispatchOne());
    assertEquals(0, oldWork.get());
    assertEquals(0, newWork.get());
    assertTrue(readiness.dispatchWritable(key),
        "replacement registration should receive writable readiness");
    assertTrue(scheduler.dispatchOne());
    assertEquals(0, oldWork.get());
    assertEquals(1, newWork.get());
  }

  private SelectionKey writableKey() {
    SelectionKey key = mock(SelectionKey.class);
    when(key.isValid()).thenReturn(true);
    when(key.isWritable()).thenReturn(true);
    return key;
  }
}

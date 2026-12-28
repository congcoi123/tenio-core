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

package com.tenio.core.network.entity.outbound.packet.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.admin.OperationalHistory;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue.Admission;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises outbound queue impl behavior through {@code testNewInstance}, {@code testGetPercentageUsed}, {@code
 * testGetPercentageUsed2} and related scenarios.
 */
class OutboundQueueImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    OutboundQueueImplTest() {
    }

  private OutboundQueueImpl queue;
  private OutboundQueuePolicy policy;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    queue = OutboundQueueImpl.newInstance();
    policy = mock(OutboundQueuePolicy.class);
    when(policy.applyPolicy(any(), any(), anyBoolean())).thenReturn(Decision.ACCEPT);
    queue.configureMaxSize(10);
    queue.configureOutboundQueuePolicy(policy);
  }

  /**
   * Verifies that the factory creates an instance.
   */
  @Test
  void testNewInstance() {
    OutboundQueueImpl actualNewInstanceResult = OutboundQueueImpl.newInstance();
    actualNewInstanceResult.configureMaxSize(3);
    actualNewInstanceResult.configureOutboundQueuePolicy((queue, packet, capacityExceeded) -> Decision.ACCEPT);
    assertEquals(0, actualNewInstanceResult.getSnapshotSize());
  }

  /**
   * Tests get percentage used.
   */
  @Test
  void testGetPercentageUsed() {
    assertEquals(0.0f, OutboundQueueImpl.newInstance().getPercentageUsed());
  }

  /**
   * Tests get percentage Used2.
   */
  @Test
  void testGetPercentageUsed2() {
    OutboundQueueImpl newInstanceResult = OutboundQueueImpl.newInstance();
    newInstanceResult.configureMaxSize(3);
    assertEquals(0.0f, newInstanceResult.getPercentageUsed());
  }

  /**
   * Tests clear.
   */
  @Test
  void testClear() {
    OutboundQueueImpl newInstanceResult = OutboundQueueImpl.newInstance();
    newInstanceResult.clear();
    assertEquals("OutboundQueue{outboundQueuePolicyType=null, maxSize=0, snapshotSize=0}", newInstanceResult.toString());
    assertTrue(newInstanceResult.isSnapshotEmpty());
  }

  /**
   * Tests is snapshot empty on new queue.
   */
  @Test
  void testIsSnapshotEmptyOnNewQueue() {
    assertTrue(queue.isSnapshotEmpty());
  }

  /**
   * Tests peek on empty queue returns null.
   */
  @Test
  void testPeekOnEmptyQueueReturnsNull() {
    assertNull(queue.peek());
  }

  /**
   * Tests take on empty queue returns null.
   */
  @Test
  void testTakeOnEmptyQueueReturnsNull() {
    assertNull(queue.take());
  }

  /**
   * Tests claim retains packet until acknowledged.
   */
  @Test
  void claimRetainsPacketUntilAcknowledged() {
    Packet packet = mock(Packet.class);
    queue.put(packet);

    assertSame(packet, queue.claim());
    assertNull(queue.claim());
    assertNull(queue.take());
    assertEquals(1, queue.getSize());

    assertTrue(queue.acknowledge(packet));
    assertFalse(queue.acknowledge(packet));
    assertEquals(0, queue.getSize());
  }

  /**
   * Tests release keeps packet queued for retry.
   */
  @Test
  void releaseKeepsPacketQueuedForRetry() {
    Packet packet = mock(Packet.class);
    queue.put(packet);

    assertSame(packet, queue.claim());
    assertTrue(queue.release(packet));
    assertFalse(queue.release(packet));
    assertSame(packet, queue.claim());
    assertTrue(queue.acknowledge(packet));
  }

  /**
   * Tests claim cannot acknowledge different packet.
   */
  @Test
  void claimCannotAcknowledgeDifferentPacket() {
    Packet packet = mock(Packet.class);
    Packet other = mock(Packet.class);
    queue.put(packet);

    assertSame(packet, queue.claim());
    assertFalse(queue.acknowledge(other));
    assertFalse(queue.release(other));
    assertEquals(1, queue.getSize());
    assertTrue(queue.release(packet));
  }

  /**
   * Tests put then peek returns same packet.
   */
  @Test
  void testPutThenPeekReturnsSamePacket() {
    Packet packet = mock(Packet.class);
    queue.put(packet);
    assertEquals(packet, queue.peek());
    // peek does not remove
    assertEquals(1, queue.getSnapshotSize());
  }

  /**
   * Tests put then take returns same packet.
   */
  @Test
  void testPutThenTakeReturnsSamePacket() {
    Packet packet = mock(Packet.class);
    queue.put(packet);
    assertEquals(packet, queue.take());
    // take removes from queue
    assertTrue(queue.isSnapshotEmpty());
  }

  /**
   * Tests is snapshot empty false after put.
   */
  @Test
  void testIsSnapshotEmptyFalseAfterPut() {
    queue.put(mock(Packet.class));
    assertFalse(queue.isSnapshotEmpty());
  }

  /**
   * Tests is snapshot full when size equals max size.
   */
  @Test
  void testIsSnapshotFullWhenSizeEqualsMaxSize() {
    OutboundQueueImpl q = OutboundQueueImpl.newInstance();
    q.configureMaxSize(1);
    q.configureOutboundQueuePolicy((queue, packet, capacityExceeded) -> Decision.ACCEPT);
    q.put(mock(Packet.class));
    assertTrue(q.isSnapshotFull());
    assertEquals(Admission.DROPPED, q.putWithDelivery(mock(Packet.class)));
    assertEquals(1, q.getSize());
  }

  /**
   * Tests get percentage used after put.
   */
  @Test
  void testGetPercentageUsedAfterPut() {
    // maxSize=10, 1 packet → 10%
    queue.put(mock(Packet.class));
    assertEquals(10.0f, queue.getPercentageUsed(), 0.01f);
  }

  /**
   * Tests clear after put empties queue.
   */
  @Test
  void testClearAfterPutEmptiesQueue() {
    queue.put(mock(Packet.class));
    queue.put(mock(Packet.class));
    queue.clear();
    assertTrue(queue.isSnapshotEmpty());
    assertEquals(0, queue.getSnapshotSize());
  }

  /**
   * Tests put invokes policy apply policy.
   */
  @Test
  void testPutInvokesPolicyApplyPolicy() {
    Packet packet = mock(Packet.class);
    queue.put(packet);
    verify(policy).applyPolicy(queue, packet, false);
  }

  /**
   * Tests get snapshot size reflects queue snapshot size.
   */
  @Test
  void testGetSnapshotSizeReflectsQueueSnapshotSize() {
    assertEquals(0, queue.getSnapshotSize());
    queue.put(mock(Packet.class));
    assertEquals(1, queue.getSnapshotSize());
    queue.put(mock(Packet.class));
    assertEquals(2, queue.getSnapshotSize());
    queue.take();
    assertEquals(1, queue.getSnapshotSize());
  }

  /**
   * Tests records pressure transitions and distinguishes full queues.
   */
  @Test
  void recordsPressureTransitionsAndDistinguishesFullQueues() {
    var history = new OperationalHistory(4);
    queue.enableMonitoring(history, 7, "STREAM");
    queue.configureMaxSize(2);
    var packet = mock(Packet.class);
    queue.put(packet);
    queue.put(packet);
    assertEquals(Admission.DROPPED, queue.putWithDelivery(packet));
    queue.take();
    assertEquals(2, queue.statistics().highWater());
    assertEquals(1, queue.statistics().fullDrops());
    assertEquals(0, queue.statistics().policyDrops());
    assertEquals(2, history.snapshot().size());
    assertEquals("PRESSURE_START", history.snapshot().getFirst().kind().name());
    assertEquals("PRESSURE_END", history.snapshot().getLast().kind().name());
  }

  /**
   * Tests history only records pressure without collecting diagnostics.
   */
  @Test
  void historyOnlyRecordsPressureWithoutCollectingDiagnostics() {
    try (var history = new OperationalHistory(4)) {
      queue.enableMonitoring(false, history, 7, "STREAM");
      queue.configureMaxSize(1);
      var packet = mock(Packet.class);
      queue.put(packet);
      assertEquals(Admission.DROPPED, queue.putWithDelivery(packet));
      queue.take();
      var stats = queue.statistics();
      assertEquals(-1, stats.highWater());
      assertEquals(-1, stats.fullDrops());
      assertEquals(-1, stats.policyDrops());
      assertEquals(2, history.snapshot().size());
    }
  }

  /**
   * Tests unmonitored queue does not collect high water.
   */
  @Test
  void unmonitoredQueueDoesNotCollectHighWater() {
    queue.put(mock(Packet.class));
    assertEquals(-1, queue.statistics().highWater());
  }
}

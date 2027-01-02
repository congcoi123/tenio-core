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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue.Admission;
import com.tenio.core.network.entity.outbound.packet.OutboundQueueBudget;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Checks exact shared outbound admission and release across separate connection queues. */
class OutboundQueueBudgetTest {

    /** Maximum fixture wait for bounded concurrent work to complete. */
    private static final long LATCH_WAIT_SECONDS = 5;

    private static OutboundQueue queue(OutboundQueueBudget budget) {
        var queue = new OutboundQueue(budget);
        queue.configureMaxSize(0);
        queue.configureOutboundQueuePolicy((view, packet, full) -> Decision.ACCEPT);
        return queue;
    }

    /** The shared cap includes claimed packets until successful acknowledgement. */
    @Test
    void sharedCapacityIncludesInFlightHeadAndReleasesOnRetirement() {
        long charge = OutboundQueueBudget.packetCharge(4);
        var budget = new OutboundQueueBudget(charge);
        var first = queue(budget);
        var second = queue(budget);
        var packet = DeliveryPolicyTest.packet(4, null);
        assertEquals(Admission.ENQUEUED, first.put(packet));
        assertSame(packet, first.claim());
        assertEquals(charge, budget.usedBytes());
        assertEquals(Admission.DROPPED, second.put(packet));
        assertTrue(first.acknowledge(packet));
        assertEquals(0, budget.usedBytes());
        assertEquals(Admission.ENQUEUED, second.put(packet));
        second.retire();
        second.retire();
        assertEquals(0, budget.usedBytes());
        assertEquals(Admission.DROPPED, second.put(packet));
        assertEquals(0, budget.usedBytes());
    }

    /** Failed replacement does not free its old charge; smaller replacement releases only the delta. */
    @Test
    void replacementKeepsOriginalUntilSuccessfulAdmission() {
        var budget = new OutboundQueueBudget(OutboundQueueBudget.packetCharge(4));
        var queue = queue(budget);
        var options = DeliveryOptions.replaceable("state", Duration.ZERO);
        var old = DeliveryPolicyTest.packet(4, options);
        assertEquals(Admission.ENQUEUED, queue.put(old));
        assertEquals(Admission.DROPPED, queue.put(DeliveryPolicyTest.packet(5, options)));
        assertSame(old, queue.peek());
        // Take the claimed entry and recreate it before replacement.
        assertSame(old, queue.take());
        assertEquals(Admission.ENQUEUED, queue.put(old));
        var replacement = DeliveryPolicyTest.packet(1, options);
        assertEquals(Admission.ENQUEUED, queue.put(replacement));
        assertEquals(OutboundQueueBudget.packetCharge(1), budget.usedBytes());
        assertSame(replacement, queue.take());
        assertEquals(0, budget.usedBytes());
    }

    /** A zero-length packet consumes entry overhead; discarding pending work retains only the lease. */
    @Test
    void pendingDiscardAndZeroLengthPacketsAreCharged() {
        long charge = OutboundQueueBudget.packetCharge(0);
        var budget = new OutboundQueueBudget(2 * charge);
        var queue = queue(budget);
        var first = DeliveryPolicyTest.packet(0, null);
        assertEquals(Admission.ENQUEUED, queue.put(first));
        assertEquals(Admission.ENQUEUED, queue.put(DeliveryPolicyTest.packet(0, null)));
        assertEquals(Admission.DROPPED, queue.put(DeliveryPolicyTest.packet(0, null)));
        assertSame(first, queue.claim());
        queue.discardPending();
        assertEquals(charge, budget.usedBytes());
        assertTrue(queue.acknowledge(first));
        assertEquals(0, budget.usedBytes());
    }

    /** Independent queues racing for the last charge admit exactly one packet. */
    @Test
    void simultaneousAdmissionDoesNotExceedSharedCapacity() throws Exception {
        var budget = new OutboundQueueBudget(OutboundQueueBudget.packetCharge(4));
        var first = queue(budget);
        var second = queue(budget);
        var ready = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> {
                ready.await();
                return first.put(DeliveryPolicyTest.packet(4, null));
            });
            var b = pool.submit(() -> {
                ready.await();
                return second.put(DeliveryPolicyTest.packet(4, null));
            });
            ready.countDown();
            assertTrue(a.get() != b.get());
        }
        assertEquals(budget.capacityBytes(), budget.usedBytes());
        first.clear();
        second.clear();
        assertEquals(0, budget.usedBytes());
    }

    /** A competing queue sees an atomic reservation before the first policy callback returns. */
    @Test
    void sharedPressureKeepsDatagramRejectionSilent() throws Exception {
        for (boolean enhanced : new boolean[] {false, true}) {
            var budget = new OutboundQueueBudget(OutboundQueueBudget.packetCharge(1));
            var holder = queue(budget);
            var contender = queue(budget);
            contender.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            holder.configureOutboundQueuePolicy((view, packet, full) -> {
                entered.countDown();
                try {
                    assertTrue(release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(stopped);
                }
                return Decision.ACCEPT;
            });
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var held = pool.submit(() -> holder.put(DeliveryPolicyTest.packet(1, null)));
                try {
                    assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
                    var data = DeliveryPolicyTest.packet(1,
                            enhanced ? DeliveryOptions.replaceable("state", Duration.ZERO) : null);
                    data.setTransportKind(TransportKind.DATAGRAM);
                    assertEquals(Admission.SILENTLY_DROPPED, contender.put(data));
                    assertEquals(Admission.DROPPED, contender.put(DeliveryPolicyTest.packet(1, null)));
                } finally {
                    release.countDown();
                }
                assertEquals(Admission.ENQUEUED, held.get(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
            }
            holder.clear();
            assertEquals(0, budget.usedBytes());
        }
    }

    /** Exceptional policy rejection releases a provisional reservation without changing the queue. */
    @Test
    void policyFailureReleasesProvisionalReservation() {
        var budget = new OutboundQueueBudget(OutboundQueueBudget.packetCharge(4));
        var queue = queue(budget);
        queue.configureOutboundQueuePolicy((view, packet, full) -> { throw new IllegalStateException(); });
        assertThrows(IllegalStateException.class, () -> queue.put(DeliveryPolicyTest.packet(4, null)));
        assertEquals(0, budget.usedBytes());
        queue.configureOutboundQueuePolicy((view, packet, full) -> null);
        assertThrows(NullPointerException.class, () -> queue.put(DeliveryPolicyTest.packet(4, null)));
        assertEquals(0, budget.usedBytes());
    }
}

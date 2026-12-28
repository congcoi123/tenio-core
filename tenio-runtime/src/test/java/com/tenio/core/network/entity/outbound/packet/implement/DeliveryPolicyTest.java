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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import java.time.Duration;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Exercises delivery policy behavior through {@code replaceableUpdateCanReplaceAtCapacityButImportantOrderIsKept},
 * {@code writerClaimedAndFinalPacketsCannotBeReplaced}, {@code expiryCannotRemoveClaimedOrFragmentedPackets} and
 * related scenarios.
 */
class DeliveryPolicyTest {

    /**
     * Creates a test instance for JUnit.
     */
    DeliveryPolicyTest() {
    }

    /**
     * Supplies queue for the fixture.
     *
     * @param size fixture size
     * @return the outbound queue impl supplied by the fixture
     */
    static OutboundQueueImpl queue(int size) {
        var q = OutboundQueueImpl.newInstance();
        q.configureMaxSize(size);
        q.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
        q.enableMonitoring(null, 1, "STREAM");
        return q;
    }

    /**
     * Supplies packet for the fixture.
     *
     * @param bytes fixture bytes
     * @param options fixture options
     * @return the packet supplied by the fixture
     */
    static Packet packet(int bytes, DeliveryOptions options) {
        var packet = PacketImpl.newInstance();
        packet.setData(new byte[bytes]);
        packet.setDeliveryOptions(options);
        return packet;
    }

    /**
     * Tests replaceable update can replace at capacity but important order is kept.
     */
    @Test
    void replaceableUpdateCanReplaceAtCapacityButImportantOrderIsKept() {
        var q = queue(2);
        var event = packet(2, DeliveryOptions.important());
        var old = packet(3, DeliveryOptions.replaceable("position:1", Duration.ZERO));
        var newest = packet(5, DeliveryOptions.replaceable("position:1", Duration.ZERO));
        q.put(event);
        q.put(old);
        q.put(newest);
        assertEquals(2, q.getSize());
        assertSame(event, q.take());
        assertSame(newest, q.take());
        assertEquals(1, q.deliveryStatistics().replaced());
        assertEquals(0, q.deliveryStatistics().queuedBytes());
    }

    /**
     * Tests writer claimed and final packets cannot be replaced.
     */
    @Test
    void writerClaimedAndFinalPacketsCannotBeReplaced() {
        var q = queue(1);
        var first = packet(3, DeliveryOptions.replaceable("position:1", Duration.ZERO));
        q.put(first);
        assertSame(first, q.peek());
        assertEquals(
                OutboundQueue.Admission.DROPPED,
                q.putWithDelivery(packet(4, DeliveryOptions.replaceable("position:1", Duration.ZERO)))
        );
        assertSame(first, q.take());
        first = packet(3, DeliveryOptions.replaceable("position:1", Duration.ZERO));
        first.setMarkedAsLast(true);
        q.put(first);
        assertEquals(
                OutboundQueue.Admission.DROPPED,
                q.putWithDelivery(packet(4, DeliveryOptions.replaceable("position:1", Duration.ZERO)))
        );
    }

    /**
     * Tests expiry cannot remove claimed or fragmented packets.
     */
    @Test
    void expiryCannotRemoveClaimedOrFragmentedPackets() {
        var q = queue(2);
        Packet claimed = spy(packet(2, DeliveryOptions.bestEffort(Duration.ZERO)));
        q.put(claimed);
        q.peek();
        doReturn(1L).when(claimed).getDeliveryDeadlineNanos();
        assertSame(claimed, q.peek());
        assertSame(claimed, q.take());
        var fragmented = spy(packet(2, DeliveryOptions.bestEffort(Duration.ZERO)));
        fragmented.setFragmentBuffer(new byte[]{1});
        q.put(fragmented);
        doReturn(1L).when(fragmented).getDeliveryDeadlineNanos();
        assertSame(fragmented, q.peek());
    }

    /**
     * Tests removes expired unclaimed packets and counts the reason.
     */
    @Test
    void removesExpiredUnclaimedPacketsAndCountsTheReason() {
        var q = queue(2);
        Packet expiring = spy(packet(2, DeliveryOptions.bestEffort(Duration.ZERO)));
        q.put(expiring);
        doReturn(1L).when(expiring).getDeliveryDeadlineNanos();
        assertNull(q.peek());
        assertEquals(0, q.getSize());
        assertEquals(1, q.deliveryStatistics().expired());
    }

    /**
     * Tests byte bounds and best effort admission are independent of packet capacity.
     */
    @Test
    void byteBoundsAndBestEffortAdmissionAreIndependentOfPacketCapacity() {
        var q = queue(10);
        q.configureDeliveryByteLimit(5);
        q.put(packet(4, null));
        q.put(packet(2, DeliveryOptions.bestEffort(Duration.ZERO)));
        assertEquals(1, q.getSize());
        assertEquals(1, q.deliveryStatistics().bestEffortDrops());
        assertEquals(OutboundQueue.Admission.DROPPED, q.putWithDelivery(packet(2, DeliveryOptions.important())));
        q.take();
        assertEquals(0, q.deliveryStatistics().queuedBytes());
    }

    /**
     * Tests failed replacement leaves original packet in its original position.
     */
    @Test
    void failedReplacementLeavesOriginalPacketInItsOriginalPosition() {
        var q = queue(3);
        var first = packet(2, null);
        var old = packet(2, DeliveryOptions.replaceable("state", Duration.ZERO));
        q.put(first);
        q.put(old);
        q.configureOutboundQueuePolicy(
                (queue, packet, capacityExceeded) -> {
                    throw new IllegalArgumentException("rejected");
                }
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> q.put(packet(3, DeliveryOptions.replaceable("state", Duration.ZERO)))
        );
        assertEquals(4, q.deliveryStatistics().queuedBytes());
        assertSame(first, q.take());
        assertSame(old, q.take());
    }

    /**
     * Tests copies preserve policy and deadline without extending lifetime.
     */
    @Test
    void copiesPreservePolicyAndDeadlineWithoutExtendingLifetime() {
        var original = packet(4, DeliveryOptions.bestEffort(Duration.ofSeconds(1)));
        var copy = original.deepCopy();
        assertEquals(original.getDeliveryOptions(), copy.getDeliveryOptions());
        assertEquals(original.getDeliveryDeadlineNanos(), copy.getDeliveryDeadlineNanos());
    }

    /**
     * Tests legacy and disabled diagnostics remain unallocated or unavailable.
     */
    @Test
    void legacyAndDisabledDiagnosticsRemainUnallocatedOrUnavailable() {
        var q = queue(3);
        q.enableMonitoring(false, null, 1, "STREAM");
        q.put(packet(2, null));
        assertEquals(-1, q.deliveryStatistics().queuedBytes());
        q.put(packet(2, DeliveryOptions.bestEffort(Duration.ZERO)));
        assertEquals(-1, q.deliveryStatistics().expired());
        assertEquals(-1, q.statistics().fullDrops());
    }

    /**
     * Tests repeated packet references keep the byte account accurate.
     */
    @Test
    void repeatedPacketReferencesKeepTheByteAccountAccurate() {
        var q = queue(5);
        q.configureDeliveryByteLimit(100);
        var p = packet(4, null);
        q.put(p);
        q.put(p);
        assertEquals(8, q.deliveryStatistics().queuedBytes());
        q.take();
        assertEquals(4, q.deliveryStatistics().queuedBytes());
        q.take();
        assertEquals(0, q.deliveryStatistics().queuedBytes());
    }

    /**
     * Tests important stream retains fifo and hard limits at ninety percent.
     */
    @Test
    void importantStreamRetainsFifoAndHardLimitsAtNinetyPercent() {
        var q = queue(10);
        var original = new ArrayList<Packet>();
        for (int i = 0; i < 9; i++) {
            var entry = packet(1, null);
            original.add(entry);
            q.put(entry);
        }
        var important = packet(1, DeliveryOptions.important());
        assertEquals(OutboundQueue.Admission.ENQUEUED, q.putWithDelivery(important));
        assertEquals(OutboundQueue.Admission.DROPPED, q.putWithDelivery(packet(1, DeliveryOptions.important())));
        for (var entry : original) {
            assertSame(entry, q.take());
        }
        assertSame(important, q.take());
    }

    /**
     * Tests custom policy rejection restores the original order and byte accounting.
     */
    @Test
    void customPolicyRejectionRestoresTheOriginalOrderAndByteAccounting() {
        var q = queue(10);
        var original = new ArrayList<Packet>();
        for (int i = 0; i < 9; i++) {
            var entry = packet(1, i == 1 ? DeliveryOptions.replaceable("state", Duration.ZERO) : null);
            original.add(entry);
            q.put(entry);
        }
        q.configureOutboundQueuePolicy((queue, packet, capacityExceeded) -> Decision.REJECT);
        var replacement = packet(2, DeliveryOptions.replaceable("state", Duration.ZERO));
        assertEquals(OutboundQueue.Admission.POLICY_REJECTED, q.putWithDelivery(replacement));
        assertEquals(9, q.deliveryStatistics().queuedBytes());
        assertEquals(0, q.deliveryStatistics().replaced());
        assertEquals(1, q.statistics().policyDrops());
        for (var entry : original) {
            assertSame(entry, q.take());
        }
    }

    /**
     * Tests no delivery mode bypasses the datagram congestion cutoff.
     */
    @Test
    void noDeliveryModeBypassesTheDatagramCongestionCutoff() {
        var q = queue(100);
        for (int i = 0; i < 90; i++) {
            var stream = packet(1, null);
            stream.setTransportKind(TransportKind.STREAM);
            q.put(stream);
        }
        for (var options : new DeliveryOptions[]{null, DeliveryOptions.important(),
                DeliveryOptions.replaceable("datagram-state", Duration.ZERO),
                DeliveryOptions.bestEffort(Duration.ZERO)}) {
            var datagram = packet(1, options);
            datagram.setTransportKind(TransportKind.DATAGRAM);
            assertEquals(OutboundQueue.Admission.SILENTLY_POLICY_REJECTED, q.putWithDelivery(datagram));
        }
        assertEquals(90, q.getSize());
        assertEquals(4, q.statistics().policyDrops());
    }

    /**
     * Tests datagram leaves reserved headroom for stream without evicting or reordering queued packets.
     */
    @Test
    void datagramLeavesReservedHeadroomForStreamWithoutEvictingOrReorderingQueuedPackets() {
        var q = queue(100);
        var original = new ArrayList<Packet>();
        for (int i = 0; i < 90; i++) {
            var entry = packet(1, null);
            entry.setTransportKind(TransportKind.DATAGRAM);
            original.add(entry);
            q.put(entry);
        }
        var datagram = packet(1, null);
        datagram.setTransportKind(TransportKind.DATAGRAM);
        assertEquals(OutboundQueue.Admission.SILENTLY_POLICY_REJECTED, q.putWithDelivery(datagram));
        assertEquals(90, q.getSize());
        assertEquals(1, q.statistics().policyDrops());
        for (int i = 90; i < 100; i++) {
            var entry = packet(1, null);
            entry.setTransportKind(TransportKind.STREAM);
            original.add(entry);
            q.put(entry);
        }
        assertEquals(100, q.getSize());
        assertEquals(OutboundQueue.Admission.SILENTLY_DROPPED, q.putWithDelivery(datagram));
        assertEquals(1, q.statistics().policyDrops());
        assertEquals(1, q.statistics().fullDrops());
        for (var entry : original) {
            assertSame(entry, q.take());
        }
        assertEquals(0, q.getSize());
    }

    /**
     * Tests rejected datagram replacement restores its original position and byte accounting.
     */
    @Test
    void rejectedDatagramReplacementRestoresItsOriginalPositionAndByteAccounting() {
        var q = queue(100);
        var original = new ArrayList<Packet>();
        for (int i = 0; i < 91; i++) {
            var entry = packet(1, i == 1 ? DeliveryOptions.replaceable("position", Duration.ZERO) : null);
            entry.setTransportKind(i == 1 ? TransportKind.DATAGRAM : TransportKind.STREAM);
            original.add(entry);
            q.put(entry);
        }
        var replacement = packet(2, DeliveryOptions.replaceable("position", Duration.ZERO));
        replacement.setTransportKind(TransportKind.DATAGRAM);
        assertEquals(OutboundQueue.Admission.SILENTLY_POLICY_REJECTED, q.putWithDelivery(replacement));
        assertEquals(91, q.getSize());
        assertEquals(91, q.deliveryStatistics().queuedBytes());
        assertEquals(0, q.deliveryStatistics().replaced());
        assertEquals(1, q.statistics().policyDrops());
        for (var entry : original) {
            assertSame(entry, q.take());
        }
    }

    /**
     * Tests non growing datagram replacement at the cutoff does not consume reserved slots.
     */
    @Test
    void nonGrowingDatagramReplacementAtTheCutoffDoesNotConsumeReservedSlots() {
        var q = queue(100);
        for (int i = 0; i < 90; i++) {
            var entry = packet(1, i == 0 ? DeliveryOptions.replaceable("position", Duration.ZERO) : null);
            entry.setTransportKind(i == 0 ? TransportKind.DATAGRAM : TransportKind.STREAM);
            q.put(entry);
        }
        var replacement = packet(2, DeliveryOptions.replaceable("position", Duration.ZERO));
        replacement.setTransportKind(TransportKind.DATAGRAM);
        q.put(replacement);
        assertEquals(90, q.getSize());
        assertEquals(1, q.deliveryStatistics().replaced());
        for (int i = 1; i < 90; i++) {
            assertTrue(q.take().isStream());
        }
        assertSame(replacement, q.take());
    }

    /**
     * Tests a custom policy can choose different datagram admission but cannot exceed queue capacity.
     */
    @Test
    void aCustomPolicyCanChooseDifferentDatagramAdmissionButCannotExceedQueueCapacity() {
        var q = queue(4);
        q.configureOutboundQueuePolicy((queue, packet, capacityExceeded) -> Decision.ACCEPT);
        for (int i = 0; i < 4; i++) {
            var datagram = packet(1, null);
            datagram.setTransportKind(TransportKind.DATAGRAM);
            q.put(datagram);
        }
        var extra = packet(1, null);
        extra.setTransportKind(TransportKind.DATAGRAM);
        assertEquals(OutboundQueue.Admission.DROPPED, q.putWithDelivery(extra));
    }

    /**
     * Tests stream with every mode remains eligible at ninety percent.
     *
     * @param mode fixture mode
     */
    @ParameterizedTest
    @EnumSource(DeliveryOptions.Mode.class)
    void streamWithEveryModeRemainsEligibleAtNinetyPercent(DeliveryOptions.Mode mode) {
        var q = queue(20);
        for (int i = 0; i < 18; i++) {
            var stream = packet(1, null);
            stream.setTransportKind(TransportKind.STREAM);
            q.put(stream);
        }
        var options = switch (mode) {
            case IMPORTANT -> DeliveryOptions.important();
            case REPLACEABLE -> DeliveryOptions.replaceable("stream-state", Duration.ZERO);
            case BEST_EFFORT -> DeliveryOptions.bestEffort(Duration.ZERO);
        };
        var stream = packet(1, options);
        stream.setTransportKind(TransportKind.STREAM);
        q.put(stream);
        assertEquals(19, q.getSize());
        var finalStream = packet(1, null);
        finalStream.setTransportKind(TransportKind.STREAM);
        q.put(finalStream);
        assertEquals(20, q.getSize());
        assertEquals(OutboundQueue.Admission.DROPPED, q.putWithDelivery(packet(1, null)));
    }

    /** Same application key cannot collapse distinct framing/delivery kinds. */
    @Test
    void replacementRemainsInsideTheResolvedTransportKind() {
        var queue = queue(8);
        var options = DeliveryOptions.replaceable("shared-state", Duration.ZERO);
        var stream = packet(1, options);
        stream.setTransportKind(TransportKind.STREAM);
        var message = packet(2, options);
        message.setTransportKind(TransportKind.MESSAGE);
        var datagram = packet(3, options);
        datagram.setTransportKind(TransportKind.DATAGRAM);
        queue.put(stream);
        queue.put(message);
        queue.put(datagram);
        assertEquals(3, queue.getSize());

        var replacement = packet(4, options);
        replacement.setTransportKind(TransportKind.STREAM);
        queue.put(replacement);
        assertEquals(3, queue.getSize());
        assertSame(message, queue.take());
        assertSame(datagram, queue.take());
        assertSame(replacement, queue.take());
        assertEquals(1, queue.deliveryStatistics().replaced());
    }

}

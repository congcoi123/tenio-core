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

package com.tenio.core.network.entity.outbound.packet.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Exercises default outbound queue policy behavior through {@code transportDeterminesAdmissionForEveryMode}, {@code
 * hardCapacityRejectionsAreSilentOnlyForDatagram}, {@code uncongestedQueuesDoNotInspectPacketMetadata} and related
 * scenarios.
 */
class DefaultOutboundQueuePolicyTest {

    /**
     * Creates a test instance for JUnit.
     */
    DefaultOutboundQueuePolicyTest() {
    }

    private final DefaultOutboundQueuePolicy policy = new DefaultOutboundQueuePolicy();

    /**
     * Tests transport determines admission for every mode.
     *
     * @param transport fixture transport
     * @param occupancy fixture occupancy
     * @param rejected fixture rejected
     */
    @ParameterizedTest
    @CsvSource({
            "DATAGRAM,0,false", "DATAGRAM,74.9,false", "DATAGRAM,75,false", "DATAGRAM,89.9,false", "DATAGRAM,90,true",
            "DATAGRAM,99.9,true", "STREAM,0,false", "STREAM,74.9,false", "STREAM,75,false", "STREAM,89.9,false",
            "STREAM,90,false", "STREAM,99.9,false", "MESSAGE,0,false", "MESSAGE,74.9,false",
            "MESSAGE,75,false", "MESSAGE,89.9,false", "MESSAGE,90,false", "MESSAGE,99.9,false"
    })
    void transportDeterminesAdmissionForEveryMode(TransportKind transport, float occupancy,
                                                  boolean rejected) {
        var queue = mock(OutboundQueue.class);
        when(queue.getPercentageUsed()).thenReturn(occupancy);
        for (var options : new DeliveryOptions[]{null, DeliveryOptions.important(),
                DeliveryOptions.replaceable("position", Duration.ZERO),
                DeliveryOptions.bestEffort(Duration.ZERO)}) {
            var packet = PacketImpl.newInstance();
            packet.setTransportKind(transport);
            packet.setDeliveryOptions(options);
            assertEquals(rejected ? Decision.REJECT_SILENTLY : Decision.ACCEPT, policy.applyPolicy(queue, packet, false));
        }
    }

    /**
     * Tests hard capacity rejections are silent only for datagram.
     *
     * @param transport fixture transport
     */
    @ParameterizedTest
    @EnumSource(value = TransportKind.class, names = {"STREAM", "DATAGRAM", "MESSAGE"})
    void hardCapacityRejectionsAreSilentOnlyForDatagram(TransportKind transport) {
        var queue = mock(OutboundQueue.class);
        for (var options : new DeliveryOptions[]{null, DeliveryOptions.important(),
                DeliveryOptions.replaceable("position", Duration.ZERO),
                DeliveryOptions.bestEffort(Duration.ZERO)}) {
            var packet = PacketImpl.newInstance();
            packet.setTransportKind(transport);
            packet.setDeliveryOptions(options);
            assertEquals(
                    transport == TransportKind.DATAGRAM ? Decision.REJECT_SILENTLY : Decision.ACCEPT,
                    policy.applyPolicy(queue, packet, true)
            );
        }
        verifyNoInteractions(queue);
    }

    /**
     * Tests uncongested queues do not inspect packet metadata.
     */
    @Test
    void uncongestedQueuesDoNotInspectPacketMetadata() {
        var queue = mock(OutboundQueue.class);
        var packet = mock(Packet.class);
        when(queue.getPercentageUsed()).thenReturn(50.0f);
        assertEquals(Decision.ACCEPT, policy.applyPolicy(queue, packet, false));
        verifyNoInteractions(packet);
    }

    /**
     * Tests congested queues do not inspect delivery options.
     */
    @Test
    void congestedQueuesDoNotInspectDeliveryOptions() {
        var queue = mock(OutboundQueue.class);
        var packet = mock(Packet.class);
        when(queue.getPercentageUsed()).thenReturn(90.0f);
        when(packet.isDatagram()).thenReturn(true);
        assertEquals(Decision.REJECT_SILENTLY, policy.applyPolicy(queue, packet, false));
        verify(packet, never()).getDeliveryOptions();
    }
}

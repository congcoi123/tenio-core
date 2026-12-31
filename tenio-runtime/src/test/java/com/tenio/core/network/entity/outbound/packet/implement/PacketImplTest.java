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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.tenio.common.data.DataType;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.Packet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises packet impl behavior through {@code testNewInstance}, {@code testGetIdReturnsPositiveValue}, {@code
 * testTwoInstancesHaveDifferentIds} and related scenarios.
 */
class PacketImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    PacketImplTest() {
    }

    private Packet packet;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
    void setUp() {
        packet = PacketImpl.newInstance();
    }

    /**
     * Verifies that the factory creates an instance.
     */
    @Test
    void testNewInstance() {
        Packet actualNewInstanceResult = PacketImpl.newInstance();
        assertFalse(actualNewInstanceResult.needsEncrypted());
        assertEquals(TransportKind.UNKNOWN, actualNewInstanceResult.getTransportKind());
        assertNull(actualNewInstanceResult.getDeliveryOptions());
    }

    /**
     * Tests get id returns positive value.
     */
    @Test
    void testGetIdReturnsPositiveValue() {
        assertTrue(packet.getId() > 0);
    }

    /**
     * Tests two instances have different ids.
     */
    @Test
    void testTwoInstancesHaveDifferentIds() {
        assertNotEquals(packet.getId(), PacketImpl.newInstance().getId());
    }

    /**
     * Tests get created time is positive.
     */
    @Test
    void testGetCreatedTimeIsPositive() {
        assertTrue(packet.getCreatedTime() > 0);
    }

    /**
     * Tests set data and original size.
     */
    @Test
    void testSetDataAndOriginalSize() {
        byte[] data = {1, 2, 3, 4};
        packet.setData(data);
        assertArrayEquals(data, packet.getData());
        assertEquals(4, packet.getOriginalSize());
    }

    /**
     * Tests get data returns null initially.
     */
    @Test
    void testGetDataReturnsNullInitially() {
        assertNull(packet.getData());
    }

    /**
     * Tests set and get data type.
     */
    @Test
    void testSetAndGetDataType() {
        packet.setDataType(DataType.MSG_PACK);
        assertEquals(DataType.MSG_PACK, packet.getDataType());
    }

    /**
     * Tests set transport kind stream makes is stream true.
     */
    @Test
    void testSetTransportKindStreamMakesIsStreamTrue() {
        packet.setTransportKind(TransportKind.STREAM);
        assertTrue(packet.isStream());
        assertFalse(packet.isDatagram());
    }

    /**
     * Tests set transport kind datagram makes is datagram true.
     */
    @Test
    void testSetTransportKindDatagramMakesIsDatagramTrue() {
        packet.setTransportKind(TransportKind.DATAGRAM);
        assertTrue(packet.isDatagram());
        assertFalse(packet.isStream());
    }

    /**
     * Tests set and get delivery options.
     */
    @Test
    void testSetAndGetDeliveryOptions() {
        packet.setDeliveryOptions(DeliveryOptions.important());
        assertEquals(DeliveryOptions.important(), packet.getDeliveryOptions());
    }

    /**
     * Tests needs encrypted flag.
     */
    @Test
    void testNeedsEncryptedFlag() {
        packet.needsEncrypted(true);
        assertTrue(packet.needsEncrypted());
    }

    /**
     * Tests has length prefixed flag.
     */
    @Test
    void testHasLengthPrefixedFlag() {
        packet.hasLengthPrefixed(true);
        assertTrue(packet.hasLengthPrefixed());
    }

    /**
     * Tests set marked as last.
     */
    @Test
    void testSetMarkedAsLast() {
        packet.setMarkedAsLast(true);
        assertTrue(packet.isMarkedAsLast());
    }

    /**
     * Tests set fragment buffer and is fragmented.
     */
    @Test
    void testSetFragmentBufferAndIsFragmented() {
        assertFalse(packet.isFragmented());
        packet.setFragmentBuffer(new byte[]{0x01, 0x02});
        assertTrue(packet.isFragmented());
        assertArrayEquals(new byte[]{0x01, 0x02}, packet.getFragmentBuffer());
    }

    /**
     * Tests set and get recipients.
     */
    @Test
    void testSetAndGetRecipients() {
        ReliableConnection connection = mock(ConnectionContext.class);
        packet.setRecipients(List.of(connection));
        assertEquals(1, packet.getRecipients().size());
        assertTrue(packet.getRecipients().contains(connection));
    }

    /**
     * Tests deep copy copies all fields.
     */
    @Test
    void testDeepCopyCopiesAllFields() {
        byte[] data = {10, 20, 30};
        packet.setData(data);
        packet.setDataType(DataType.MSG_PACK);
        packet.setTransportKind(TransportKind.STREAM);
        packet.setDeliveryOptions(DeliveryOptions.important());
        packet.needsEncrypted(true);
        packet.hasLengthPrefixed(true);
        packet.setMarkedAsLast(true);

        Packet copy = ((PacketImpl) packet).deepCopy();

        assertNotEquals(packet.getId(), copy.getId());
        assertArrayEquals(data, copy.getData());
        assertEquals(DataType.MSG_PACK, copy.getDataType());
        assertEquals(TransportKind.STREAM, copy.getTransportKind());
        assertEquals(DeliveryOptions.important(), copy.getDeliveryOptions());
        assertTrue(copy.needsEncrypted());
        assertTrue(copy.hasLengthPrefixed());
        assertTrue(copy.isMarkedAsLast());
    }

    /**
     * Tests compare to sorts newer packets first.
     */
    @Test
    void testCompareToSortsNewerPacketsFirst() {
        PacketImpl older = (PacketImpl) packet;
        PacketImpl newer = (PacketImpl) PacketImpl.newInstance();
        assertTrue(older.compareTo(newer) > 0);
        assertTrue(newer.compareTo(older) < 0);
    }

    /**
     * Tests equals same instance.
     */
    @Test
    void testEqualsSameInstance() {
        assertEquals(packet, packet);
    }

    /**
     * Tests equals returns false for different packets.
     */
    @Test
    void testEqualsReturnsFalseForDifferentPackets() {
        assertNotEquals(packet, PacketImpl.newInstance());
    }

    /**
     * Tests equals returns false for non packet.
     */
    @Test
    void testEqualsReturnsFalseForNonPacket() {
        assertNotEquals("not a packet", packet);
    }

    /**
     * Tests hash code consistent with id.
     */
    @Test
    void testHashCodeConsistentWithId() {
        assertEquals(Long.hashCode(packet.getId()), packet.hashCode());
    }

    /**
     * Tests to string is not null.
     */
    @Test
    void testToStringIsNotNull() {
        assertNotNull(packet.toString());
        assertTrue(packet.toString().contains("Packet"));
    }

    /**
     * Tests to string with non null data and fragment buffer.
     */
    @Test
    void testToStringWithNonNullDataAndFragmentBuffer() {
        packet.setData(new byte[]{1, 2, 3});
        packet.setFragmentBuffer(new byte[]{4, 5});
        String result = packet.toString();
        assertTrue(result.contains("data(bytes)=3"));
        assertTrue(result.contains("fragmentBuffer(bytes)=2"));
    }
}

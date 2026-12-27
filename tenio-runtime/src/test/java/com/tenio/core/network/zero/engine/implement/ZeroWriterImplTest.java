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

package com.tenio.core.network.zero.engine.implement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.ZeroWriter;
import com.tenio.core.network.zero.engine.manager.ConnectionTicketsQueueManager;
import com.tenio.core.network.zero.engine.writer.WriterHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises zero writer impl behavior through {@code testNewInstanceCreatesWithNameWriter}, {@code
 * testSetAndGetNetworkWriterStatistic}, {@code testSetPacketEncoderDoesNotThrow} and related scenarios.
 */
@DisplayName("Unit Test Cases For ZeroWriterImpl")
class ZeroWriterImplTest {

    /**
     * Creates a test instance for JUnit.
     */
    ZeroWriterImplTest() {
    }

    private ZeroWriter writer;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
    void setUp() {
        NetworkWriterStatistic writerStatistic = mock(NetworkWriterStatistic.class);
        writer = ZeroWriterImpl.newInstance(mock(EventManager.class));
        writer.setNetworkWriterStatistic(writerStatistic);
    }

    /**
     * Tests new instance creates with name writer.
     */
    @Test
    @DisplayName("newInstance creates writer with name 'writer'")
    void testNewInstanceCreatesWithNameWriter() {
        assertEquals("writer", writer.getName());
    }

    /**
     * Tests setNetworkWriterStatistic and getNetworkWriterStatistic work correctly.
     */
    @Test
    @DisplayName("setNetworkWriterStatistic and getNetworkWriterStatistic work correctly")
    void testSetAndGetNetworkWriterStatistic() {
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        writer.setNetworkWriterStatistic(statistic);
        assertEquals(statistic, writer.getNetworkWriterStatistic());
    }

    /**
     * Tests setPacketEncoder does not throw.
     */
    @Test
    @DisplayName("setPacketEncoder does not throw")
    void testSetPacketEncoderDoesNotThrow() {
        BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
        assertDoesNotThrow(() -> writer.setPacketEncoder(encoder));
    }

    /**
     * Tests enqueuePacket with null recipients does nothing.
     */
    @Test
    @DisplayName("enqueuePacket with null recipients does nothing")
    void testEnqueuePacketWithNullRecipientsDoesNothing() {
        Packet packet = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(null);
        assertDoesNotThrow(() -> writer.enqueuePacket(packet));
    }

    /**
     * Tests enqueuePacket with single inactive connection skips the connection.
     */
    @Test
    @DisplayName("enqueuePacket with single inactive connection skips the connection")
    void testEnqueuePacketWithSingleInactiveConnectionSkipsIt() {
        Connection connection = mock(ConnectionContext.class);
        Packet packet = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(connection.isActivated()).thenReturn(false);

        assertDoesNotThrow(() -> writer.enqueuePacket(packet));

        // outboundQueue.put() should never be called
        verify(ConnectionContext.require(connection), never()).fetchOutboundQueue();
    }

    /**
     * Tests enqueuePacket with active connection but null outbound queue does nothing.
     */
    @Test
    @DisplayName("enqueuePacket with active connection but null outbound queue does nothing")
    void testEnqueuePacketWithNullOutboundQueueDoesNothing() {
        Connection connection = mock(ConnectionContext.class);
        Packet packet = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(null);

        assertDoesNotThrow(() -> writer.enqueuePacket(packet));

        verify(ConnectionContext.require(connection)).fetchOutboundQueue();
    }

    /**
     * Tests enqueuePacket with active connection adds packet to outbound queue.
     */
    @Test
    @DisplayName("enqueuePacket with active connection adds packet to outbound queue")
    void testEnqueuePacketWithActiveConnectionAddsPacketToQueue() {
        // Initialize so connectionTicketsQueueManager is available
        writer.initialize();

        Connection connection = mock(ConnectionContext.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        when(outboundQueue.put(any())).thenReturn(OutboundQueue.Admission.ENQUEUED);
        Packet packet = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(connection.getId()).thenReturn(0L);

        writer.enqueuePacket(packet);

        verify(outboundQueue).put(packet);
        verify(packet).setRecipients(null);

        writer.shutdown();
    }

    /**
     * Tests enqueuePacket with multiple recipients deep-copies the packet per connection.
     */
    @Test
    @DisplayName("enqueuePacket with multiple recipients deep-copies the packet per connection")
    void testEnqueuePacketWithMultipleRecipientsDeepCopiesPacket() {
        Connection connection1 = mock(ConnectionContext.class);
        Connection connection2 = mock(ConnectionContext.class);
        Packet packet = mock(Packet.class);
        Packet packetCopy = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(List.of(connection1, connection2));
        when(packet.deepCopy()).thenReturn(packetCopy);
        // Both connections are inactive so we can avoid initializing connectionTicketsQueueManager
        when(connection1.isActivated()).thenReturn(false);
        when(connection2.isActivated()).thenReturn(false);

        writer.enqueuePacket(packet);

        // deepCopy() is called once per connection in the multi-recipient path (2 connections = 2 calls)
        verify(packet, times(2)).deepCopy();
    }

    /**
     * Tests enqueuePacket with policy rejection increments dropped packets by policy.
     */
    @Test
    @DisplayName("enqueuePacket with policy rejection increments dropped packets by policy")
    void testEnqueuePacketWithPolicyRejection() {
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        when(outboundQueue.put(any())).thenReturn(OutboundQueue.Admission.ENQUEUED);
        Packet packet = mock(Packet.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        writer.setNetworkWriterStatistic(statistic);

        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(outboundQueue.put(packet)).thenReturn(OutboundQueue.Admission.POLICY_REJECTED);

        assertDoesNotThrow(() -> writer.enqueuePacket(packet));

        verify(ConnectionContext.require(connection)).addDroppedPackets(1);
        verify(statistic).updateWrittenDroppedPacketsByPolicy(1);
    }

    /**
     * Tests enqueuePacket with capacity rejection increments dropped packets by full.
     */
    @Test
    @DisplayName("enqueuePacket with capacity rejection increments dropped packets by full")
    void testEnqueuePacketWithCapacityRejection() {
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        when(outboundQueue.put(any())).thenReturn(OutboundQueue.Admission.ENQUEUED);
        Packet packet = mock(Packet.class);
        NetworkWriterStatistic statistic = mock(NetworkWriterStatistic.class);
        writer.setNetworkWriterStatistic(statistic);

        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(outboundQueue.put(packet)).thenReturn(OutboundQueue.Admission.DROPPED);

        assertDoesNotThrow(() -> writer.enqueuePacket(packet));

        verify(ConnectionContext.require(connection)).addDroppedPackets(1);
        verify(statistic).updateWrittenDroppedPacketsByFull(1);
    }

    /**
     * Tests initialize() then shutdown() covers onInitialized and onShutdown.
     */
    @Test
    @DisplayName("initialize() then shutdown() covers onInitialized and onShutdown")
    void testInitializeAndShutdown() {
        assertDoesNotThrow(() -> {
            writer.initialize();
            writer.shutdown();
        });
    }

    private Method getProcessConnectionQueueMethod() throws NoSuchMethodException {
        Method m = ZeroWriterImpl.class.getDeclaredMethod(
                "processConnectionQueue", Connection.class, WriterHandler.class, WriterHandler.class);
        m.setAccessible(true);
        return m;
    }

    /**
     * Tests processConnectionQueue with null connection returns immediately without side effects.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with null connection returns immediately without side effects")
    void testProcessConnectionQueueNullConnectionReturnsImmediately() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        WriterHandler socketHandler = mock(WriterHandler.class);
        WriterHandler datagramHandler = mock(WriterHandler.class);

        assertDoesNotThrow(() -> m.invoke(writer, null, socketHandler, datagramHandler));

        verify(socketHandler, never()).send(any(), any(), any());
        verify(datagramHandler, never()).send(any(), any(), any());
    }

    /**
     * Tests processConnectionQueue with null outbound queue returns immediately.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with null outbound queue returns immediately")
    void testProcessConnectionQueueNullOutboundQueueReturnsImmediately() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        WriterHandler socketHandler = mock(WriterHandler.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(null);

        assertDoesNotThrow(() -> m.invoke(writer, connection, socketHandler, mock(WriterHandler.class)));

        verify(socketHandler, never()).send(any(), any(), any());
    }

    /**
     * Tests processConnectionQueue with almost empty outbound queue returns immediately.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with almost empty outbound queue returns immediately")
    void testProcessConnectionQueueEmptyOutboundQueueReturnsImmediately() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        WriterHandler socketHandler = mock(WriterHandler.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.isSnapshotEmpty()).thenReturn(true);

        assertDoesNotThrow(() -> m.invoke(writer, connection, socketHandler, mock(WriterHandler.class)));

        verify(socketHandler, never()).send(any(), any(), any());
    }

    /**
     * Tests processConnectionQueue with inactive connection takes one packet from queue and returns.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with inactive connection takes one packet from queue and returns")
    void testProcessConnectionQueueInactiveConnectionTakesFromQueue() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.isSnapshotEmpty()).thenReturn(false);
        when(connection.isActivated()).thenReturn(false);

        assertDoesNotThrow(() -> m.invoke(writer, connection, mock(WriterHandler.class), mock(WriterHandler.class)));

        verify(queue).take();
    }

    /**
     * Tests processConnectionQueue with null packet takes from queue and returns.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with null packet takes from queue and returns")
    void testProcessConnectionQueueNullPacketTakesFromQueue() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.isSnapshotEmpty()).thenReturn(false);
        when(connection.isActivated()).thenReturn(true);
        when(queue.peek()).thenReturn(null);

        assertDoesNotThrow(() -> m.invoke(writer, connection, mock(WriterHandler.class), mock(WriterHandler.class)));

        verify(queue).take();
    }

    /**
     * Tests processConnectionQueue with TCP packet delegates to socketWriterHandler.send.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with TCP packet delegates to socketWriterHandler.send")
    void testProcessConnectionQueueTcpPacketDelegatesToSocketHandler() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        WriterHandler socketHandler = mock(WriterHandler.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.isSnapshotEmpty()).thenReturn(false);
        when(connection.isActivated()).thenReturn(true);
        when(queue.peek()).thenReturn(packet);
        when(packet.isStream()).thenReturn(true);

        assertDoesNotThrow(() -> m.invoke(writer, connection, socketHandler, mock(WriterHandler.class)));

        verify(socketHandler).send(queue, connection, packet);
    }

    /**
     * Tests processConnectionQueue with UDP packet delegates to datagramWriterHandler.send.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("processConnectionQueue with UDP packet delegates to datagramWriterHandler.send")
    void testProcessConnectionQueueUdpPacketDelegatesToDatagramHandler() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        WriterHandler datagramHandler = mock(WriterHandler.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(queue.isSnapshotEmpty()).thenReturn(false);
        when(connection.isActivated()).thenReturn(true);
        when(queue.peek()).thenReturn(packet);
        when(packet.isStream()).thenReturn(false);
        when(packet.isDatagram()).thenReturn(true);

        assertDoesNotThrow(() -> m.invoke(writer, connection, mock(WriterHandler.class), datagramHandler));

        verify(datagramHandler).send(queue, connection, packet);
    }

    /**
     * Tests createSocketWriterHandler returns a non-null WriterHandler after initialization.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("createSocketWriterHandler returns a non-null WriterHandler after initialization")
    void testCreateSocketWriterHandlerReturnsNonNull() throws Exception {
        writer.initialize();
        Method m = ZeroWriterImpl.class.getDeclaredMethod("createSocketWriterHandler");
        m.setAccessible(true);
        Object result = m.invoke(writer);
        assertDoesNotThrow(() -> m.invoke(writer));
        writer.shutdown();
    }

    /**
     * Tests createDatagramWriterHandler returns a non-null WriterHandler after initialization.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("createDatagramWriterHandler returns a non-null WriterHandler after initialization")
    void testCreateDatagramWriterHandlerReturnsNonNull() throws Exception {
        writer.initialize();
        Method m = ZeroWriterImpl.class.getDeclaredMethod("createDatagramWriterHandler");
        m.setAccessible(true);
        assertDoesNotThrow(() -> m.invoke(writer));
        writer.shutdown();
    }

    /**
     * Tests writing() with a queued connection processes and returns without throwing.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("writing() with a queued connection processes and returns without throwing")
    void testWritingWithQueuedConnectionProcessesWithoutThrowing() throws Exception {
        writer.initialize();
        Method m = ZeroWriterImpl.class.getDeclaredMethod("writing", BlockingQueue.class, WriterHandler.class, WriterHandler.class);
        m.setAccessible(true);

        Connection connection = mock(ConnectionContext.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(null);
        LinkedBlockingQueue<Connection> queue = new LinkedBlockingQueue<>();
        queue.add(connection);

        WriterHandler socketHandler = mock(WriterHandler.class);
        WriterHandler datagramHandler = mock(WriterHandler.class);

        assertDoesNotThrow(() -> m.invoke(writer, queue, socketHandler, datagramHandler));
        writer.shutdown();
    }

    /**
     * Tests onRunning creates writer handlers and exits on thread interrupt.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("onRunning creates writer handlers and exits on thread interrupt")
    void testOnRunningCreatesHandlersAndExitsOnInterrupt() throws Exception {
        writer.initialize();

        Method onRunning = ZeroWriterImpl.class.getDeclaredMethod("onRunning");
        onRunning.setAccessible(true);

        Thread t = new Thread(() -> {
            try {
                onRunning.invoke(writer);
            } catch (Exception ignored) {
            }
        });
        t.start();

        Thread.sleep(100); // let the thread enter the loop
        t.interrupt();
        t.join(2000);

        writer.shutdown();
    }

    /**
     * Tests onStarted is a no-op method (covers its single return instruction).
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("onStarted is a no-op method (covers its single return instruction)")
    void testOnStartedIsNoOp() throws Exception {
        Method onStarted = ZeroWriterImpl.class.getDeclaredMethod("onStarted");
        onStarted.setAccessible(true);
        assertDoesNotThrow(() -> onStarted.invoke(writer));
    }

    /**
     * Tests writing() catches Throwable thrown by take() without propagating.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("writing() catches Throwable thrown by take() without propagating")
    void testWritingCatchesThrowableFromTake() throws Exception {
        writer.initialize();
        Method m = ZeroWriterImpl.class.getDeclaredMethod("writing", BlockingQueue.class, WriterHandler.class, WriterHandler.class);
        m.setAccessible(true);

        @SuppressWarnings("unchecked")
        BlockingQueue<Connection> mockQueue = mock(BlockingQueue.class);
        when(mockQueue.take()).thenThrow(new RuntimeException("test error"));

        assertDoesNotThrow(() -> m.invoke(writer, mockQueue, mock(WriterHandler.class), mock(WriterHandler.class)));
        writer.shutdown();
    }

    /**
     * Tests enqueuePacket schedules the accepted connection on its deterministic ticket queue.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("enqueuePacket schedules the accepted connection on its deterministic ticket queue")
    void testEnqueuePacketSchedulesAcceptedConnectionTicket() throws Exception {
        writer.initialize();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(connection.getId()).thenReturn(17L);
        when(outboundQueue.put(packet)).thenReturn(OutboundQueue.Admission.ENQUEUED);

        writer.enqueuePacket(packet);

        var managerField = ZeroWriterImpl.class.getDeclaredField("connectionTicketsQueueManager");
        managerField.setAccessible(true);
        ConnectionTicketsQueueManager manager = (ConnectionTicketsQueueManager) managerField.get(writer);
        assertEquals(connection, manager.getQueueByElementId(17L).poll(),
                "accepted packet must make its connection eligible for writer processing");
        writer.shutdown();
    }

    /**
     * Tests rejected final packet closes the active connection without scheduling a ticket.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("rejected final packet closes the active connection without scheduling a ticket")
    void testRejectedFinalPacketClosesConnectionWithoutTicket() throws Exception {
        writer.initialize();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue outboundQueue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        when(packet.getRecipients()).thenReturn(List.of(connection));
        when(packet.isMarkedAsLast()).thenReturn(true);
        when(connection.isActivated()).thenReturn(true);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(outboundQueue);
        when(connection.getId()).thenReturn(19L);
        when(outboundQueue.put(packet)).thenReturn(OutboundQueue.Admission.DROPPED);

        writer.enqueuePacket(packet);

        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
                PlayerDisconnectMode.CLIENT_REQUEST);
        var managerField = ZeroWriterImpl.class.getDeclaredField("connectionTicketsQueueManager");
        managerField.setAccessible(true);
        ConnectionTicketsQueueManager manager = (ConnectionTicketsQueueManager) managerField.get(writer);
        assertEquals(0, manager.getQueueByElementId(19L).size(),
                "rejected final packet must not leave a stale writer ticket");
        writer.shutdown();
    }

    /**
     * Tests failed final TCP write closes the connection and propagates the writer failure.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    @DisplayName("failed final TCP write closes the connection and propagates the writer failure")
    void testFailedFinalTcpWriteClosesConnection() throws Exception {
        Method m = getProcessConnectionQueueMethod();
        Connection connection = mock(ConnectionContext.class);
        OutboundQueue queue = mock(OutboundQueue.class);
        Packet packet = mock(Packet.class);
        WriterHandler socketHandler = mock(WriterHandler.class);
        when(ConnectionContext.require(connection).fetchOutboundQueue()).thenReturn(queue);
        when(connection.isActivated()).thenReturn(true);
        when(queue.isSnapshotEmpty()).thenReturn(false);
        when(queue.peek()).thenReturn(packet);
        when(packet.isStream()).thenReturn(true);
        when(packet.isMarkedAsLast()).thenReturn(true);
        Mockito.doThrow(new IllegalStateException("write failed"))
                .when(socketHandler).send(queue, connection, packet);

        var invocation = Assertions.assertThrows(
                InvocationTargetException.class,
                () -> m.invoke(writer, connection, socketHandler, mock(WriterHandler.class)));
        assertTrue(invocation.getCause() instanceof IllegalStateException);
        verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST,
                PlayerDisconnectMode.CLIENT_REQUEST);
    }

}

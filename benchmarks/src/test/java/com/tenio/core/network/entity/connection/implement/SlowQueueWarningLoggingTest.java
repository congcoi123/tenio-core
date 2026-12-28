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

package com.tenio.core.network.entity.connection.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.netty.NettyWebSocketImpl;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.ZeroWriter;
import com.tenio.core.network.zero.engine.implement.ZeroWriterImpl;
import com.tenio.core.network.zero.engine.writer.WriterHandler;
import io.netty.channel.Channel;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

/**
 * Exercises historical Zero backlog warnings and current outbound rejection warning behavior.
 */
class SlowQueueWarningLoggingTest {

    /**
     * Creates a test instance for JUnit.
     */
    SlowQueueWarningLoggingTest() {
    }

    private final List<LoggerConfig> previous = new ArrayList<>();
    private final List<LoggerConfig> captures = new ArrayList<>();
    private final List<String> names = List.of(ConnectionImpl.class.getName(), ZeroWriterImpl.class.getName(), NettyWebSocketImpl.class.getName());
    private final HistoricalOutboundWarnings historicalWarnings = spy(new HistoricalOutboundWarnings());
    private LoggerContext context;
    private RecordingAppender appender;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
    void captureWarnings() {
        context = (LoggerContext) LogManager.getContext(false);
        var configuration = context.getConfiguration();
        appender = new RecordingAppender();
        appender.start();
        for (String name : names) {
            previous.add(configuration.getLoggers().get(name));
            var capture = new LoggerConfig(name, Level.WARN, false);
            capture.addAppender(appender, Level.WARN, null);
            captures.add(capture);
            configuration.removeLogger(name);
            configuration.addLogger(name, capture);
        }
        context.updateLoggers();
    }

    /**
     * Releases resources allocated by the test.
     */
    @AfterEach
    void restoreLogging() {
        var configuration = context.getConfiguration();
        for (int i = 0; i < names.size(); i++) {
            configuration.removeLogger(names.get(i));
            if (previous.get(i) != null) {
                configuration.addLogger(names.get(i), previous.get(i));
            }
        }
        context.updateLoggers();
        appender.stop();
    }




    /**
     * Tests outbound warnings are rate limited without consuming diagnostic reads.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void outboundWarningsAreRateLimitedWithoutConsumingDiagnosticReads() throws Exception {
        var connection = ConnectionImpl.newInstance();
        var queue = mock(OutboundQueue.class);
        when(queue.put(any(Packet.class))).thenReturn(OutboundQueue.Admission.ENQUEUED);
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        historicalWarnings.configure(connection, 2, System::nanoTime);
        var time = installGate(connection, 2);
        when(queue.getSnapshotSize()).thenReturn(2);
        assertEquals(2, historicalWarnings.remaining(connection));
        assertEquals(2, historicalWarnings.remaining(connection));
        assertEquals(2, historicalWarnings.poll(connection));
        assertEquals(0, historicalWarnings.poll(connection));
        time.addAndGet(SlowQueueWarning.REMINDER_INTERVAL_NANOS);
        assertEquals(2, historicalWarnings.poll(connection));
        when(queue.getSnapshotSize()).thenReturn(1);
        assertEquals(0, historicalWarnings.poll(connection));
        when(queue.getSnapshotSize()).thenReturn(2);
        assertEquals(2, historicalWarnings.poll(connection));
    }

    /**
     * Tests non-positive thresholds disable warnings and do not read the outbound queue.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void nonPositiveThresholdsDisableWarningsAndDoNotReadOutboundQueue() throws Exception {
        var connection = ConnectionImpl.newInstance();
        var queue = mock(OutboundQueue.class);
        when(queue.put(any(Packet.class))).thenReturn(OutboundQueue.Admission.ENQUEUED);
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        for (int threshold : new int[]{0, -1}) {
            historicalWarnings.configure(connection, threshold, System::nanoTime);
            assertEquals(0, historicalWarnings.remaining(connection));
            assertEquals(0, historicalWarnings.poll(connection));
        }
        verifyNoInteractions(queue);
    }


    /**
     * Tests writer uses the warning gate and skips it when warn is disabled.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void writerUsesTheWarningGateAndSkipsItWhenWarnIsDisabled() throws Exception {
        var connection = spy(ConnectionImpl.newInstance());
        when(connection.isActivated()).thenReturn(true);
        var queue = mock(OutboundQueue.class);
        when(queue.put(any(Packet.class))).thenReturn(OutboundQueue.Admission.ENQUEUED);
        when(queue.getSnapshotSize()).thenReturn(1);
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        historicalWarnings.configure(connection, 1, System::nanoTime);
        var time = installGate(connection, 1);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
        writer.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
        writer.setThreadPoolSize(1);
        writer.onInitialized();
        var packet = PacketImpl.newInstance();
        packet.setRecipients(List.of(connection));
        enqueue(writer, connection, packet);
        enqueue(writer, connection, packet);
        assertEquals(1, warnings("Outbound"));
        time.addAndGet(SlowQueueWarning.REMINDER_INTERVAL_NANOS);
        enqueue(writer, connection, packet);
        assertEquals(2, warnings("Outbound"));
        verify(historicalWarnings, times(3)).poll(connection);
        captures.get(1).setLevel(Level.ERROR);
        context.updateLoggers();
        enqueue(writer, connection, packet);
        verify(historicalWarnings, times(3)).poll(connection);
        verify(queue, times(4)).put(packet);
    }


    /**
     * Tests full queues log bounded warnings without stack traces and keep all drop counts.
     *
     * @param bestEffort fixture best effort
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void fullQueuesLogBoundedWarningsWithoutStackTracesAndKeepAllDropCounts(boolean bestEffort) throws Exception {
        var connection = spy(ConnectionImpl.newInstance());
        when(connection.isActivated()).thenReturn(true);
        historicalWarnings.configure(connection, 0, System::nanoTime);
        var time = new AtomicLong();
        setField(connection, "fullQueueWarnings", new ConnectionImpl.FullQueueWarnings(time::get));
        var queue = OutboundQueueImpl.newInstance();
        queue.configureMaxSize(1);
        queue.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
        queue.enableMonitoring(null, connection.getId(), "TCP");
        queue.put(PacketImpl.newInstance());
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        var stats = mock(NetworkWriterStatistic.class);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
        writer.setNetworkWriterStatistic(stats);
        var packet = PacketImpl.newInstance();
        if (bestEffort) {
            packet.setDeliveryOptions(DeliveryOptions.bestEffort(Duration.ZERO));
        }
        for (int i = 0; i < 5; i++) {
            enqueue(writer, connection, packet);
        }
        assertEquals(1, fullWarnings("Outbound"));
        assertEquals(5, connection.getDroppedPackets());
        assertEquals(5, queue.statistics().fullDrops());
        verify(stats, times(5)).updateWrittenDroppedPacketsByFull(1);
        time.addAndGet(SlowQueueWarning.REMINDER_INTERVAL_NANOS);
        enqueue(writer, connection, packet);
        assertEquals(2, fullWarnings("Outbound"));
        assertEquals(6, connection.getDroppedPackets());
        assertTrue(appender.events.stream().noneMatch(event -> event.getLevel() == Level.ERROR));
        for (var event : appender.events) {
            assertNull(event.getThrown());
            assertFalse(event.getMessage().getFormattedMessage().contains("Exception"));
            assertFalse(event.getMessage().getFormattedMessage().contains("\tat "));
        }
    }

    /**
     * Tests warn disabled capacity rejections do not allocate warning state.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void warnDisabledCapacityRejectionsDoNotAllocateWarningState() throws Exception {
        for (var capture : captures) {
            capture.setLevel(Level.ERROR);
        }
        context.updateLoggers();
        var connection = spy(ConnectionImpl.newInstance());
        when(connection.isActivated()).thenReturn(true);
        var queue = mock(OutboundQueue.class);
        when(queue.put(any(Packet.class))).thenReturn(OutboundQueue.Admission.ENQUEUED);
        when(queue.put(any(Packet.class))).thenReturn(OutboundQueue.Admission.DROPPED);
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
        writer.setNetworkWriterStatistic(mock(NetworkWriterStatistic.class));
        enqueue(writer, connection, PacketImpl.newInstance());
        assertNull(field(connection, "fullQueueWarnings"));
        assertEquals(0, appender.events.size());
        captures.getFirst().setLevel(Level.WARN);
        context.updateLoggers();
        captures.get(1).setLevel(Level.WARN);
        context.updateLoggers();
        enqueue(writer, connection, PacketImpl.newInstance());
        Assertions.assertNotNull(field(connection, "fullQueueWarnings"));
    }

    /**
     * Tests udp policy rejections are silent and remain policy drops.
     */
    @Test
    void udpPolicyRejectionsAreSilentAndRemainPolicyDrops() {
        var connection = spy(ConnectionImpl.newInstance());
        when(connection.isActivated()).thenReturn(true);
        var queue = OutboundQueueImpl.newInstance();
        queue.configureMaxSize(10);
        queue.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
        queue.enableMonitoring(null, connection.getId(), "TCP");
        for (int i = 0; i < 9; i++) {
            queue.put(PacketImpl.newInstance());
        }
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        historicalWarnings.configure(connection, 1, System::nanoTime);
        var stats = mock(NetworkWriterStatistic.class);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
        writer.setNetworkWriterStatistic(stats);
        var udp = PacketImpl.newInstance();
        udp.setTransportKind(TransportKind.DATAGRAM);
        for (int i = 0; i < 10; i++) {
            enqueue(writer, connection, udp);
        }
        assertEquals(0, appender.events.size());
        assertEquals(10, connection.getDroppedPackets());
        assertEquals(10, queue.statistics().policyDrops());
        assertEquals(0, queue.statistics().fullDrops());
        verify(stats, times(10)).updateWrittenDroppedPacketsByPolicy(1);
    }

    /**
     * Tests udp capacity drops are silent for packet and byte bounds in every mode.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void udpCapacityDropsAreSilentForPacketAndByteBoundsInEveryMode() throws Exception {
        for (boolean byteBound : new boolean[]{false, true}) {
            var connection = spy(ConnectionImpl.newInstance());
            when(connection.isActivated()).thenReturn(true);
            var queue = OutboundQueueImpl.newInstance();
            queue.configureMaxSize(1);
            queue.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
            queue.enableMonitoring(null, connection.getId(), "TCP");
            if (byteBound) {
                queue.configureDeliveryByteLimit(1);
            } else {
                queue.put(PacketImpl.newInstance());
            }
            ConnectionContext.require(connection).configureOutboundQueue(queue);
            historicalWarnings.configure(connection, 1, System::nanoTime);
            var stats = mock(NetworkWriterStatistic.class);
            var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
            writer.setNetworkWriterStatistic(stats);
            for (var options : new DeliveryOptions[]{
                    null, DeliveryOptions.important(),
                    DeliveryOptions.replaceable("state", Duration.ZERO),
                    DeliveryOptions.bestEffort(Duration.ZERO)}) {
                var udp = PacketImpl.newInstance();
                udp.setTransportKind(TransportKind.DATAGRAM);
                udp.setData(new byte[]{1, 2});
                udp.setDeliveryOptions(options);
                enqueue(writer, connection, udp);
            }
            assertEquals(4, queue.statistics().fullDrops());
            assertEquals(0, queue.statistics().policyDrops());
            assertEquals(4, connection.getDroppedPackets());
            verify(stats, times(4)).updateWrittenDroppedPacketsByFull(1);
            assertNull(field(connection, "fullQueueWarnings"));
            assertEquals(0, appender.events.size());
        }
    }

    /**
     * Tests custom tcp policy rejections remain counted and visible without log floods.
     */
    @Test
    void customTcpPolicyRejectionsRemainCountedAndVisibleWithoutLogFloods() {
        var connection = spy(ConnectionImpl.newInstance());
        when(connection.isActivated()).thenReturn(true);
        var queue = OutboundQueueImpl.newInstance();
        queue.configureMaxSize(10);
        queue.configureOutboundQueuePolicy((outbound, packet, capacityExceeded) -> OutboundQueuePolicy.Decision.REJECT);
        queue.enableMonitoring(null, connection.getId(), "TCP");
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        var stats = mock(NetworkWriterStatistic.class);
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
        writer.setNetworkWriterStatistic(stats);
        var tcp = PacketImpl.newInstance();
        tcp.setTransportKind(TransportKind.STREAM);
        for (int i = 0; i < 10; i++) {
            enqueue(writer, connection, tcp);
        }
        assertEquals(10, connection.getDroppedPackets());
        assertEquals(10, queue.statistics().policyDrops());
        assertEquals(0, queue.getSize());
        verify(stats, times(10)).updateWrittenDroppedPacketsByPolicy(1);
        assertEquals(1, appender.events.size());
        assertTrue(appender.events.getFirst().getMessage().getFormattedMessage().contains("Outbound Queue Policy"));
    }

    /**
     * Tests a custom policy controls rejection visibility for every transport.
     *
     * @param silent fixture silent
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aCustomPolicyControlsRejectionVisibilityForEveryTransport(boolean silent) throws Exception {
        for (var transport : new TransportKind[]{TransportKind.STREAM, TransportKind.DATAGRAM, TransportKind.MESSAGE}) {
            appender.events.clear();
            var connection = spy(ConnectionImpl.newInstance());
            when(connection.isActivated()).thenReturn(true);
            var queue = OutboundQueueImpl.newInstance();
            queue.configureMaxSize(10);
            queue.configureOutboundQueuePolicy((outbound, packet, capacityExceeded) ->
                    silent ? OutboundQueuePolicy.Decision.REJECT_SILENTLY : OutboundQueuePolicy.Decision.REJECT);
            queue.enableMonitoring(null, connection.getId(), "TCP");
            ConnectionContext.require(connection).configureOutboundQueue(queue);
            historicalWarnings.configure(connection, 1, System::nanoTime);
            var stats = mock(NetworkWriterStatistic.class);
            var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
            writer.setNetworkWriterStatistic(stats);
            var packet = PacketImpl.newInstance();
            packet.setTransportKind(transport);
            for (int i = 0; i < 10; i++) {
                enqueue(writer, connection, packet);
            }
            assertEquals(10, connection.getDroppedPackets());
            assertEquals(10, queue.statistics().policyDrops());
            assertEquals(0, queue.getSize());
            verify(stats, times(10)).updateWrittenDroppedPacketsByPolicy(1);
            assertEquals(0, warnings("Outbound"));
            assertEquals(silent ? 0 : 1, appender.events.size());
            if (silent) {
                assertNull(field(connection, "fullQueueWarnings"));
            } else {
                assertTrue(appender.events.getFirst().getMessage().getFormattedMessage().contains("Outbound Queue Policy"));
                assertNull(appender.events.getFirst().getThrown());
            }
        }
    }

    /**
     * Tests web socket capacity drops use the same lazy rate limited warning.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void webSocketCapacityDropsUseTheSameLazyRateLimitedWarning() throws Exception {
        var connection = spy(ConnectionImpl.newInstance());
        when(connection.isActivated()).thenReturn(true);
        var channel = mock(Channel.class);
        when(channel.remoteAddress()).thenReturn(new InetSocketAddress("127.0.0.1", 1234));
        var stats = mock(NetworkWriterStatistic.class);
        var webSocket = NettyWebSocketImpl.newInstance(mock(EventManager.class));
        webSocket.setChannelLookup(ignored -> channel);
        webSocket.setNetworkWriterStatistic(stats);
        var packet = PacketImpl.newInstance();
        packet.setRecipients(List.of(connection));
        captures.get(2).setLevel(Level.ERROR);
        context.updateLoggers();
        for (int i = 0; i < 10; i++) {
            webSocket.write(packet);
        }
        assertNull(field(connection, "fullQueueWarnings"));
        assertEquals(0, appender.events.size());
        captures.get(2).setLevel(Level.WARN);
        context.updateLoggers();
        for (int i = 0; i < 10; i++) {
            webSocket.write(packet);
        }
        assertEquals(1, fullWarnings("Outbound"));
        assertEquals(20, connection.getDroppedPackets());
        verify(stats, times(20)).updateWrittenDroppedPacketsByFull(1);
        verify(channel, Mockito.never()).writeAndFlush(any());
    }

    /**
     * Tests unexpected writer failures still log their stack traces every time.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void unexpectedWriterFailuresStillLogTheirStackTracesEveryTime() throws Exception {
        var writer = ZeroWriterImpl.newInstance(mock(EventManager.class), historicalWarnings);
        @SuppressWarnings("unchecked")
        var tickets = (BlockingQueue<Connection>) mock(BlockingQueue.class);
        when(tickets.poll(50, TimeUnit.MILLISECONDS))
                .thenThrow(new IllegalStateException("unexpected-writer-failure"));
        var method = ZeroWriterImpl.class.getDeclaredMethod("writing", BlockingQueue.class, WriterHandler.class, WriterHandler.class);
        method.setAccessible(true);
        for (int i = 0; i < 2; i++) {
            method.invoke(writer, tickets, mock(WriterHandler.class), mock(WriterHandler.class));
        }
        assertEquals(2, appender.events.stream().filter(event -> event.getLevel() == Level.ERROR
                && event.getMessage().getFormattedMessage().contains("unexpected-writer-failure")
                && event.getMessage().getFormattedMessage().contains("java.lang.IllegalStateException")
                && event.getMessage().getFormattedMessage().contains("\tat ")).count()
        );
    }

    /**
     * Tests historical diagnostic reads return zero when disabled.
     */
    @Test
    void testGetRemainingSlowConsumingOutboundQueueThresholdZero() {
        Connection connection = ConnectionImpl.newInstance();
        historicalWarnings.configure(connection, 0, System::nanoTime);
        assertEquals(0, historicalWarnings.remaining(connection));
    }

    /**
     * Tests historical diagnostic reads at or above the threshold.
     */
    @Test
    void testGetRemainingSlowConsumingOutboundQueueAboveThreshold() {
        Connection connection = ConnectionImpl.newInstance();
        OutboundQueue queue = mock(OutboundQueue.class);
        when(queue.getSnapshotSize()).thenReturn(200);
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        historicalWarnings.configure(connection, 100, System::nanoTime);
        assertEquals(200, historicalWarnings.remaining(connection));
    }

    /**
     * Tests historical diagnostic reads below the threshold return zero.
     */
    @Test
    void testGetRemainingSlowConsumingOutboundQueueBelowThreshold() {
        Connection connection = ConnectionImpl.newInstance();
        OutboundQueue queue = mock(OutboundQueue.class);
        when(queue.getSnapshotSize()).thenReturn(50);
        ConnectionContext.require(connection).configureOutboundQueue(queue);
        historicalWarnings.configure(connection, 100, System::nanoTime);
        assertEquals(0, historicalWarnings.remaining(connection));
    }

    private long fullWarnings(String direction) {
        return appender.events.stream().filter(event -> event.getLevel() == Level.WARN
                && event.getMessage().getFormattedMessage().contains("[" + direction + " Queue Full]")).count();
    }

    private void enqueue(ZeroWriter writer, Connection connection, Packet packet) {
        packet.setRecipients(List.of(connection));
        writer.enqueuePacket(packet);
    }

    private long warnings(String direction) {
        return appender.events.stream().filter(event ->
                        event.getLevel() == Level.WARN
                                && event.getMessage().getFormattedMessage().contains("Slow Consuming " + direction))
                .count();
    }

    private AtomicLong installGate(Connection connection, int threshold) {
        var time = new AtomicLong();
        historicalWarnings.configure(connection, threshold, time::get);
        return time;
    }

    private Object field(Connection connection, String name) throws Exception {
        var field = ConnectionImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(connection);
    }

    private void setField(Connection connection, String name, Object value) throws Exception {
        var field = ConnectionImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(connection, value);
    }

    /**
     * Test recording appender used by {@code SlowQueueWarningLoggingTest}, with {@code append} operations.
     */
    private static final class RecordingAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private RecordingAppender() {
            super(
                    "SlowQueueWarningLoggingTest",
                    null,
                    PatternLayout.createDefaultLayout(),
                    false,
                    Property.EMPTY_ARRAY
            );
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }
    }
}

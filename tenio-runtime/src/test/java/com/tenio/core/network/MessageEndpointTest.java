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

package com.tenio.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection.DatagramRoute;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.DeliveryOptions;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.OutboundQueueBudget;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.binding.ConnectionBinding;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.netty.NettyMessageListenerProvider;
import com.tenio.core.transport.netty.WebSocketConfigurationSchema;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Exercises provider-neutral message admission, bounded delivery, and close ordering.
 *
 * @since 2.0.0
 */
class MessageEndpointTest {

    /** Maximum time for an observed client or ingress action. */
    private static final long PEER_WAIT_SECONDS = 5;

    /** Keeps the first decoder held throughout the expected healthy exchange and backlog refusal. */
    private static final long BLOCKED_DECODER_SECONDS = 20;

    /** More complete messages than a single Message ingress can retain. */
    private static final int OVER_CAPACITY_MESSAGES = 33;

    /** Proves a blocked Message decoder and saturated ingress cannot block another physical peer. */
    @Test
    void liveMessageIngressIsolatesBlockedPeerAndRetiresItsBacklog() throws Exception {
        var manager = mock(ConnectionManager.class);
        var ingress = mock(MessageIngress.class);
        var scope = new DatagramAssociationScope("game", 0);
        when(manager.createMessageConnection(any(ClientConnection.class), eq(scope))).thenAnswer(invocation -> {
            var owner = mock(ManagedConnection.class);
            when(owner.isActivated()).thenReturn(true);
            when(owner.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
            when(owner.fetchOutboundQueue()).thenReturn(new OutboundQueue());
            return owner;
        });
        var blocked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var healthy = new CountDownLatch(1);
        doAnswer(invocation -> {
            byte[] message = invocation.getArgument(1);
            if (message[0] == 1) {
                blocked.countDown();
                assertTrue(release.await(BLOCKED_DECODER_SECONDS, TimeUnit.SECONDS));
            } else {
                healthy.countDown();
            }
            return null;
        }).when(ingress).receive(any(), any());
        var endpoint = new MessageEndpoint(manager, ingress, new BinaryPacketEncoder(),
                new NetworkWriterStatistic(), () -> true, scope);
        var options = new HashMap<String, String>();
        new WebSocketConfigurationSchema().options().forEach((key, option) -> options.put(key, option.defaultValue()));
        try (var listener = new NettyMessageListenerProvider().bind(
                new TransportServerConfig("127.0.0.1", 0, options), endpoint);
             var client = HttpClient.newHttpClient()) {
            listener.activate();
            var address = (InetSocketAddress) listener.localAddress();
            var url = URI.create("ws://127.0.0.1:" + address.getPort() + "/websocket");
            var closed = new CountDownLatch(1);
            var first = client.newWebSocketBuilder().buildAsync(url, new CloseObserver(closed))
                    .get(PEER_WAIT_SECONDS, TimeUnit.SECONDS);
            WebSocket second = null;
            try {
                first.sendBinary(ByteBuffer.wrap(new byte[] {1}), true).get(PEER_WAIT_SECONDS, TimeUnit.SECONDS);
                assertTrue(blocked.await(PEER_WAIT_SECONDS, TimeUnit.SECONDS));
                second = client.newWebSocketBuilder().buildAsync(url, new WebSocket.Listener() { })
                        .get(PEER_WAIT_SECONDS, TimeUnit.SECONDS);
                second.sendBinary(ByteBuffer.wrap(new byte[] {2}), true).get(PEER_WAIT_SECONDS, TimeUnit.SECONDS);
                assertTrue(healthy.await(PEER_WAIT_SECONDS, TimeUnit.SECONDS));
                for (int sent = 0; sent < OVER_CAPACITY_MESSAGES && !first.isOutputClosed(); sent++) {
                    try {
                        first.sendBinary(ByteBuffer.wrap(new byte[] {1}), true)
                                .get(PEER_WAIT_SECONDS, TimeUnit.SECONDS);
                    } catch (ExecutionException failure) {
                        break;
                    }
                }
                assertTrue(closed.await(PEER_WAIT_SECONDS, TimeUnit.SECONDS));
                verify(ingress, times(2)).receive(any(), any());
            } finally {
                release.countDown();
                first.abort();
                if (second != null) {
                    second.abort();
                }
            }
        } finally {
            endpoint.stop();
            assertTrue(endpoint.awaitStopped(PEER_WAIT_SECONDS, TimeUnit.SECONDS));
        }
    }

    /** Observes the exact first client's physical retirement. */
    private static final class CloseObserver implements WebSocket.Listener {

        private final CountDownLatch closed;

        private CloseObserver(CountDownLatch closed) {
            this.closed = closed;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
            closed.countDown();
            return null;
        }

        @Override
        public void onError(WebSocket socket, Throwable cause) {
            closed.countDown();
        }
    }

    /**
     * Creates a test instance for JUnit.
     */
    MessageEndpointTest() {
    }

    /**
     * A physical facade is admitted once and its peer-close event retires the same connection.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void samePeerUsesOneConnection() throws Exception {
        var fixture = new Fixture(4);
        fixture.endpoint.received(fixture.peer, new byte[]{1});
        fixture.endpoint.closed(fixture.peer, true, null);

        verify(fixture.manager).createMessageConnection(fixture.peer, fixture.scope);
        verify(fixture.ingress, times(2)).receive(eq(fixture.connection), any(byte[].class));
        verify(fixture.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }

    /**
     * A previously reported address-filter rejection closes the exact peer without dispatch.
     */
    @Test
    void rejectedPeerDoesNotDispatch() {
        var fixture = new Fixture(4, false);
        verify(fixture.peer).closeAsync();
        verify(fixture.ingress, never()).receive(any(), any());
    }

    /**
     * The queue counts the in-flight write, preserves FIFO, and drops overflow without closing.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void orderedWritesRespectCapacityAndFinalCompletion() throws Exception {
        var fixture = new Fixture(2);
        fixture.send(packet(1));
        var last = packet(2);
        last.setMarkedAsLast(true);
        fixture.send(last);
        fixture.send(packet(3));
        assertEquals(List.of(1), fixture.writes);
        assertEquals(2, fixture.queue.getSize());
        verify(fixture.connection, never()).close(any(), any());
        fixture.complete(0);
        assertEquals(List.of(1, 2), fixture.writes);
        verify(fixture.connection, never()).close(any(), any());
        fixture.complete(1);
        verify(fixture.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        verify(fixture.statistics, times(2)).updateWrittenPackets(1);
        assertTrue(fixture.queue.isEmpty());
    }

    /**
     * Ordinary overflow is counted, and a custom policy can reject silently.
     */
    @Test
    void capacityAndCustomPolicyAreApplied() {
        var fixture = new Fixture(2);
        fixture.send(packet(1));
        fixture.send(packet(2));
        fixture.send(packet(3));
        assertEquals(2, fixture.queue.getSize());
        verify(fixture.statistics).updateWrittenDroppedPacketsByFull(1);
        fixture.complete(0);
        fixture.queue.configureOutboundQueuePolicy((queue, packet, full) ->
                OutboundQueuePolicy.Decision.REJECT_SILENTLY);
        fixture.send(packet(4));
        verify(fixture.statistics).updateWrittenDroppedPacketsByPolicy(1);
        fixture.complete(1);
        assertEquals(List.of(1, 2), fixture.writes);
        assertTrue(fixture.queue.isEmpty());
    }

    /**
     * An unclaimed update may be replaced, but the in-flight head cannot be replaced.
     */
    @Test
    void replacementAndExpiryAreAppliedBeforeWriting() {
        var fixture = new Fixture(4);
        var options = DeliveryOptions.replaceable("position", Duration.ZERO);
        var first = packet(1);
        first.setDeliveryOptions(options);
        fixture.send(first);
        var pending = packet(2);
        pending.setDeliveryOptions(options);
        fixture.send(pending);
        var newer = packet(3);
        newer.setDeliveryOptions(options);
        fixture.send(newer);
        var expired = packet(4);
        expired.setDeliveryOptions(DeliveryOptions.bestEffort(Duration.ofNanos(1)));
        while (System.nanoTime() - expired.getDeliveryDeadlineNanos() < 0) {
            Thread.onSpinWait();
        }
        fixture.send(expired);
        fixture.complete(0);
        assertEquals(List.of(1, 3), fixture.writes);
        fixture.complete(1);
        assertTrue(fixture.queue.isEmpty());
    }

    /**
     * Connection replacement discards pending updates while retaining the current write's claim.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void finalResponseCanFollowAnInFlightWriteDuringReplacement() throws Exception {
        var fixture = new Fixture(3);
        fixture.send(packet(1));
        fixture.send(packet(2));
        fixture.queue.discardPending();
        var last = packet(3);
        last.setMarkedAsLast(true);
        fixture.send(last);
        fixture.complete(0);
        assertEquals(List.of(1, 3), fixture.writes);
        verify(fixture.connection, never()).close(any(), any());
        fixture.complete(1);
        verify(fixture.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    }

    /**
     * A pending final response survives replacement while ordinary pending updates are discarded.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void replacementPreservesAnAlreadyAdmittedFinalResponse() throws Exception {
        var fixture = new Fixture(3);
        fixture.send(packet(1));
        fixture.send(packet(2));
        var last = packet(3);
        last.setMarkedAsLast(true);
        fixture.send(last);

        fixture.queue.discardPending();
        fixture.complete(0);

        assertEquals(List.of(1, 3), fixture.writes);
        verify(fixture.connection, never()).close(any(), any());
        fixture.complete(1);
        verify(fixture.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        assertTrue(fixture.queue.isEmpty());
    }

    /**
     * Failure of a reliable provider write discards pending packets and retires only that route.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void failedMessageWriteRetiresItsRoute() throws Exception {
        var fixture = new Fixture(3);
        fixture.send(packet(1));
        fixture.send(packet(2));
        fixture.completions.getFirst().completeExceptionally(new IOException("write failed"));
        assertEquals(List.of(1), fixture.writes);
        verify(fixture.connection).close(ConnectionDisconnectMode.LOST_IN_READ, PlayerDisconnectMode.CONNECTION_LOST);
        assertTrue(fixture.queue.isEmpty());
        fixture.send(packet(3));
        assertEquals(List.of(1), fixture.writes);
    }

    /**
     * A final response rejected at the hard bound closes instead of hanging the connection.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void rejectedFinalClosesConnection() throws Exception {
        var fixture = new Fixture(1);
        fixture.send(packet(1));
        var last = packet(2);
        last.setMarkedAsLast(true);
        fixture.send(last);
        verify(fixture.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        verify(fixture.statistics).updateWrittenDroppedPacketsByFull(1);
    }

    /**
     * An authenticated Message owner uses its exact Datagram peer and never retries a failed send
     * over the reliable Message route. Retiring the scope also prevents subsequent offers.
     *
     * @throws Exception if mock Datagram delivery fails
     */
    @Test
    void datagramWritesUseExactMessageOwnerAndDropFailures() throws Exception {
        var fixture = new Fixture(4);
        fixture.scope.activate();
        var remote = new InetSocketAddress("127.0.0.1", 20005);
        var sender = mock(DatagramSender.class);
        var datagram = mock(DatagramRoute.class);
        when(fixture.connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
        when(fixture.connection.getDatagramConnection()).thenReturn(Optional.of(datagram));
        when(fixture.connection.getRemoteAddress()).thenReturn(remote);
        when(datagram.getRemoteAddress()).thenReturn(remote);
        when(datagram.isAvailable()).thenReturn(true);
        when(sender.isAvailable()).thenReturn(true);
        when(datagram.sender()).thenReturn(fixture.scope.sender(sender));
        when(sender.send(any(ByteBuffer.class), eq(remote))).thenReturn(1, 0);
        var packet = packet(1);
        packet.setTransportKind(TransportKind.DATAGRAM);
        fixture.send(packet);
        fixture.send(packet(1, TransportKind.DATAGRAM));
        fixture.scope.deactivate();
        fixture.send(packet(1, TransportKind.DATAGRAM));
        verify(sender, times(2)).send(any(ByteBuffer.class), eq(remote));
        verify(fixture.statistics).updateWrittenPackets(1);
        verify(fixture.connection, times(2)).addDroppedPackets(1);
        verify(fixture.channel, never()).send(any());
        verify(fixture.peer, never()).closeAsync();
    }

    private static Packet packet(int value) {
        return packet(value, TransportKind.MESSAGE);
    }

    private static Packet packet(int value, TransportKind kind) {
        var packet = new Packet();
        packet.setData(new byte[]{(byte) value});
        packet.setTransportKind(kind);
        return packet;
    }

    /**
     * Synchronous task scheduling with manually completed physical writes exposes queue ordering
     * without sleeps or network timing assumptions.
     */
    /** Ensures a stalled local write releases the queue and ignores late completion after retirement. */
    @Test
    void stalledWriteExpiresWithoutAnotherOffer() {
        var fixture = new Fixture(3);
        var write = new CompletableFuture<Void>();
        var retirements = new AtomicInteger();
        var counters = new ReliableOutboundRoute.Counters();
        var route = new ReliableOutboundRoute(fixture.connection, fixture.scope, Runnable::run,
                mock(BinaryPacketEncoder.class), (packet, allowed) -> write,
                () -> CompletableFuture.completedFuture(null), () -> { }, retirements::incrementAndGet,
                fixture.statistics, counters, null);
        route.offer(packet(1));
        route.offer(packet(2));
        assertEquals(2, fixture.queue.getSize());

        route.checkDeadlines(System.nanoTime(), 0, Long.MAX_VALUE);
        write.complete(null);

        assertEquals(1, retirements.get());
        assertEquals(1, counters.writeTimeouts.sum());
        assertTrue(fixture.queue.isEmpty());
    }

    /** A terminal response expires from admission even when waiting behind a leased head. */
    @Test
    void terminalDeadlineIncludesTimeBehindTheFirstWrite() {
        var fixture = new Fixture(3);
        var write = new CompletableFuture<Void>();
        var retirements = new AtomicInteger();
        var finishedNormally = new AtomicInteger();
        var counters = new ReliableOutboundRoute.Counters();
        try (var deadlines = new OutboundWriteDeadlines(30, 5)) {
            var route = new ReliableOutboundRoute(fixture.connection, fixture.scope, Runnable::run,
                    mock(BinaryPacketEncoder.class), (packet, allowed) -> write, () -> {
                        finishedNormally.incrementAndGet();
                        return CompletableFuture.completedFuture(null);
                    }, () -> { }, retirements::incrementAndGet, fixture.statistics, counters, deadlines);
            route.offer(packet(1));
            var finalPacket = packet(2);
            finalPacket.setMarkedAsLast(true);
            route.offer(finalPacket);

            route.checkDeadlines(System.nanoTime(), Long.MAX_VALUE, 0);
            write.complete(null);

            assertEquals(1, retirements.get());
            assertEquals(0, finishedNormally.get());
            assertEquals(1, counters.finalTimeouts.sum());
            assertTrue(fixture.queue.isEmpty());
        }
    }

    /**
     * A saturated shared budget cannot leave a rejected final response open. A timed-out late
     * callback cannot reclaim an unrelated connection's newly reserved charge.
     *
     * @param kind reliable route packet kind
     * @throws Exception if a connection operation fails
     */
    @ParameterizedTest
    @EnumSource(value = TransportKind.class, names = {"STREAM", "MESSAGE"})
    void sharedBudgetRejectsFinalAndReclaimsStalledWriteExactlyOnce(TransportKind kind) throws Exception {
        long charge = OutboundQueueBudget.packetCharge(1);
        var budget = new OutboundQueueBudget(2 * charge);
        var stalled = new Fixture(3, true, budget);
        var busy = new Fixture(3, true, budget);
        var refused = new Fixture(3, true, budget);
        var healthy = new Fixture(3, true, budget);
        var write = new CompletableFuture<Void>();
        var retirements = new AtomicInteger();
        var counters = new ReliableOutboundRoute.Counters();
        var route = new ReliableOutboundRoute(stalled.connection, stalled.scope, Runnable::run,
                mock(BinaryPacketEncoder.class), (packet, allowed) -> write,
                () -> CompletableFuture.completedFuture(null), () -> { }, retirements::incrementAndGet,
                stalled.statistics, counters, null);
        route.offer(packet(1, kind));
        busy.send(packet(2));
        assertEquals(2 * charge, budget.usedBytes());

        var last = packet(3);
        last.setMarkedAsLast(true);
        refused.send(last);
        verify(refused.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        verify(refused.statistics).updateWrittenDroppedPacketsByFull(1);
        assertTrue(refused.writes.isEmpty());
        assertEquals(2 * charge, budget.usedBytes());

        route.checkDeadlines(System.nanoTime(), 0, Long.MAX_VALUE);
        assertEquals(1, retirements.get());
        assertEquals(charge, budget.usedBytes());

        healthy.send(packet(4));
        assertEquals(List.of(4), healthy.writes);
        assertEquals(2 * charge, budget.usedBytes());
        write.complete(null);
        assertEquals(1, retirements.get());
        assertEquals(2 * charge, budget.usedBytes());

        busy.complete(0);
        healthy.complete(0);
        assertEquals(0, budget.usedBytes());
    }

    /**
     * Replacement keeps the in-flight and final charges, while discarding ordinary pending work
     * permits a separate connection to proceed.
     *
     * @throws Exception if a connection operation fails
     */
    @Test
    void sharedBudgetReplacementPreservesFinalAndReleasesDiscardedUpdate() throws Exception {
        long charge = OutboundQueueBudget.packetCharge(1);
        var budget = new OutboundQueueBudget(3 * charge);
        var replacing = new Fixture(3, true, budget);
        var unrelated = new Fixture(3, true, budget);
        replacing.send(packet(1));
        replacing.send(packet(2));
        var last = packet(3);
        last.setMarkedAsLast(true);
        replacing.send(last);
        assertEquals(3 * charge, budget.usedBytes());

        replacing.queue.discardPending();
        assertEquals(2 * charge, budget.usedBytes());
        unrelated.send(packet(4));
        assertEquals(List.of(4), unrelated.writes);
        replacing.complete(0);
        assertEquals(List.of(1, 3), replacing.writes);
        verify(replacing.connection, never()).close(any(), any());
        replacing.complete(1);
        verify(replacing.connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        assertEquals(charge, budget.usedBytes());
        unrelated.complete(0);
        assertEquals(0, budget.usedBytes());
    }

    /** Supplies an in-memory physical peer with controllable write completions. */
    private static final class Fixture {

        private final DatagramAssociationScope scope;
        private final ConnectionManager manager;
        private final MessageIngress ingress;
        private final ManagedConnection connection;
        private final ClientConnection peer;
        private final ReliableMessageChannel channel;
        private final NetworkWriterStatistic statistics;
        private final OutboundQueue queue;
        private final MessageEndpoint endpoint;
        private final List<Integer> writes;
        private final List<CompletableFuture<Void>> completions;

        private Fixture(int capacity) {
            this(capacity, true);
        }

        private Fixture(int capacity, boolean admitted) {
            this(capacity, admitted, null);
        }

        private Fixture(int capacity, boolean admitted, OutboundQueueBudget budget) {
            scope = new DatagramAssociationScope("game", 20004);
            manager = mock(ConnectionManager.class);
            ingress = mock(MessageIngress.class);
            connection = mock(ManagedConnection.class);
            peer = mock(ClientConnection.class);
            channel = mock(ReliableMessageChannel.class);
            statistics = mock(NetworkWriterStatistic.class);
            queue = new OutboundQueue(budget);
            queue.configureMaxSize(capacity);
            queue.configureOutboundQueuePolicy(new DefaultOutboundQueuePolicy());
            writes = new ArrayList<>();
            completions = new ArrayList<>();
            var transport = mock(TransportConnection.class);
            var encoder = mock(BinaryPacketEncoder.class);
            var application = mock(ExecutorService.class);
            var binding = new ConnectionBinding();
            binding.bind(peer);
            doAnswer(invocation -> {
                invocation.<Runnable>getArgument(0).run();
                return null;
            }).when(application).execute(any(Runnable.class));
            when(connection.fetchOutboundQueue()).thenReturn(queue);
            when(connection.getId()).thenReturn(1L);
            when(connection.isActivated()).thenReturn(true);
            when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
            when(peer.state()).thenReturn(ClientConnection.State.OPEN);
            when(peer.transportConnection()).thenReturn(transport);
            when(peer.closeAsync()).thenReturn(CompletableFuture.completedFuture(null));
            when(transport.messages()).thenReturn(Optional.of(channel));
            when(manager.createMessageConnection(peer, scope)).thenReturn(admitted ? connection : null);
            when(manager.getConnectionBinding(1L)).thenReturn(Optional.of(binding));
            when(encoder.encode(any(Packet.class))).thenAnswer(invocation -> invocation.getArgument(0));
            when(channel.send(any(ByteBuffer.class))).thenAnswer(invocation -> {
                ByteBuffer bytes = invocation.getArgument(0);
                writes.add((int) bytes.get());
                var completion = new CompletableFuture<Void>();
                completions.add(completion);
                return completion;
            });
            endpoint = new MessageEndpoint(manager, ingress, encoder, statistics, () -> true, scope, application);
            endpoint.received(peer, new byte[]{1});
        }

        private void send(Packet packet) {
            endpoint.send(connection, packet);
        }

        private void complete(int index) {
            completions.get(index).complete(null);
        }
    }

    /** Direct provider validation rejects noncanonical TLS intent and out-of-range settings before bind. */
    @Test
    void directMessageOptionsCannotBeValidatedThenInterpretedDifferently() {
        var provider = new NettyMessageListenerProvider();
        var options = new HashMap<String, String>();
        new WebSocketConfigurationSchema().options().forEach((key, option) -> options.put(key, option.defaultValue()));
        provider.validate(new TransportServerConfig("127.0.0.1", 0, options));
        options.put("ssl", "true");
        provider.validate(new TransportServerConfig("127.0.0.1", 0, options));
        options.put("ssl", " true ");
        var padded = new TransportServerConfig("127.0.0.1", 0, options);
        assertThrows(IllegalArgumentException.class, () -> provider.validate(padded));
        assertThrows(IllegalArgumentException.class, () -> provider.bind(padded, null));
        options.put("ssl", "false");
        options.put("producer-workers", " 1 ");
        assertThrows(IllegalArgumentException.class,
                () -> provider.validate(new TransportServerConfig("127.0.0.1", 0, options)));
        options.put("producer-workers", "64");
        options.put("sender-buffer-size", "1048576");
        provider.validate(new TransportServerConfig("127.0.0.1", 0, options));
        options.put("producer-workers", "65");
        assertThrows(IllegalArgumentException.class,
                () -> provider.validate(new TransportServerConfig("127.0.0.1", 0, options)));
        options.put("producer-workers", "1");
        options.put("sender-buffer-size", "1048577");
        assertThrows(IllegalArgumentException.class,
                () -> provider.validate(new TransportServerConfig("127.0.0.1", 0, options)));
    }
}

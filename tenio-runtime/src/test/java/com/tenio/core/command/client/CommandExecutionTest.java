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

package com.tenio.core.command.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.common.data.zero.utility.ZeroUtility;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.bootstrap.injector.ComponentAnnotations;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.transport.binding.ConnectionBinding;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Exercises command execution behavior through {@code detachesQueuedInputAndPreservesConnectionOrder}, {@code
 * queuedCommandsFromReplacedConnectionAreSuppressed}, {@code
 * authenticatedReplacementUsesTheSameLogicalLaneAndDropsOldQueuedWork} and related scenarios.
 */
class CommandExecutionTest {

    /**
     * Latch wait milliseconds for this fixture.
     */
    private static final int LATCH_WAIT_MILLISECONDS = 250;

    /**
     * Creates a test instance for JUnit.
     */
    CommandExecutionTest() {
    }

    /**
     * Tests detaches queued input and preserves connection order.
     */
    @Test
    void detachesQueuedInputAndPreservesConnectionOrder() {
        var resolver = mock(ComponentAnnotations.class);
        when(resolver.find(Ordered.class, ClientCommand.class))
                .thenReturn(Ordered.class.getAnnotation(ClientCommand.class));
        var manager = new ClientCommandManager(resolver);
        manager.configureMailboxCapacities(2, 64);
        var handler = new Ordered();
        Player player = mock(PlayerOwnership.class);
        ReliableConnection connection = mock(ManagedConnection.class);
        when(player.getConnection()).thenReturn(Optional.of(connection));
        when(connection.isActivated()).thenReturn(true);
        when(connection.getId()).thenReturn(1L);
        try {
            manager.registerCommand((short) 10, handler);
            manager.invoke((short) 10, player, ZeroUtility.newZeroMap());
            CommandDispatcherTest.await(handler.entered);
            var input = ZeroUtility.newZeroMap().putString("value", "before");
            manager.registerCommand((short) 11, handler);
            manager.invoke((short) 11, player, input);
            assertThrows(RejectedExecutionException.class,
                    () -> manager.invoke((short) 10, player, ZeroUtility.newZeroMap()));
            input.putString("value", "after");
            handler.release.countDown();
            CommandDispatcherTest.await(handler.done);
            assertEquals("before", handler.observed.get());
            verify(resolver, times(2)).find(Ordered.class, ClientCommand.class);
        } finally {
            handler.release.countDown();
            manager.clear();
        }
    }

    /**
     * Tests queued commands from replaced connection are suppressed.
     */
    @Test
    void queuedCommandsFromReplacedConnectionAreSuppressed() {
        var manager = new ClientCommandManager();
        var handler = new Ordered();
        Player player = mock(PlayerOwnership.class);
        ReliableConnection connection = mock(ManagedConnection.class);
        var bound = new AtomicReference<>(connection);
        when(player.getConnection()).thenAnswer(call -> Optional.ofNullable(bound.get()));
        when(connection.isActivated()).thenReturn(true);
        when(connection.getId()).thenReturn(3L);
        try {
            manager.registerCommand((short) 10, handler);
            manager.invoke((short) 10, player, ZeroUtility.newZeroMap());
            CommandDispatcherTest.await(handler.entered);
            manager.invoke((short) 10, player, ZeroUtility.newZeroMap().putString("value", "stale"));
            bound.set(mock(ManagedConnection.class));
            handler.release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (manager.outstandingCommands() > 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertEquals(0, manager.outstandingCommands());
            assertNull(handler.observed.get());
        } finally {
            handler.release.countDown();
            manager.clear();
        }
    }

    /**
     * Tests authenticated replacement uses the same logical lane and drops old queued work.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void authenticatedReplacementUsesTheSameLogicalLaneAndDropsOldQueuedWork() throws Exception {
        var commands = new ClientCommandManager();
        commands.configureMailboxCapacities(4, 64);
        var connections = new PlayerLifecycleManager();
        var handler = new LogicalOrdered();
        Player player = new DefaultPlayer("alice");
        ReliableConnection first = connect(player, 11L);
        var oldPhysical = new ConnectionBinding();
        var logical = connections.login(player, first, oldPhysical);
        var old = connections.capture(logical).orElseThrow();
        try {
            commands.registerCommand((short) 61, handler);
            commands.invokeAuthenticated((short) 61, player, ZeroUtility.newZeroMap().putString("value", "first"),
                    connections, first, old);
            CommandDispatcherTest.await(handler.entered);
            commands.invokeAuthenticated((short) 61, player, ZeroUtility.newZeroMap().putString("value", "stale"),
                    connections, first, old);
            ReliableConnection replacement = connect(player, 12L);
            assertTrue(connections.attach(player, replacement, new ConnectionBinding()));
            commands.invokeAuthenticated((short) 61, player, ZeroUtility.newZeroMap().putString("value", "new"),
                    connections, replacement, connections.capture(logical).orElseThrow());
            assertFalse(handler.newEntered.await(LATCH_WAIT_MILLISECONDS, TimeUnit.MILLISECONDS));
            handler.release.countDown();
            CommandDispatcherTest.await(handler.newEntered);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (commands.outstandingCommands() > 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertEquals(0, commands.outstandingCommands());
            assertEquals(List.of("first", "new"), handler.executed);
        } finally {
            handler.release.countDown();
            commands.clear();
        }
    }

    /**
     * Tests stale generation is rejected even on the same physical connection.
     */
    @Test
    void staleGenerationIsRejectedEvenOnTheSamePhysicalConnection() {
        var commands = new ClientCommandManager();
        var connections = new PlayerLifecycleManager();
        var calls = new AtomicInteger();
        Player player = new DefaultPlayer("alice");
        ReliableConnection connection = connect(player, 21L);
        var physical = new ConnectionBinding();
        var logical = connections.login(player, connection, physical);
        var old = connections.capture(logical).orElseThrow();
        assertTrue(connections.attach(player, connection, physical));
        var current = connections.capture(logical).orElseThrow();
        try {
            commands.registerCommand((short) 62, new AbstractClientCommandHandler<>() {
                @Override
                public void execute(Player sender, DataCollection data) {
                    calls.incrementAndGet();
                }
            });
            commands.invokeAuthenticated((short) 62, player, null, connections, connection, old);
            assertEquals(0, calls.get());
            commands.invokeAuthenticated((short) 62, player, null, connections, connection, current);
            assertEquals(1, calls.get());
        } finally {
            commands.clear();
        }
    }

    private static ReliableConnection connect(Player player, long id) {
        ReliableConnection connection = mock(ManagedConnection.class);
        when(connection.getId()).thenReturn(id);
        when(connection.getName()).thenReturn("alice");
        when(connection.isActivated()).thenReturn(true);
        when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
        PlayerOwnership.require(player).setConnection(connection);
        return connection;
    }

    /** Shared Player admission is bounded, serial, virtual and independent of unrelated Players. */
    @Test
    void sharedPlayerAdmissionOwnsSerialExecution() {
        var manager = new ClientCommandManager();
        manager.configureMailboxCapacities(2, 64);
        manager.enableInboundDispatch();
        Player first = mock(PlayerOwnership.class);
        Player second = mock(PlayerOwnership.class);
        ReliableConnection firstConnection = mock(ManagedConnection.class);
        ReliableConnection secondConnection = mock(ManagedConnection.class);
        when(firstConnection.getId()).thenReturn(1L);
        when(secondConnection.getId()).thenReturn(2L);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var completed = new CountDownLatch(2);
        var independent = new CountDownLatch(1);
        var order = new CopyOnWriteArrayList<Integer>();
        var isVirtual = new AtomicReference<Boolean>();
        try {
            manager.submitInbound(first, firstConnection, () -> {
                isVirtual.set(Thread.currentThread().isVirtual());
                started.countDown();
                CommandDispatcherTest.await(release);
                order.add(1);
                completed.countDown();
            });
            CommandDispatcherTest.await(started);
            manager.submitInbound(first, firstConnection, () -> {
                order.add(2);
                completed.countDown();
            });
            assertThrows(RejectedExecutionException.class,
                    () -> manager.submitInbound(first, firstConnection, () -> order.add(3)));
            assertEquals(1, manager.rejectedCommands());
            manager.submitInbound(second, secondConnection, independent::countDown);
            CommandDispatcherTest.await(independent);
            assertTrue(order.isEmpty());
            release.countDown();
            CommandDispatcherTest.await(completed);
            assertEquals(List.of(1, 2), order);
            assertEquals(Boolean.TRUE, isVirtual.get());
        } finally {
            release.countDown();
            manager.clear();
        }
    }

    /** Admits over 128 distinct active lanes while still enforcing a configurable global cap. */
    @Test
    void configurableGlobalExecutionCapacityRemainsBounded() throws Exception {
        var manager = new ClientCommandManager();
        manager.configureExecutionCapacity(130, 129);
        manager.enableInboundDispatch();
        var entered = new CountDownLatch(129);
        var release = new CountDownLatch(1);
        try {
            for (int i = 0; i < 129; i++) {
                var player = mock(PlayerOwnership.class);
                var connection = mock(ManagedConnection.class);
                when(connection.getId()).thenReturn((long) i + 1);
                manager.submitInbound(player, connection, () -> {
                    entered.countDown();
                    CommandDispatcherTest.await(release);
                });
            }
            CommandDispatcherTest.await(entered);
            var overflow = mock(ManagedConnection.class);
            when(overflow.getId()).thenReturn(130L);
            assertThrows(RejectedExecutionException.class,
                    () -> manager.submitInbound(mock(PlayerOwnership.class), overflow, () -> {
                        throw new AssertionError("Unexpected callback");
                    }));
            assertEquals(129, manager.outstandingCommands());
            assertEquals(1, manager.rejectedCommands());
        } finally {
            release.countDown();
            manager.clear();
        }
    }

    /** A stopped common dispatcher refuses new authenticated work without a replacement queue. */
    @Test
    void inboundDispatchDoesNotReopenAfterStop() {
        var manager = new ClientCommandManager();
        manager.enableInboundDispatch();
        manager.stopDispatching();
        var player = mock(PlayerOwnership.class);
        var connection = mock(ManagedConnection.class);
        assertThrows(RejectedExecutionException.class,
                () -> manager.submitInbound(player, connection,
                        () -> { throw new AssertionError("Unexpected callback"); }));
        assertThrows(IllegalStateException.class, () -> manager.configureMailboxCapacities(4, 4));
        assertThrows(IllegalStateException.class, () -> manager.configureExecutionCapacity(4, 4));
        manager.clear();
    }

    /**
     * Test logical ordered used by {@code CommandExecutionTest}, with {@code execute} operations.
     */
    @ClientCommand(value = 61, execution = ExecutionMode.PLAYER)
    static class LogicalOrdered extends AbstractClientCommandHandler<Player, DataCollection> {

        /**
         * Creates the logical ordered fixture.
         */
        LogicalOrdered() {
            this.entered = new CountDownLatch(1);
            this.release = new CountDownLatch(1);
            this.newEntered = new CountDownLatch(1);
            this.executed = new CopyOnWriteArrayList<>();
        }
        /**
         * Fixture entered.
         */
        final CountDownLatch entered;
        /**
         * Fixture release.
         */
        final CountDownLatch release;
        /**
         * Fixture new entered.
         */
        final CountDownLatch newEntered;
        /**
         * Fixture executed.
         */
        final List<String> executed;

        @Override
        public void execute(Player player, DataCollection message) {
            String value = ((ZeroMap) message).getString("value");
            executed.add(value);
            if ("first".equals(value)) {
                entered.countDown();
                CommandDispatcherTest.await(release);
            } else if ("new".equals(value)) {
                newEntered.countDown();
            }
        }
    }

    /**
     * Tests existing unannotated handlers remain synchronous.
     */
    @Test
    void existingUnannotatedHandlersRemainSynchronous() {
        var manager = new ClientCommandManager();
        var called = new AtomicReference<Thread>();
        var handler = new AbstractClientCommandHandler<>() {
            @Override
            public void execute(Player player, DataCollection data) {
                called.set(Thread.currentThread());
            }
        };
        manager.registerCommand((short) 1, handler);
        manager.invoke((short) 1, null, null);
        assertSame(Thread.currentThread(), called.get());
        assertEquals(0, manager.outstandingCommands());
        manager.clear();
    }

    /**
     * Tests different players and handlers share the room mailbox bound.
     */
    @Test
    void differentPlayersAndHandlersShareTheRoomMailboxBound() {
        var manager = new ClientCommandManager();
        manager.configureMailboxCapacities(100, 2);
        var first = new RoomOrdered();
        var second = new RoomOrdered();
        var room = mock(Room.class);
        when(room.getId()).thenReturn(88L);
        Player a = mock(PlayerOwnership.class);
        Player b = mock(PlayerOwnership.class);
        ReliableConnection sa = mock(ManagedConnection.class);
        ReliableConnection sb = mock(ManagedConnection.class);
        when(a.getConnection()).thenReturn(Optional.of(sa));
        when(b.getConnection()).thenReturn(Optional.of(sb));
        when(sa.getId()).thenReturn(1L);
        when(sb.getId()).thenReturn(2L);
        when(sa.isActivated()).thenReturn(true);
        when(sb.isActivated()).thenReturn(true);
        when(a.getCurrentRoom()).thenReturn(Optional.of(room));
        when(b.getCurrentRoom()).thenReturn(Optional.of(room));
        try {
            manager.registerCommand((short) 12, first);
            manager.registerCommand((short) 13, second);
            manager.invoke((short) 12, a, ZeroUtility.newZeroMap());
            CommandDispatcherTest.await(first.entered);
            manager.invoke((short) 13, b, ZeroUtility.newZeroMap());
            assertThrows(
                    RejectedExecutionException.class,
                    () -> manager.invoke((short) 13, b, ZeroUtility.newZeroMap())
            );
        } finally {
            first.release.countDown();
            second.release.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (manager.outstandingCommands() > 0 && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            manager.clear();
        }
    }

    /**
     * Test ordered used by {@code CommandExecutionTest}, with {@code execute} operations.
     */
    @ClientCommand(value = 10, execution = ExecutionMode.PLAYER)
    static class Ordered extends AbstractClientCommandHandler<Player, DataCollection> {

        /**
         * Creates the ordered fixture.
         */
        Ordered() {
            this.entered = new CountDownLatch(1);
            this.release = new CountDownLatch(1);
            this.done = new CountDownLatch(2);
            this.observed = new AtomicReference<>();
        }
        /**
         * Fixture entered.
         */
        final CountDownLatch entered;
        /**
         * Fixture release.
         */
        final CountDownLatch release;
        /**
         * Fixture done.
         */
        final CountDownLatch done;
        /**
         * Fixture observed.
         */
        final AtomicReference<String> observed;

        @Override
        public void execute(Player player, DataCollection message) {
            if (entered.getCount() > 0) {
                entered.countDown();
                CommandDispatcherTest.await(release);
            } else {
                observed.set(((ZeroMap) message).getString("value"));
            }
            done.countDown();
        }
    }

    /**
     * Fixture room ordered type used by {@code CommandExecutionTest}.
     */
    @ClientCommand(value = 12, execution = ExecutionMode.ROOM)
    static class RoomOrdered extends Ordered {

        /**
         * Creates the room ordered fixture.
         */
        RoomOrdered() {
        }
    }
}

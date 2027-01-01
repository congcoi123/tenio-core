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

import com.tenio.common.data.DataCollection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.bootstrap.annotation.ClientCommand;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.server.core.ConnectionLifecycle;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Exercises command context rejection behavior through {@code missingContextIsRejectedBeforeCopyingOrDispatch},
 * {@code automaticRoutingRejectsRoomCommandsBeforeJoiningWithoutFallingBackToEvents}, {@code
 * genuineInlineHandlerFailuresStillPropagate}.
 */
class CommandContextRejectionTest {

    /**
     * Creates a test instance for JUnit.
     */
    CommandContextRejectionTest() {
    }

    /**
     * Tests missing context is rejected before copying or dispatch.
     *
     * @param code fixture code
     */
    @ParameterizedTest
    @ValueSource(shorts = {41, 42})
    void missingContextIsRejectedBeforeCopyingOrDispatch(short code) {
        var manager = new ClientCommandManager();
        var handler = code == 41 ? new ConnectionCommand() : new RoomCommand();
        Player player = mock(PlayerOwnership.class);
        var message = mock(DataCollection.class);
        try {
            manager.registerCommand(code, handler);
            for (int i = 0; i < 20; i++) {
                assertDoesNotThrow(() -> manager.invoke(code, player, message));
                assertDoesNotThrow(() -> manager.invoke(code, null, message));
            }
            assertEquals(0, handler.calls.get());
            assertEquals(0, manager.outstandingCommands());
            verifyNoInteractions(message);
        } finally {
            manager.clear();
        }
    }

    /**
     * Tests automatic routing rejects room commands before joining without falling back to events.
     *
     * @param monitoring fixture monitoring
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void automaticRoutingRejectsRoomCommandsBeforeJoiningWithoutFallingBackToEvents(boolean monitoring) throws Exception {
        var manager = new ClientCommandManager();
        var handler = new RoomCommand();
        Player player = mock(PlayerOwnership.class);
        ReliableConnection connection = mock(ManagedConnection.class);
        var players = mock(PlayerManager.class);
        var events = mock(EventManager.class);
        var message = mock(DataCollection.class);
        when(player.getConnection()).thenReturn(Optional.of(connection));
        when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
        when(connection.getName()).thenReturn("alice");
        when(players.getPlayerByIdentity("alice")).thenReturn(player);
        var processor = new ConnectionLifecycle(events, mock(ServerApi.class), mock(DatagramChannelManager.class));
        processor.setPlayerManager(players);
        try {
            manager.registerCommand((short) 42, handler);
            if (monitoring) {
                manager.enableExecutionMonitoring();
            }
            processor.configureClientCommands(manager, input -> new ClientCommandPolicy.CommandRequest((short) 42, input));
            var receive = ConnectionLifecycle.class.getDeclaredMethod("processConnectionReadMessage", ReliableConnection.class, DataCollection.class);
            receive.setAccessible(true);
            for (int i = 0; i < 20; i++) {
                assertDoesNotThrow(() -> receive.invoke(processor, connection, message));
            }
            assertEquals(0, handler.calls.get());
            assertEquals(0, manager.outstandingCommands());
            verifyNoInteractions(message, events);
        } finally {
            manager.clear();
        }
    }

    /**
     * Tests genuine inline handler failures still propagate.
     *
     * @param monitoring fixture monitoring
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void genuineInlineHandlerFailuresStillPropagate(boolean monitoring) {
        var manager = new ClientCommandManager();
        try {
            manager.registerCommand((short) 43, new FailingCommand());
            if (monitoring) {
                manager.enableExecutionMonitoring();
            }
            assertThrows(IllegalStateException.class, () -> manager.invoke((short) 43, null, null));
        } finally {
            manager.clear();
        }
    }

    /**
     * Test connection command used by {@code CommandContextRejectionTest}, with {@code execute} operations.
     */
    @ClientCommand(value = 41, execution = ExecutionMode.PLAYER)
    static class ConnectionCommand extends AbstractClientCommandHandler<Player, DataCollection> {

        /**
         * Creates the connection command fixture.
         */
        ConnectionCommand() {
            this.calls = new AtomicInteger();
        }
        /**
         * Fixture calls.
         */
        final AtomicInteger calls;

        @Override
        public void execute(Player player, DataCollection message) {
            calls.incrementAndGet();
        }
    }

    /**
     * Fixture room command type used by {@code CommandContextRejectionTest}.
     */
    @ClientCommand(value = 42, execution = ExecutionMode.ROOM)
    static class RoomCommand extends ConnectionCommand {

        /**
         * Creates the room command fixture.
         */
        RoomCommand() {
        }
    }

    /**
     * Test failing command used by {@code CommandContextRejectionTest}, with {@code execute} operations.
     */
    @ClientCommand(value = 43)
    static class FailingCommand extends AbstractClientCommandHandler<Player, DataCollection> {

        /**
         * Creates the failing command fixture.
         */
        FailingCommand() {
        }
        @Override
        public void execute(Player player, DataCollection message) {
            throw new IllegalStateException("application failure");
        }
    }
}

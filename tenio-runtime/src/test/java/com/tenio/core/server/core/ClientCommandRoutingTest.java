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

package com.tenio.core.server.core;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.core.api.ServerApi;
import com.tenio.core.command.client.AbstractClientCommandHandler;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.CommandMailboxFullException;
import com.tenio.core.command.client.ClientCommandPolicy;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.datagram.DatagramChannelManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Exercises client command routing behavior through {@code configureCommands}, {@code
 * noPolicyPreservesEventModeEvenWithCommands}, {@code noCommandsCachesDisabledModeAndNeverInvokesPolicy} and related
 * scenarios.
 */
class ClientCommandRoutingTest {

    /** Maximum time passed from the standalone connection lifecycle to its dispatcher. */
    private static final long EXPECTED_SHUTDOWN_BUDGET_SECONDS = 10;

    /**
     * Creates a test instance for JUnit.
     */
    ClientCommandRoutingTest() {
        this.events = mock(EventManager.class);
        this.commands = mock(ClientCommandManager.class);
        this.policy = mock(ClientCommandPolicy.class);
        this.connection = mock(ManagedConnection.class);
        this.player = mock(PlayerOwnership.class);
        this.players = mock(PlayerManager.class);
        this.message = DataUtility.newZeroMap().putShort("op", (short) 42);
    }

    private final EventManager events;
    private final ClientCommandManager commands;
    private final ClientCommandPolicy policy;
    private final ReliableConnection connection;
    private final Player player;
    private final PlayerManager players;
    private final DataCollection message;
    private ConnectionLifecycle processor;

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
    void setUp() {
        processor = new ConnectionLifecycle(events, mock(ServerApi.class), mock(DatagramChannelManager.class));
        processor.setPlayerManager(players);
        when(connection.isActivated()).thenReturn(true);
        when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
        when(connection.getName()).thenReturn("alice");
        when(players.getPlayerByIdentity("alice")).thenReturn(player);
        when(player.getConnection()).thenReturn(Optional.of(connection));
    }

    private void receive() throws Exception {
        var method = ConnectionLifecycle.class.getDeclaredMethod("processConnectionReadMessage", ReliableConnection.class, DataCollection.class);
        method.setAccessible(true);
        method.invoke(processor, connection, message);
    }

    @SuppressWarnings("unchecked")
    private void configureCommands() {
        var handler = mock(AbstractClientCommandHandler.class);
        when(commands.getHandlers()).thenReturn(Map.of((short) 42, handler));
        when(commands.getHandler((short) 42)).thenReturn(handler);
        processor.configureClientCommands(commands, policy);
    }

    /**
     * Tests no policy preserves event mode even with commands.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void noPolicyPreservesEventModeEvenWithCommands() throws Exception {
        processor.configureClientCommands(commands, null);
        receive();
        verify(events).emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message);
        verifyNoInteractions(policy, commands);
    }

    /**
     * Tests no commands caches disabled mode and never invokes policy.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void noCommandsCachesDisabledModeAndNeverInvokesPolicy() throws Exception {
        var registry = new HashMap<Short, AbstractClientCommandHandler<Player, DataCollection>>();
        when(commands.getHandlers()).thenReturn(registry);
        processor.configureClientCommands(commands, policy);
        receive();
        receive();
        verify(commands, times(1)).getHandlers();
        verifyNoInteractions(policy);
        verify(events, times(2)).emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message);
    }

    /**
     * Tests routes resolved payload exactly once and skips legacy event.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void routesResolvedPayloadExactlyOnceAndSkipsLegacyEvent() throws Exception {
        configureCommands();
        var payload = DataUtility.newZeroMap().putString("text", "hello");
        when(policy.applyPolicy(message)).thenReturn(new ClientCommandPolicy.CommandRequest((short) 42, payload));
        when(commands.invoke((short) 42, player, payload)).thenReturn(true);
        receive();
        verify(commands).invoke((short) 42, player, payload);
        verify(events, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
        verify(commands, times(1)).getHandlers();
    }

    /**
     * Tests missing code cannot fall back to event mode.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void missingCodeCannotFallBackToEventMode() throws Exception {
        configureCommands();
        receive();
        verify(commands, never()).invoke(any(), any(), any());
        verifyNoInteractions(events);
    }

    /**
     * Tests malformed envelope cannot fall back to event mode.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void malformedEnvelopeCannotFallBackToEventMode() throws Exception {
        configureCommands();
        when(policy.applyPolicy(message)).thenThrow(new IllegalArgumentException("bad payload"));
        receive();
        verify(commands, never()).invoke(any(), any(), any());
        verifyNoInteractions(events);
    }

    /**
     * Tests unknown command cannot fall back to event mode.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void unknownCommandCannotFallBackToEventMode() throws Exception {
        configureCommands();
        when(policy.applyPolicy(message)).thenReturn(new ClientCommandPolicy.CommandRequest((short) 99, message));
        receive();
        verify(commands, never()).invoke(any(), any(), any());
        verifyNoInteractions(events);
    }

    /**
     * Tests full mailbox does not fall back or terminate receive processing.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void fullMailboxDoesNotFallBackOrTerminateReceiveProcessing() throws Exception {
        configureCommands();
        when(policy.applyPolicy(message)).thenReturn(new ClientCommandPolicy.CommandRequest((short) 42, message));
        when(events.hasSubscriber(ServerEvent.PLAYER_REQUEST_REJECTED)).thenReturn(true);
        when(commands.invoke((short) 42, player, message))
                .thenThrow(new CommandMailboxFullException("full"))
                .thenReturn(true);
        receive();
        receive();
        verify(commands, times(2)).invoke((short) 42, player, message);
        verify(events).emit(ServerEvent.PLAYER_REQUEST_REJECTED, player,
                PlayerRequestRejectionReason.MAILBOX_FULL, (short) 42);
        verify(events, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
    }

    /**
     * Rate-limited commands notify the optional handler with the resolved code, never the message event.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void rateLimitedRequestNotifiesOnlyTheRejectionEvent() throws Exception {
        configureCommands();
        when(policy.applyPolicy(message)).thenReturn(new ClientCommandPolicy.CommandRequest((short) 42, message));
        when(commands.invoke((short) 42, player, message)).thenReturn(false);
        when(events.hasSubscriber(ServerEvent.PLAYER_REQUEST_REJECTED)).thenReturn(true);
        receive();
        verify(events).emit(ServerEvent.PLAYER_REQUEST_REJECTED, player,
                PlayerRequestRejectionReason.RATE_LIMITED, (short) 42);
        verify(events, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
        verify(connection, never()).close();
    }

    /**
     * Without a rejection handler, rejected requests remain ignored without emitting an event.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void noRejectionHandlerDoesNotEmitAnEventOrCloseConnection() throws Exception {
        configureCommands();
        when(policy.applyPolicy(message)).thenReturn(new ClientCommandPolicy.CommandRequest((short) 42, message));
        when(commands.invoke((short) 42, player, message)).thenReturn(false);
        receive();
        verify(events).hasSubscriber(ServerEvent.PLAYER_REQUEST_REJECTED);
        verify(events, never()).emit(eq(ServerEvent.PLAYER_REQUEST_REJECTED), any(), any(), any());
        verify(connection, never()).close();
    }

    /**
     * Tests stale connection never reaches policy.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void staleConnectionNeverReachesPolicy() throws Exception {
        configureCommands();
        when(player.getConnection()).thenReturn(Optional.of(mock(ManagedConnection.class)));
        receive();
        verifyNoInteractions(policy, events);
    }

    /**
     * Closing the lifecycle stops the shared dispatcher and refuses further inbound work.
     *
     * @throws Exception if the internal admission entry point cannot be invoked
     */
    @Test
    void closedLifecycleRejectsNewInboundWorkWithoutFallback() throws Exception {
        configureCommands();
        processor.initialize();
        processor.activate();
        processor.shutdown();
        var method = ConnectionLifecycle.class.getDeclaredMethod("submitIncoming", ReliableConnection.class,
                DataCollection.class, int.class);
        method.setAccessible(true);
        assertFalse((boolean) method.invoke(processor, connection, message, 1));
        verify(commands).stopDispatching(argThat(wait -> wait != null && !wait.isNegative()
                && wait.compareTo(Duration.ofSeconds(EXPECTED_SHUTDOWN_BUDGET_SECONDS)) <= 0));
        verifyNoInteractions(policy, events);
    }
}

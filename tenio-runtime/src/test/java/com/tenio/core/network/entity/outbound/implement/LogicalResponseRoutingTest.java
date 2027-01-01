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

package com.tenio.core.network.entity.outbound.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.command.client.AbstractClientCommandHandler;
import com.tenio.core.command.client.AuthenticatedCommandScope;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.server.Server;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.transport.binding.ConnectionBinding;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Exercises logical response routing behavior through {@code
 * playerResolvesExactAuthenticatedConnection}, {@code
 * playerAddressIsDeduplicatedAcrossRepeatedPreparation}, {@code
 * capturedResponseCannotFollowPhysicalReplacement} and related scenarios.
 */
class LogicalResponseRoutingTest {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 5;

    /**
     * Future wait seconds for this fixture.
     */
    private static final int FUTURE_WAIT_SECONDS = 5;

    /**
     * Creates a test instance for JUnit.
     */
    LogicalResponseRoutingTest() {
        this.server = mock(Server.class);
        this.connections = mock(ConnectionManager.class);
        this.players = mock(PlayerManager.class);
        this.incarnations = new PlayerLifecycleManager();
        this.player = new DefaultPlayer(IDENTITY);
    }

    /**
     * Identity of the player exercised by response routing.
     */
    private static final String IDENTITY = "logical-response-player";
    /**
     * Identifier of the initial test connection.
     */
    private static final long FIRST_CONNECTION = 11L;
    /**
     * Identifier of the replacement test connection.
     */
    private static final long SECOND_CONNECTION = 12L;
    private final Server server;
    private final ConnectionManager connections;
    private final PlayerManager players;
    private final PlayerLifecycleManager incarnations;
    private final Player player;
    private MockedStatic<Server> singleton;

    /**
     * Carries {@code connection}, {@code binding} for {@code LogicalResponseRoutingTest}.
     */
    private record Physical(ReliableConnection connection, ConnectionBinding binding) {
    }

    /**
     * Prepares the fixtures used by each test.
     */
    @BeforeEach
    void setUp() {
        singleton = mockStatic(Server.class);
        singleton.when(Server::getInstance).thenReturn(server);
        when(server.getPlayerLifecycleManager()).thenReturn(incarnations);
        when(server.getConnectionManager()).thenReturn(connections);
        when(server.getPlayerManager()).thenReturn(players);
        when(players.getPlayerByIdentity(IDENTITY)).thenReturn(player);
    }

    /**
     * Releases resources allocated by the test.
     */
    @AfterEach
    void tearDown() {
        singleton.close();
    }

    /**
     * Tests player resolves exact authenticated connection.
     */
    @Test
    void playerResolvesExactAuthenticatedConnection() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        response.prepareRecipients(server, false);
        assertSame(player, response.getRecipientPlayers().iterator().next());
        assertEquals(1, response.getRecipientReliableConnections().size());
        assertSame(first.connection(), response.getRecipientReliableConnections().iterator().next());
        assertSame(player, response.getRecipientPlayers().iterator().next());
    }

    /**
     * Tests player address is deduplicated across repeated preparation.
     */
    @Test
    void playerAddressIsDeduplicatedAcrossRepeatedPreparation() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player).setRecipientPlayer(player).setRecipientPlayer(player);
        response.prepareRecipients(server, false);
        response.prepareRecipients(server, false);
        assertEquals(1, response.getRecipientPlayers().size());
        assertEquals(1, response.getRecipientReliableConnections().size());
    }

    /**
     * Tests captured response cannot follow physical replacement.
     */
    @Test
    void capturedResponseCannotFollowPhysicalReplacement() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        Physical replacement = register(player, SECOND_CONNECTION, false, false);
        assertTrue(incarnations.attach(player, replacement.connection(), replacement.binding()));
        response.prepareRecipients(server, false);
        assertNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientPlayers().isEmpty());
        RuntimeResponse fresh = response();
        fresh.setRecipientPlayer(player);
        fresh.prepareRecipients(server, false);
        assertSame(replacement.connection(), fresh.getRecipientReliableConnections().iterator().next());
    }

    /**
     * Tests response prepared before replacement is rechecked before physical dispatch.
     */
    @Test
    void responsePreparedBeforeReplacementIsRecheckedBeforePhysicalDispatch() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        response.prepareRecipients(server, false);
        assertEquals(1, response.getRecipientReliableConnections().size());
        Physical replacement = register(player, SECOND_CONNECTION, false, false);
        assertTrue(incarnations.attach(player, replacement.connection(), replacement.binding()));
        assertNull(response.getRecipientReliableConnections());
    }

    /**
     * Tests detached address does not acquire A later connection.
     */
    @Test
    void detachedAddressDoesNotAcquireALaterConnection() {
        PlayerIncarnation logical = incarnations.login(player, null, null);
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        response.prepareRecipients(server, false);
        assertSame(player, response.getNonConnectionRecipientPlayers().iterator().next());
        Physical physical = register(player, FIRST_CONNECTION, true, false);
        assertTrue(incarnations.attach(player, physical.connection(), physical.binding()));
        assertNull(response.getNonConnectionRecipientPlayers());
        response.prepareRecipients(server, false);
        assertNull(response.getNonConnectionRecipientPlayers());
        assertNull(response.getRecipientReliableConnections());
    }

    /**
     * Tests permanently closed incarnation cannot target A new player with same identity.
     */
    @Test
    void permanentlyClosedIncarnationCannotTargetANewPlayerWithSameIdentity() {
        PlayerIncarnation old = incarnations.login(player, null, null);
        assertEquals(old.id(), player.getIncarnationId().orElseThrow());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        assertTrue(incarnations.close(player));
        Player successor = new DefaultPlayer(IDENTITY);
        when(players.getPlayerByIdentity(IDENTITY)).thenReturn(successor);
        Physical next = register(successor, SECOND_CONNECTION, true, false);
        incarnations.login(successor, next.connection(), next.binding());
        assertTrue(player.getIncarnationId().isEmpty());
        assertNotEquals(old.id(), successor.getIncarnationId().orElseThrow());
        response.prepareRecipients(server, false);
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getNonConnectionRecipientPlayers());
    }

    /**
     * Tests only datagram never falls back for logical recipients.
     */
    @Test
    void onlyDatagramNeverFallsBackForLogicalRecipients() {
        Physical first = register(player, FIRST_CONNECTION, false, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientPlayer(player);
        response.prepareRecipients(server, false);
        assertNull(response.getRecipientReliableConnections());
        assertNull(response.getRecipientDatagramConnections());
        assertTrue(response.getRecipientPlayers().isEmpty());
    }

    /**
     * Tests logical datagram selection uses the current captured physical association.
     */
    @Test
    void logicalDatagramSelectionUsesTheCurrentCapturedPhysicalAssociation() {
        Physical first = register(player, FIRST_CONNECTION, true, true);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.route(DeliveryRoute.PREFER_DATAGRAM).setRecipientPlayer(player);
        response.prepareRecipients(server, false);
        assertSame(first.connection(), response.getRecipientDatagramConnections().iterator().next());
        assertNull(response.getRecipientReliableConnections());
        response.route(DeliveryRoute.RELIABLE).prepareRecipients(server, false);
        assertSame(first.connection(), response.getRecipientReliableConnections().iterator().next());
        assertNull(response.getRecipientDatagramConnections());
        assertThrows(NullPointerException.class, () -> response.route(null));
    }

    /**
     * Tests mixed logical and physical targets are rejected.
     */
    @Test
    void mixedLogicalAndPhysicalTargetsAreRejected() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        assertThrows(IllegalStateException.class, () -> response.setRecipientConnection(first.connection()));
        RuntimeResponse physical = response();
        physical.setRecipientConnection(first.connection());
        assertThrows(IllegalStateException.class, () -> physical.setRecipientPlayer(player));
    }

    /**
     * Tests logical targets cannot close A replacement connection.
     */
    @Test
    void logicalTargetsCannotCloseAReplacementConnection() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        assertThrows(IllegalStateException.class, response::writeThenClose);
        assertThrows(IllegalStateException.class, () -> response.prepareRecipients(server, true));
        assertTrue(incarnations.isCurrent(player, first.connection()));
    }

    /**
     * Tests explicit final reply remains reliable even with datagram preference.
     */
    @Test
    void explicitFinalReplyRemainsReliableEvenWithDatagramPreference() {
        Physical physical = register(player, FIRST_CONNECTION, true, true);
        RuntimeResponse response = response();
        response.route(DeliveryRoute.PREFER_DATAGRAM).setRecipientConnection(physical.connection());
        response.writeThenClose();
        assertSame(physical.connection(), response.getRecipientReliableConnections().iterator().next());
        assertNull(response.getRecipientDatagramConnections());
        verify(ManagedConnection.require(physical.connection())).markCloseAfterPendingWrite();
        verify(server).write(response, true);
        RuntimeResponse datagramOnly = response();
        datagramOnly.route(DeliveryRoute.DATAGRAM_ONLY).setRecipientConnection(physical.connection());
        assertThrows(IllegalStateException.class, datagramOnly::writeThenClose);
    }

    /**
     * Tests missing registered physical token never falls back to player connection.
     */
    @Test
    void missingRegisteredPhysicalTokenNeverFallsBackToPlayerConnection() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        RuntimeResponse response = response();
        response.setRecipientPlayer(player);
        first.binding().retire();
        response.prepareRecipients(server, false);
        assertNull(response.getRecipientReliableConnections());
        assertTrue(response.getRecipientPlayers().isEmpty());
    }

    /**
     * Tests running old command cannot retarget A response created after replacement.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void runningOldCommandCannotRetargetAResponseCreatedAfterReplacement() throws Exception {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        var owner = incarnations.capture(logical).orElseThrow();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var reply = new AtomicReference<RuntimeResponse>();
        var commands = new ClientCommandManager();
        commands.registerCommand((short) 71, new AbstractClientCommandHandler<Player, DataCollection>() {
            @Override
            public void execute(Player sender, DataCollection data) {
                entered.countDown();
                try {
                    if (!release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("test did not release command");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                var captured = AuthenticatedCommandScope.forPlayer(sender).orElseThrow();
                assertSame(owner.incarnation(), captured.incarnation());
                assertEquals(owner.generation(), captured.generation());
                RuntimeResponse oldReply = LogicalResponseRoutingTest.response();
                oldReply.setRecipientPlayer(sender);
                reply.set(oldReply);
            }
        });
        try (var executor = Executors.newSingleThreadExecutor()) {
            var invocation = executor.submit(() -> {
                commands.invokeAuthenticated((short) 71, player, null, incarnations, first.connection(), owner);
                return AuthenticatedCommandScope.forPlayer(player).isEmpty();
            });
            try {
                assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
                Physical replacement = register(player, SECOND_CONNECTION, false, false);
                assertTrue(incarnations.attach(player, replacement.connection(), replacement.binding()));
            } finally {
                release.countDown();
            }
            assertTrue(invocation.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS));
            reply.get().prepareRecipients(server, false);
            assertNull(reply.get().getRecipientReliableConnections());
        } finally {
            release.countDown();
            commands.clear();
        }
    }

    /**
     * Tests synchronous event scope keeps reply on the actual sender generation.
     */
    @Test
    void synchronousEventScopeKeepsReplyOnTheActualSenderGeneration() {
        Physical first = register(player, FIRST_CONNECTION, true, false);
        PlayerIncarnation logical = incarnations.login(player, first.connection(), first.binding());
        var owner = incarnations.capture(logical).orElseThrow();
        RuntimeResponse reply = response();
        assertTrue(AuthenticatedCommandScope.runIfCurrent(incarnations, player, first.connection(), owner, () -> {
            Physical replacement = register(player, SECOND_CONNECTION, false, false);
            assertTrue(incarnations.attach(player, replacement.connection(), replacement.binding()));
            reply.setRecipientPlayer(player);
        }));
        assertTrue(AuthenticatedCommandScope.forPlayer(player).isEmpty());
        assertFalse(AuthenticatedCommandScope.runIfCurrent(incarnations, player, first.connection(), owner,
                () -> { throw new AssertionError("stale event ran"); }));
        reply.prepareRecipients(server, false);
        assertNull(reply.getRecipientReliableConnections());
    }

    private Physical register(Player owner, long id, boolean stream, boolean datagram) {
        ReliableConnection connection = mock(ManagedConnection.class);
        ConnectionBinding binding = new ConnectionBinding();
        when(connection.getId()).thenReturn(id);
        when(connection.getName()).thenReturn(IDENTITY);
        when(connection.isActivated()).thenReturn(true);
        when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
        when(connection.hasReliableRoute()).thenReturn(true);
        var connectionDatagram = mock(DatagramConnection.class);
        when(connectionDatagram.isAvailable()).thenReturn(datagram);
        when(connection.getDatagramConnection()).thenReturn(Optional.of(connectionDatagram));
        when(connections.getConnectionById(id)).thenReturn(connection);
        when(connections.getConnectionBinding(id)).thenReturn(Optional.of(binding));
        PlayerOwnership.require(owner).setConnection(connection);
        return new Physical(connection, binding);
    }

    private static RuntimeResponse response() {
        return (RuntimeResponse) new RuntimeResponse();
    }
}

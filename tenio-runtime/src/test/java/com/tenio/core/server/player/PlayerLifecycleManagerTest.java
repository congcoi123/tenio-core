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

package com.tenio.core.server.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.entity.internal.PlayerIncarnation;
import com.tenio.core.transport.binding.ConnectionBinding;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Exercises runtime incarnation manager behavior through {@code preAuthenticationDoesNotCreateAIncarnation}, {@code
 * ordinaryAuthenticationPublishesOneLogicalOwner}, {@code detachedIncarnationSurvivesReplacementWithSameIdentifier} and
 * related scenarios.
 */
class PlayerLifecycleManagerTest {

    /**
     * Creates a test instance for JUnit.
     */
    PlayerLifecycleManagerTest() {
        this.incarnations = new PlayerLifecycleManager();
        this.player = new DefaultPlayer(PLAYER);
    }

    /**
     * Identity of the player used in the test.
     */
    private static final String PLAYER = "runtime-player";
    /**
     * Identifier of the initial test connection.
     */
    private static final long FIRST_CONNECTION = 11L;
    /**
     * Identifier of the replacement test connection.
     */
    private static final long SECOND_CONNECTION = 12L;
    private final PlayerLifecycleManager incarnations;
    private final Player player;

    /**
     * Tests pre authentication does not create A incarnation.
     */
    @Test
    void preAuthenticationDoesNotCreateAIncarnation() {
        var physical = new ConnectionBinding();
        assertTrue(physical.incarnation().isEmpty());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
        assertTrue(incarnations.find(PLAYER).isEmpty());
    }

    /**
     * Tests ordinary authentication publishes one logical owner.
     */
    @Test
    void ordinaryAuthenticationPublishesOneLogicalOwner() {
        var physical = new ConnectionBinding();
        var connection = attachPhysical(player, FIRST_CONNECTION);
        var logical = incarnations.login(player, connection, physical);
        assertEquals(PlayerIncarnation.State.ACTIVE, logical.state());
        assertSame(logical, PlayerOwnership.incarnationOf(player).orElseThrow());
        assertSame(logical, incarnations.find(PLAYER).orElseThrow());
        assertSame(logical, physical.incarnation().orElseThrow());
        assertTrue(incarnations.isCurrent(player, connection));
        assertFalse(incarnations.close(player));
    }

    /**
     * Tests detached incarnation survives replacement with the same lifetime identifier.
     */
    @Test
    void detachedIncarnationSurvivesReplacementWithSameIdentifier() {
        var first = attachPhysical(player, FIRST_CONNECTION);
        var firstBinding = new ConnectionBinding();
        var logical = incarnations.login(player, first, firstBinding);
        String originalId = logical.id();
        assertTrue(incarnations.detach(first.getId(), firstBinding));
        firstBinding.retire();
        PlayerOwnership.require(player).setConnection(null);
        assertSame(logical, PlayerOwnership.incarnationOf(player).orElseThrow());
        assertTrue(incarnations.currentBinding(PLAYER).isEmpty());
        var second = attachPhysical(player, SECOND_CONNECTION);
        var secondBinding = new ConnectionBinding();
        assertTrue(incarnations.attach(player, second, secondBinding));
        assertSame(logical, secondBinding.incarnation().orElseThrow());
        assertEquals(originalId, secondBinding.incarnation().orElseThrow().id());
        assertTrue(incarnations.isCurrent(player, second));
        assertFalse(incarnations.isCurrent(player, first));
    }

    /**
     * Tests stale physical close cannot detach an active replacement.
     */
    @Test
    void stalePhysicalCloseCannotDetachAnActiveReplacement() {
        var first = attachPhysical(player, FIRST_CONNECTION);
        var firstBinding = new ConnectionBinding();
        PlayerIncarnation logical = incarnations.login(player, first, firstBinding);
        var firstToken = firstBinding.playerAssociation().orElseThrow();
        var second = attachPhysical(player, SECOND_CONNECTION);
        var secondBinding = new ConnectionBinding();
        assertTrue(incarnations.attach(player, second, secondBinding));
        assertFalse(incarnations.detach(first.getId(), firstBinding));
        firstBinding.retire();
        assertFalse(firstBinding.associate(firstToken));
        assertSame(logical, incarnations.currentBinding(PLAYER).orElseThrow().incarnation());
        assertTrue(incarnations.isCurrent(player, second));
    }

    /**
     * Tests new login cannot adopt closed logical incarnation.
     */
    @Test
    void newLoginCannotAdoptClosedLogicalIncarnation() {
        PlayerIncarnation old = incarnations.login(player, null, null);
        var oldClaim = incarnations.claimRecovery(player).orElseThrow();
        assertTrue(incarnations.close(player));
        assertEquals(PlayerIncarnation.State.CLOSED, old.state());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
        Player successor = new DefaultPlayer(PLAYER);
        PlayerIncarnation next = incarnations.login(successor, null, null);
        assertNotSame(old, next);
        assertNotEquals(old.id(), next.id());
        assertFalse(incarnations.finishRecovery(oldClaim));
        assertFalse(incarnations.close(player));
        assertSame(next, incarnations.find(PLAYER).orElseThrow());
    }

    /**
     * Tests duplicate identity does not replace current incarnation.
     */
    @Test
    void duplicateIdentityDoesNotReplaceCurrentIncarnation() {
        PlayerIncarnation logical = incarnations.login(player, null, null);
        Player duplicate = new DefaultPlayer(PLAYER);
        assertThrows(IllegalStateException.class, () -> incarnations.login(duplicate, null, null));
        assertTrue(PlayerOwnership.incarnationOf(duplicate).isEmpty());
        assertSame(logical, incarnations.find(PLAYER).orElseThrow());
    }

    /**
     * Tests retired initial physical binding rolls back login.
     */
    @Test
    void retiredInitialPhysicalBindingRollsBackLogin() {
        var connection = attachPhysical(player, FIRST_CONNECTION);
        var binding = new ConnectionBinding();
        binding.retire();
        assertThrows(IllegalStateException.class, () -> incarnations.login(player, connection, binding));
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
        assertTrue(incarnations.currentBinding(PLAYER).isEmpty());
        assertTrue(incarnations.find(PLAYER).isEmpty());
    }

    /**
     * Tests connection retired after publication cannot leave an owner.
     */
    @Test
    void connectionRetiredAfterPublicationCannotLeaveAnOwner() {
        var connection = attachPhysical(player, FIRST_CONNECTION);
        var binding = new ConnectionBinding();
        when(connection.isActivated()).thenReturn(true, true).thenAnswer(call -> {
            binding.retire();
            return true;
        });
        assertThrows(IllegalStateException.class, () -> incarnations.login(player, connection, binding));
        assertTrue(binding.incarnation().isEmpty());
        assertTrue(incarnations.find(PLAYER).isEmpty());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
    }

    /**
     * Tests exact recovery claim survives physical replacement.
     */
    @Test
    void exactRecoveryClaimSurvivesPhysicalReplacement() {
        var first = attachPhysical(player, FIRST_CONNECTION);
        var firstBinding = new ConnectionBinding();
        var logical = incarnations.login(player, first, firstBinding);
        var claim = incarnations.claimRecovery(player).orElseThrow();
        assertTrue(incarnations.detach(first.getId(), firstBinding));
        PlayerOwnership.require(player).setConnection(null);
        var second = attachPhysical(player, SECOND_CONNECTION);
        assertTrue(incarnations.attach(player, second, new ConnectionBinding()));
        assertTrue(incarnations.finishRecovery(claim));
        assertFalse(incarnations.abortRecovery(claim));
        assertSame(logical, PlayerOwnership.incarnationOf(player).orElseThrow());
        assertEquals(PlayerIncarnation.State.ACTIVE, logical.state());
    }

    /**
     * Tests runtime shutdown closes retained incarnations.
     */
    @Test
    void runtimeShutdownClosesRetainedConnections() {
        PlayerIncarnation logical = incarnations.login(player, null, null);
        incarnations.shutdown(List.of(player));
        assertEquals(PlayerIncarnation.State.CLOSED, logical.state());
        assertTrue(incarnations.find(PLAYER).isEmpty());
        assertTrue(player.getIncarnationId().isEmpty());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
    }

    private static ReliableConnection attachPhysical(Player player, long connectionId) {
        ReliableConnection connection = mock(ManagedConnection.class);
        when(connection.getId()).thenReturn(connectionId);
        when(connection.getName()).thenReturn(player.getIdentity());
        when(connection.isActivated()).thenReturn(true);
        when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
        PlayerOwnership.require(player).setConnection(connection);
        return connection;
    }
}

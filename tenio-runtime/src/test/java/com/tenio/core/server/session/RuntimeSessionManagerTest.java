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

package com.tenio.core.server.session;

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
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.session.internal.PlayerIncarnation;
import com.tenio.core.transport.session.ConnectionBinding;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Exercises runtime session manager behavior through {@code preAuthenticationDoesNotCreateASession}, {@code
 * ordinaryAuthenticationPublishesOneLogicalOwner}, {@code detachedSessionSurvivesReplacementAndKeepsMetadata} and
 * related scenarios.
 */
class RuntimeSessionManagerTest {

    /**
     * Creates a test instance for JUnit.
     */
    RuntimeSessionManagerTest() {
    }

    private static final String PLAYER = "runtime-player";
    private static final long FIRST_CONNECTION = 11L;
    private static final long SECOND_CONNECTION = 12L;
    private final PlayerLifecycleManager sessions = new PlayerLifecycleManager();
    private final Player player = DefaultPlayer.newInstance(PLAYER);

    /**
     * Tests pre authentication does not create A session.
     */
    @Test
    void preAuthenticationDoesNotCreateASession() {
        var physical = new ConnectionBinding();
        assertTrue(physical.session().isEmpty());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
        assertTrue(sessions.find(PLAYER).isEmpty());
    }

    /**
     * Tests ordinary authentication publishes one logical owner.
     */
    @Test
    void ordinaryAuthenticationPublishesOneLogicalOwner() {
        var physical = new ConnectionBinding();
        var connection = attachPhysical(player, FIRST_CONNECTION);
        var logical = sessions.login(player, connection, physical);
        assertEquals(PlayerIncarnation.State.ACTIVE, logical.state());
        assertSame(logical, PlayerOwnership.incarnationOf(player).orElseThrow());
        assertSame(logical, sessions.find(PLAYER).orElseThrow());
        assertSame(logical, physical.session().orElseThrow());
        assertTrue(sessions.isCurrent(player, connection));
        assertFalse(sessions.close(player));
    }

    /**
     * Tests detached session survives replacement and keeps metadata.
     */
    @Test
    void detachedSessionSurvivesReplacementAndKeepsMetadata() {
        var first = attachPhysical(player, FIRST_CONNECTION);
        var firstBinding = new ConnectionBinding();
        var logical = sessions.login(player, first, firstBinding);
        logical.putAttribute("marker", "retained");
        assertTrue(sessions.detach(first.getId(), firstBinding));
        firstBinding.retire();
        PlayerOwnership.require(player).setConnection(null);
        assertSame(logical, PlayerOwnership.incarnationOf(player).orElseThrow());
        assertTrue(sessions.currentBinding(PLAYER).isEmpty());
        var second = attachPhysical(player, SECOND_CONNECTION);
        var secondBinding = new ConnectionBinding();
        assertTrue(sessions.attach(player, second, secondBinding));
        assertSame(logical, secondBinding.session().orElseThrow());
        assertEquals("retained", logical.attributes().get("marker"));
        assertTrue(sessions.isCurrent(player, second));
        assertFalse(sessions.isCurrent(player, first));
    }

    /**
     * Tests stale physical close cannot detach an active replacement.
     */
    @Test
    void stalePhysicalCloseCannotDetachAnActiveReplacement() {
        var first = attachPhysical(player, FIRST_CONNECTION);
        var firstBinding = new ConnectionBinding();
        PlayerIncarnation logical = sessions.login(player, first, firstBinding);
        var firstToken = firstBinding.playerAssociation().orElseThrow();
        var second = attachPhysical(player, SECOND_CONNECTION);
        var secondBinding = new ConnectionBinding();
        assertTrue(sessions.attach(player, second, secondBinding));
        assertFalse(sessions.detach(first.getId(), firstBinding));
        firstBinding.retire();
        assertFalse(firstBinding.associate(firstToken));
        assertSame(logical, sessions.currentBinding(PLAYER).orElseThrow().session());
        assertTrue(sessions.isCurrent(player, second));
    }

    /**
     * Tests new login cannot adopt closed logical incarnation.
     */
    @Test
    void newLoginCannotAdoptClosedLogicalIncarnation() {
        PlayerIncarnation old = sessions.login(player, null, null);
        var oldClaim = sessions.claimRecovery(player).orElseThrow();
        assertTrue(sessions.close(player));
        assertEquals(PlayerIncarnation.State.CLOSED, old.state());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
        Player successor = DefaultPlayer.newInstance(PLAYER);
        PlayerIncarnation next = sessions.login(successor, null, null);
        assertNotSame(old, next);
        assertNotEquals(old.id(), next.id());
        assertFalse(sessions.finishRecovery(oldClaim));
        assertFalse(sessions.close(player));
        assertSame(next, sessions.find(PLAYER).orElseThrow());
    }

    /**
     * Tests duplicate identity does not replace current session.
     */
    @Test
    void duplicateIdentityDoesNotReplaceCurrentSession() {
        PlayerIncarnation logical = sessions.login(player, null, null);
        Player duplicate = DefaultPlayer.newInstance(PLAYER);
        assertThrows(IllegalStateException.class, () -> sessions.login(duplicate, null, null));
        assertTrue(PlayerOwnership.incarnationOf(duplicate).isEmpty());
        assertSame(logical, sessions.find(PLAYER).orElseThrow());
    }

    /**
     * Tests retired initial physical binding rolls back login.
     */
    @Test
    void retiredInitialPhysicalBindingRollsBackLogin() {
        var connection = attachPhysical(player, FIRST_CONNECTION);
        var binding = new ConnectionBinding();
        binding.retire();
        assertThrows(IllegalStateException.class, () -> sessions.login(player, connection, binding));
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
        assertTrue(sessions.currentBinding(PLAYER).isEmpty());
        assertTrue(sessions.find(PLAYER).isEmpty());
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
        assertThrows(IllegalStateException.class, () -> sessions.login(player, connection, binding));
        assertTrue(binding.session().isEmpty());
        assertTrue(sessions.find(PLAYER).isEmpty());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
    }

    /**
     * Tests exact recovery claim survives physical replacement.
     */
    @Test
    void exactRecoveryClaimSurvivesPhysicalReplacement() {
        var first = attachPhysical(player, FIRST_CONNECTION);
        var firstBinding = new ConnectionBinding();
        var logical = sessions.login(player, first, firstBinding);
        var claim = sessions.claimRecovery(player).orElseThrow();
        assertTrue(sessions.detach(first.getId(), firstBinding));
        PlayerOwnership.require(player).setConnection(null);
        var second = attachPhysical(player, SECOND_CONNECTION);
        assertTrue(sessions.attach(player, second, new ConnectionBinding()));
        assertTrue(sessions.finishRecovery(claim));
        assertFalse(sessions.abortRecovery(claim));
        assertSame(logical, PlayerOwnership.incarnationOf(player).orElseThrow());
        assertEquals(PlayerIncarnation.State.ACTIVE, logical.state());
    }

    /**
     * Tests runtime shutdown closes retained sessions.
     */
    @Test
    void runtimeShutdownClosesRetainedSessions() {
        PlayerIncarnation logical = sessions.login(player, null, null);
        sessions.shutdown(List.of(player));
        assertEquals(PlayerIncarnation.State.CLOSED, logical.state());
        assertTrue(sessions.find(PLAYER).isEmpty());
        assertTrue(player.getIncarnationId().isEmpty());
        assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
    }

    private static Connection attachPhysical(Player player, long connectionId) {
        Connection connection = mock(ConnectionContext.class);
        when(connection.getId()).thenReturn(connectionId);
        when(connection.getName()).thenReturn(player.getIdentity());
        when(connection.isActivated()).thenReturn(true);
        when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
        PlayerOwnership.require(player).setConnection(connection);
        return connection;
    }
}

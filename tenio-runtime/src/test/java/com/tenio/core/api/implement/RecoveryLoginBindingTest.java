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

package com.tenio.core.api.implement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.recovery.RecoveryManager;
import com.tenio.core.server.Server;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.transport.binding.ConnectionBinding;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises recovery login binding behavior through {@code
 * directLoginPublishesRecoverableLogicalOwnerBeforeApplicationLoginEvent}, {@code
 * customPlayerLoginHasSameRecoveryBinding}, {@code racingCloseCannotPublishSuccessfulLoginOrLeaveCurrentOwner} and
 * related scenarios.
 */
class RecoveryLoginBindingTest {

  /**
   * Creates a test instance for JUnit.
   */
  RecoveryLoginBindingTest() {
    this.server = mock(Server.class);
    this.players = mock(PlayerManager.class);
    this.events = mock(EventManager.class);
    this.connections = mock(ConnectionManager.class);
    this.player = new DefaultPlayer("alice");
    this.connection = mock(ManagedConnection.class);
    this.registry = new PlayerLifecycleManager();
    this.physical = new ConnectionBinding();
  }
  private final Server server;
  private final PlayerManager players;
  private final EventManager events;
  private final ConnectionManager connections;
  private final Player player;
  private final ReliableConnection connection;
  private final PlayerLifecycleManager registry;
  private final ConnectionBinding physical;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    when(server.getPlayerManager()).thenReturn(players);
    when(server.getEventManager()).thenReturn(events);
    when(server.getConnectionManager()).thenReturn(connections);
    when(server.getPlayerLifecycleManager()).thenReturn(registry);
    var recovery = mock(RecoveryManager.class);
    when(server.getRecoveryManager()).thenReturn(recovery);
    when(players.createPlayerWithConnection("alice", connection)).thenReturn(player);
    when(players.getPlayerByIdentity("alice")).thenReturn(player);
    PlayerOwnership.require(player).setConnection(connection);
    when(connection.getId()).thenReturn(7L);
    when(connection.getName()).thenReturn("alice");
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    when(connections.getConnectionBinding(7L)).thenReturn(Optional.of(physical));

  }

  /**
   * Tests direct login publishes recoverable logical owner before application login event.
   */
  @Test
  void directLoginPublishesRecoverableLogicalOwnerBeforeApplicationLoginEvent() {
    doAnswer(ignored -> {
      var association = physical.playerAssociation().orElseThrow();
      var bound = registry.currentBinding("alice").orElseThrow();
      assertEquals(7L, bound.physicalConnectionId());
      assertSame(bound.incarnation(), association.incarnation());
      assertSame(bound.incarnation(), PlayerOwnership.incarnationOf(player).orElseThrow());
      assertEquals(bound.generation(), association.generation());
      return null;
    }).when(events).emit(ServerEvent.PLAYER_LOGIN, player);

    new RuntimeServerApi(server).login("alice", connection);
    verify(events).emit(ServerEvent.PLAYER_LOGIN, player);
  }

  /**
   * Tests custom player login has same recovery binding.
   */
  @Test
  void customPlayerLoginHasSameRecoveryBinding() {
    new RuntimeServerApi(server).login(player);
    verify(players).addPlayer(player);
    assertSame(registry.find("alice").orElseThrow(), physical.incarnation().orElseThrow());
    verify(events).emit(ServerEvent.PLAYER_LOGIN, player);
  }

  /**
   * Tests racing close cannot publish successful login or leave current owner.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void racingCloseCannotPublishSuccessfulLoginOrLeaveCurrentOwner() throws Exception {
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true, true, false);
    assertThrows(IllegalStateException.class,
        () -> new RuntimeServerApi(server).login("alice", connection));
    assertFalse(registry.currentBinding("alice").isPresent());
    assertFalse(physical.playerAssociation().isPresent());
    assertTrue(PlayerOwnership.incarnationOf(player).isEmpty());
    assertTrue(registry.find("alice").isEmpty());
    verify(events, never()).emit(ServerEvent.PLAYER_LOGIN, player);
    verify(connection).close(ConnectionDisconnectMode.REFUSED_CONNECTION,
        PlayerDisconnectMode.CONNECTION_LOST);
  }

  /**
   * Tests ordinary login without recovery has the same logical owner.
   */
  @Test
  void ordinaryLoginWithoutRecoveryHasTheSameLogicalOwner() {
    when(server.getRecoveryManager()).thenReturn(null);
    new RuntimeServerApi(server).login("alice", connection);
    assertSame(PlayerOwnership.incarnationOf(player).orElseThrow(), registry.find("alice").orElseThrow());
    assertSame(PlayerOwnership.incarnationOf(player).orElseThrow(), physical.incarnation().orElseThrow());
    verify(events).emit(ServerEvent.PLAYER_LOGIN, player);
  }

  /**
   * Tests server side login has A connection without A physical owner.
   */
  @Test
  void serverSideLoginHasAConnectionWithoutAPhysicalOwner() {
    Player bot = new DefaultPlayer("bot");
    when(players.createPlayer("bot")).thenReturn(bot);
    when(players.getPlayerByIdentity("bot")).thenReturn(bot);
    new RuntimeServerApi(server).login("bot");
    assertSame(PlayerOwnership.incarnationOf(bot).orElseThrow(), registry.find("bot").orElseThrow());
    assertTrue(registry.currentBinding("bot").isEmpty());
    assertEquals(registry.find("bot").orElseThrow().id(), bot.getIncarnationId().orElseThrow());
    assertFalse(bot.isReconnectGracePeriodExpired());
    verify(events).emit(ServerEvent.PLAYER_LOGIN, bot);
  }
}

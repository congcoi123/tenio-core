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

package com.tenio.core.scheduler.task;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Exercises auto scan alive main connection task behavior through {@code closesAtDeadlineUsingConnectionLostPolicy},
 * {@code verifyNoInteractionsExceptRead}, {@code recentTcpTrafficKeepsSessionAlive} and related scenarios.
 */
class AutoScanAliveMainConnectionTaskTest {

    /**
     * Creates a test instance for JUnit.
     */
    AutoScanAliveMainConnectionTaskTest() {
    }

  private AutoScanAliveMainConnectionTask task;
  private PlayerManager players;
  private Player player;
  private Connection session;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    task = new AutoScanAliveMainConnectionTask();
    players = mock(PlayerManager.class);
    player = mock(PlayerOwnership.class);
    session = mock(ConnectionContext.class);
    task.setPlayerManager(players);
    task.setTimeoutSeconds(30);
    when(players.getSnapshotPlayersList()).thenReturn(List.of(player));
    when(player.getConnection()).thenReturn(Optional.of(session));
    when(session.isStream()).thenReturn(true);
    when(session.isActivated()).thenReturn(true);
    when(session.getLastReliableReadTime()).thenReturn(1000L);
  }

  /**
   * Tests closes at deadline using connection lost policy.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void closesAtDeadlineUsingConnectionLostPolicy() throws IOException {
    task.scan(31000L);
    verify(session).close(ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.CONNECTION_LOST);
    verifyNoInteractionsExceptRead();
  }

  private void verifyNoInteractionsExceptRead() {
    // No logout, registry removal or application room operation belongs in this task.
    verify(players).getSnapshotPlayersList();
    verifyNoMoreInteractions(players);
  }

  /**
   * Tests recent tcp traffic keeps session alive.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void recentTcpTrafficKeepsSessionAlive() throws IOException {
    task.scan(30999L);
    verify(session, never()).close(any(), any());
  }

  /**
   * Tests renewed reliable timestamp extends deadline.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void renewedReliableTimestampExtendsDeadline() throws IOException {
    when(session.getLastReliableReadTime()).thenReturn(30000L);
    task.scan(31000L);
    verify(session, never()).close(any(), any());
  }

  /**
   * Tests general reads and outbound writes cannot conceal silent tcp.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void generalReadsAndOutboundWritesCannotConcealSilentTcp() throws IOException {
    when(session.getLastReadTime()).thenReturn(31000L);
    when(session.getLastWriteTime()).thenReturn(31000L);
    task.scan(31000L);
    verify(session).close(ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.CONNECTION_LOST);
    verify(session, never()).getLastReadTime();
    verify(session, never()).getLastWriteTime();
  }

  /**
   * Tests skips detached player.
   */
  @Test
  void skipsDetachedPlayer() {
    when(player.getConnection()).thenReturn(Optional.empty());
    task.scan(31000L);
    verifyNoInteractions(session);
  }

  /**
   * Tests skips inactive session.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void skipsInactiveSession() throws IOException {
    when(session.isActivated()).thenReturn(false);
    task.scan(31000L);
    verify(session, never()).close(any(), any());
  }

  /**
   * Tests skips non tcp primary session.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void skipsNonTcpPrimarySession() throws IOException {
    when(session.isStream()).thenReturn(false);
    task.scan(31000L);
    verify(session, never()).close(any(), any());
  }

  /**
   * Tests skips replaced session.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void skipsReplacedSession() throws IOException {
    Connection replacement = mock(ConnectionContext.class);
    when(player.getConnection()).thenReturn(Optional.of(session), Optional.of(replacement));
    task.scan(31000L);
    verify(session, never()).close(any(), any());
    verifyNoInteractions(replacement);
  }

  /**
   * Tests skips future read timestamp after clock adjustment.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void skipsFutureReadTimestampAfterClockAdjustment() throws IOException {
    when(session.getLastReliableReadTime()).thenReturn(40000L);
    task.scan(31000L);
    verify(session, never()).close(any(), any());
  }

  /**
   * Tests continues after one close fails.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void continuesAfterOneCloseFails() throws IOException {
    Player other = mock(PlayerOwnership.class);
    Connection otherSession = mock(ConnectionContext.class);
    when(other.getConnection()).thenReturn(Optional.of(otherSession));
    when(otherSession.isStream()).thenReturn(true);
    when(otherSession.isActivated()).thenReturn(true);
    when(players.getSnapshotPlayersList()).thenReturn(List.of(player, other));
    doThrow(new IOException("failed close")).when(session).close(any(), any());
    task.scan(31000L);
    verify(otherSession).close(ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.CONNECTION_LOST);
  }

  /**
   * Tests zero timeout skips player registry.
   */
  @Test
  void zeroTimeoutSkipsPlayerRegistry() {
    task.setTimeoutSeconds(0);
    task.scan(Long.MAX_VALUE);
    verifyNoInteractions(players);
  }

  /**
   * Tests rejects negative timeout.
   */
  @Test
  void rejectsNegativeTimeout() {
    assertThrows(IllegalArgumentException.class, () -> task.setTimeoutSeconds(-1));
  }

  /**
   * Tests supports large timeout without integer overflow.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void supportsLargeTimeoutWithoutIntegerOverflow() throws IOException {
    task.setTimeoutSeconds(Integer.MAX_VALUE);
    task.scan(31000L);
    verify(session, never()).close(any(), any());
  }

  /**
   * Tests continues after one player lookup throws runtime exception.
   *
   * @throws IOException if the fixture operation fails
   */
  @Test
  void continuesAfterOnePlayerLookupThrowsRuntimeException() throws IOException {
    Player brokenPlayer = mock(PlayerOwnership.class);
    when(brokenPlayer.getConnection()).thenThrow(new IllegalStateException("player unavailable"));
    when(players.getSnapshotPlayersList()).thenReturn(List.of(brokenPlayer, player));

    assertDoesNotThrow(() -> task.scan(31000L));

    verify(session).close(ConnectionDisconnectMode.IDLE, PlayerDisconnectMode.CONNECTION_LOST);
  }
}

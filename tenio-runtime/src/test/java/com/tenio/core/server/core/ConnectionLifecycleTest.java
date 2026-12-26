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

import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.service.admission.BoundedAdmission;
import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Exercises connection lifecycle behavior through {@code processSessionWillBeClosed}, {@code
 * processSessionWillBeClosed}, {@code processSessionReadMessage} and related scenarios.
 */
@DisplayName("Unit Test Cases For ConnectionLifecycleImpl")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class ConnectionLifecycleTest {

    /**
     * Creates a test instance for JUnit.
     */
    public ConnectionLifecycleTest() {
    }

  private static final String PLAYER_IDENTITY = "test-player";
  private static final int MAX_PLAYERS = 100;
  private static final SocketAddress REMOTE_ADDRESS = new InetSocketAddress("localhost", 8080);
  @Mock
  private EventManager eventManager;
  @Mock
  private ServerApi serverApi;
  @Mock
  private DatagramChannelManager datagramChannelManager;
  @Mock
  private ConnectionManager sessionManager;
  @Mock
  private PlayerManager playerManager;
  @Mock
  private ConnectionContext session;
  @Mock
  private PlayerOwnership player;
  @Mock
  private DataCollection message;
  @Mock
  private DatagramSender datagramChannel;
  @Mock
  private NetworkReaderStatistic networkReaderStatistic;
  @Mock
  private NetworkWriterStatistic networkWriterStatistic;
  private ConnectionLifecycleImpl processor;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  public void setUp() {
    processor = ConnectionLifecycleImpl.newInstance(eventManager, serverApi, datagramChannelManager);
    processor.setConnectionManager(sessionManager);
    processor.setPlayerManager(playerManager);
    processor.setMaxNumberPlayers(MAX_PLAYERS);
    processor.setKeepPlayerOnDisconnection(false);
    processor.setNetworkReaderStatistic(networkReaderStatistic);
    processor.setNetworkWriterStatistic(networkWriterStatistic);
    processor.initialize();
    processor.subscribe(true, true);

    // Set up common session behavior
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE))
        .thenReturn(true);
    when(ConnectionContext.require(session).beginPlayerAssociationClose()).thenReturn(true);
    when(ConnectionContext.require(session).associatePlayer(player))
        .thenReturn(true);
    when(session.getName())
        .thenReturn(PLAYER_IDENTITY);
    when(session.isStream())
        .thenReturn(true);
    when(player.getConnection())
        .thenReturn(Optional.of(session));
  }

  private void processSessionWillBeClosed(Connection session) throws Exception {
    processSessionWillBeClosed(session, ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
  }

  private void processSessionWillBeClosed(Connection session,
                                          ConnectionDisconnectMode connectionDisconnectMode,
                                          PlayerDisconnectMode playerDisconnectMode) throws Exception {
    Method method =
        ConnectionLifecycleImpl.class.getDeclaredMethod("processSessionWillBeClosed",
            Connection.class, ConnectionDisconnectMode.class, PlayerDisconnectMode.class);
    method.setAccessible(true);
    method.invoke(processor, session, connectionDisconnectMode, playerDisconnectMode);
  }

  private void processSessionReadMessage(Connection session, DataCollection message) throws Exception {
    Method method =
            ConnectionLifecycleImpl.class.getDeclaredMethod("processSessionReadMessage",
                    Connection.class, DataCollection.class);
    method.setAccessible(true);
    method.invoke(processor, session, message);
  }

  /**
   * A delayed retry callback cannot publish a login after teardown.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void shutdownFencesLateRetryResult() throws Exception {
    var entered = new CountDownLatch(1);
    var resume = new CountDownLatch(1);
    when(session.isActivated()).thenReturn(true);
    when(eventManager.emit(ServerEvent.PLAYER_CONNECTION_RETRY, session, message)).thenAnswer(invocation -> {
      entered.countDown();
      assertTrue(resume.await(5, TimeUnit.SECONDS));
      return Optional.of(player);
    });
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending = executor.submit(() -> processor.processLogin(session, message));
      try {
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        processor.shutdown();
      } finally {
        resume.countDown();
      }
      pending.get(5, TimeUnit.SECONDS);
    }
    verify(session, never()).associatePlayer(player);
    verify(eventManager, never()).emit(ServerEvent.PLAYER_CONNECTION_RESUMED, player, session);
  }

  // Connection Handling Tests
  /**
   * Tests establish new connection when below max.
   */
  @Test
  public void shouldEstablishNewConnectionWhenBelowMax() {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS - 1);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(session, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(session), eq(message), eq(ConnectionEstablishedResult.SUCCESS));
  }

  /**
   * Tests reject connection when reached max.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldRejectConnectionWhenReachedMax() throws Exception {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(session, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(session), eq(message), eq(ConnectionEstablishedResult.REACHED_MAX_CONNECTION));
    verify(session).close(eq(ConnectionDisconnectMode.REACHED_MAX_CONNECTION),
        eq(PlayerDisconnectMode.CONNECTION_LOST));
  }

  /**
   * Tests handle player reconnection successfully.
   */
  @Test
  public void shouldHandlePlayerReconnectionSuccessfully() {
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(session),
        eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(session));
    when(session.isActivated()).thenReturn(true);
    when(player.isInRoom()).thenReturn(false);

    processor.processLogin(session, message);

    verify(ConnectionContext.require(session)).associatePlayer(player);
    verify(eventManager).emit(eq(ServerEvent.PLAYER_CONNECTION_RESUMED), eq(player), eq(session));
  }

  // Connection Management Tests
  /**
   * Tests handle session will be closed.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleSessionWillBeClosed() throws Exception {
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.isInRoom()).thenReturn(false);
    when(player.getIdentity()).thenReturn(PLAYER_IDENTITY);

    processSessionWillBeClosed(session);

    verify(serverApi).unsubscribeFromAllChannels(player);
    verify(playerManager).removePlayerByIdentity(PLAYER_IDENTITY);
    verify(player).clean();
    verify(ConnectionContext.require(session)).setName(null);
    verify(ConnectionContext.require(session)).remove();
    verify(eventManager).emit(eq(ServerEvent.DISCONNECT_PLAYER), eq(player),
        eq(PlayerDisconnectMode.CLIENT_REQUEST));
    verify(eventManager).emit(eq(ServerEvent.CONNECTION_WILL_BE_CLOSED), eq(session),
        eq(PlayerDisconnectMode.CLIENT_REQUEST));
  }

  /**
   * Tests not disconnect player when closing stale session.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldNotDisconnectPlayerWhenClosingStaleSession() throws Exception {
    Connection newerSession = mock(ConnectionContext.class);
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(newerSession));

    processSessionWillBeClosed(session);

    verify(serverApi, never()).unsubscribeFromAllChannels(player);
    verify(serverApi, never()).leaveRoom(eq(player), any());
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), any(), any());
    verify(PlayerOwnership.require(player), never()).setConnection(null);
    verify(playerManager, never()).removePlayerByIdentity(any());
    verify(ConnectionContext.require(session)).remove();
  }

  /**
   * Tests process session read message.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldProcessSessionReadMessage() throws Exception {
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);

    processSessionReadMessage(session, message);

    verify(ConnectionContext.require(session)).setLastReadTime(any(Long.class));
    verify(ConnectionContext.require(session)).increaseReadMessages();
    verify(eventManager, atLeastOnce()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER),
        eq(player), eq(message));
  }

  // Datagram Channel Tests
  /**
   * Tests handle datagram channel access validation.
   */
  @Test
  public void shouldHandleDatagramChannelAccessValidation() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(session));
    when(session.isStream()).thenReturn(true);
    when(ConnectionContext.require(session).hasManagedStream()).thenReturn(true);
    when(sessionManager.attachAuthenticatedDatagram(datagramChannel, 1, session, REMOTE_ADDRESS)).thenReturn(true);
    when(datagramChannelManager.nextDatagramConveyId()).thenReturn(1);

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);

    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(1), eq(AccessDatagramChannelResult.SUCCESS));
  }

  /**
   * Tests staged udp uses the checked association rather than the legacy writer path.
   */
  @Test
  void stagedUdpUsesTheCheckedAssociationRatherThanTheLegacyWriterPath() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(session));
    when(session.isStream()).thenReturn(true);
    when(ConnectionContext.require(session).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramConveyId()).thenReturn(5);
    when(sessionManager.attachAuthenticatedDatagram(datagramChannel, 5, session, REMOTE_ADDRESS))
        .thenReturn(true);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(sessionManager).attachAuthenticatedDatagram(datagramChannel, 5, session, REMOTE_ADDRESS);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(5), eq(AccessDatagramChannelResult.SUCCESS));
  }

  /**
   * Tests staged udp failed association does not publish A usable convey.
   */
  @Test
  void stagedUdpFailedAssociationDoesNotPublishAUsableConvey() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(session));
    when(session.isStream()).thenReturn(true);
    when(ConnectionContext.require(session).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramConveyId()).thenReturn(5);
    when(sessionManager.attachAuthenticatedDatagram(datagramChannel, 5, session, REMOTE_ADDRESS))
        .thenReturn(false);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.INVALID_SESSION_PROTOCOL));
  }

  /**
   * Tests reject datagram channel access when player not found.
   */
  @Test
  public void shouldRejectDatagramChannelAccessWhenPlayerNotFound() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.empty());

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);

    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(null), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.PLAYER_NOT_FOUND));
  }

  // Configuration Tests
  /**
   * Tests set and get max number players.
   */
  @Test
  public void shouldSetAndGetMaxNumberPlayers() {
    int newMaxPlayers = 200;
    processor.setMaxNumberPlayers(newMaxPlayers);
    when(playerManager.getSnapshotPlayerCount()).thenReturn(newMaxPlayers);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(session, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(session), eq(message), eq(ConnectionEstablishedResult.REACHED_MAX_CONNECTION));
  }

  /**
   * Tests keep player on disconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldKeepPlayerOnDisconnection() throws Exception {
    processor.setKeepPlayerOnDisconnection(true);
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    reset(eventManager); // Clear previous interactions

    processSessionWillBeClosed(session, ConnectionDisconnectMode.LOST_IN_READ,
        PlayerDisconnectMode.CONNECTION_LOST);

    verify(PlayerOwnership.require(player)).setConnection(null);
    verify(serverApi, never()).unsubscribeFromAllChannels(player);
    verify(serverApi, never()).leaveRoom(eq(player), any());
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), eq(player), any());
    verify(playerManager, never()).removePlayerByIdentity(any());
    verify(player, never()).clean();
  }

  /**
   * Tests return early when session not activated.
   */
  @Test
  public void shouldReturnEarlyWhenSessionNotActivated() {
    // session.isActivated() returns false by default in Mockito
    processor.processLogin(session, message);
    verify(eventManager, never()).emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), any(), any());
    verify(eventManager, never()).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        any(), any(), any());
  }

  /**
   * Tests return early when transition state fails.
   */
  @Test
  public void shouldReturnEarlyWhenTransitionStateFails() {
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(false);
    processor.processLogin(session, message);
    verify(eventManager, never()).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        any(), any(), any());
  }

  /**
   * Tests handle session will be closed when not associated to done.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleSessionWillBeClosedWhenNotAssociatedToDone() throws Exception {
    when(ConnectionContext.require(session).beginPlayerAssociationClose()).thenReturn(false);
    processSessionWillBeClosed(session);
    verify(playerManager, never()).getPlayerByIdentity(any());
    verify(ConnectionContext.require(session)).setName(null);
    verify(ConnectionContext.require(session), never()).setAssociatedToPlayer(any());
    verify(ConnectionContext.require(session)).remove();
  }

  /**
   * Tests handle session will be closed when player is in room.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleSessionWillBeClosedWhenPlayerIsInRoom() throws Exception {
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.isInRoom()).thenReturn(true);
    when(player.getIdentity()).thenReturn(PLAYER_IDENTITY);
    processSessionWillBeClosed(session);
    verify(serverApi).leaveRoom(eq(player), any());
  }

  /**
   * Tests handle session will be closed when player is null.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleSessionWillBeClosedWhenPlayerIsNull() throws Exception {
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(null);
    processSessionWillBeClosed(session);
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), any(), any());
    verify(ConnectionContext.require(session)).setName(null);
    verify(ConnectionContext.require(session)).remove();
  }

  /**
   * Tests handle session read message when not associated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleSessionReadMessageWhenNotAssociated() throws Exception {
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(false);
    processSessionReadMessage(session, message);
    verify(ConnectionContext.require(session)).setLastReadTime(any(Long.class));
    verify(ConnectionContext.require(session)).increaseReadMessages();
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests handle session read message when player is null.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleSessionReadMessageWhenPlayerIsNull() throws Exception {
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(null);
    processSessionReadMessage(session, message);
    verify(ConnectionContext.require(session)).setLastReadTime(any(Long.class));
    verify(ConnectionContext.require(session)).increaseReadMessages();
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests ignore message from superseded session.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldIgnoreMessageFromSupersededSession() throws Exception {
    Connection replacementSession = mock(ConnectionContext.class);
    when(session.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(session.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(replacementSession));

    processSessionReadMessage(session, message);

    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests return when datagram result is not optional.
   */
  @Test
  public void shouldReturnWhenDatagramResultIsNotOptional() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn("not-an-optional");
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager, never()).emit(
        eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT), any(), any(), any());
  }

  /**
   * Tests handle datagram access when player has no session.
   */
  @Test
  public void shouldHandleDatagramAccessWhenPlayerHasNoSession() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(false);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.SESSION_NOT_FOUND));
  }

  /**
   * Tests handle datagram access when session is not tcp.
   */
  @Test
  public void shouldHandleDatagramAccessWhenSessionIsNotTcp() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(session));
    when(session.isStream()).thenReturn(false);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.INVALID_SESSION_PROTOCOL));
  }

  /**
   * Tests close old session on reconnection when current session is activated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldCloseOldSessionOnReconnectionWhenCurrentSessionIsActivated() throws Exception {
    Connection currentSession = mock(ConnectionContext.class);
    when(currentSession.isActivated()).thenReturn(true);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(session), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentSession));
    when(player.isInRoom()).thenReturn(false);
    processor.processLogin(session, message);
    verify(currentSession).close(
        eq(ConnectionDisconnectMode.RECONNECTION), eq(PlayerDisconnectMode.RECONNECTION));
  }

  /**
   * Tests let writer close old session after final response on reconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldLetWriterCloseOldSessionAfterFinalResponseOnReconnection() throws Exception {
    Connection currentSession = mock(ConnectionContext.class);
    when(currentSession.isActivated()).thenReturn(true);
    when(currentSession.isCloseAfterPendingWriteMarked()).thenReturn(true);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(ConnectionContext.require(session).associatePlayer(player)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(session), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentSession));
    when(player.isInRoom()).thenReturn(false);
    processor.processLogin(session, message);

    var replacementOrder = inOrder(currentSession, eventManager, session);
    replacementOrder.verify(ConnectionContext.require(currentSession)).prepareForReplacement();
    replacementOrder.verify(eventManager).emit(eq(ServerEvent.PLAYER_CONNECTION_REPLACING), eq(player),
        eq(currentSession), eq(session));
    replacementOrder.verify(ConnectionContext.require(session)).associatePlayer(player);
    verify(currentSession, never()).close(
        eq(ConnectionDisconnectMode.RECONNECTION), eq(PlayerDisconnectMode.RECONNECTION));
  }

  /**
   * Tests leave room on reconnection when player is in room.
   */
  @Test
  public void shouldLeaveRoomOnReconnectionWhenPlayerIsInRoom() {
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(session), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.empty());
    when(player.isInRoom()).thenReturn(true);
    processor.processLogin(session, message);
    verify(serverApi).leaveRoom(eq(player), eq(PlayerLeaveRoomMode.RECONNECTION));
  }

  /**
   * Tests cover subscribe lambda for session request connection.
   */
  @Test
  public void shouldCoverSubscribeLambdaForSessionRequestConnection() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(sessionManager);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    realEventManager.emit(ServerEvent.SESSION_REQUEST_CONNECTION, session, message);
    realProcessor.shutdown();
  }

  /**
   * Tests cover subscribe lambda for session will be closed.
   */
  @Test
  public void shouldCoverSubscribeLambdaForSessionWillBeClosed() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(sessionManager);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    // SESSION_WILL_BE_CLOSED lambda calls processSessionWillBeClosed synchronously
    realEventManager.emit(ServerEvent.SESSION_WILL_BE_CLOSED, session,
        null, PlayerDisconnectMode.CLIENT_REQUEST);
    realProcessor.shutdown();
  }

  /**
   * Tests cover subscribe lambda for session read message.
   */
  @Test
  public void shouldCoverSubscribeLambdaForSessionReadMessage() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(sessionManager);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    realEventManager.emit(ServerEvent.SESSION_READ_MESSAGE, session, message);
    realProcessor.shutdown();
  }

  /**
   * Tests cover subscribe lambda for datagram channel request.
   */
  @Test
  public void shouldCoverSubscribeLambdaForDatagramChannelRequest() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(sessionManager);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    realEventManager.emit(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS,
        datagramChannel, REMOTE_ADDRESS, message);
    realProcessor.shutdown();
  }

  /**
   * Tests admission inactive until explicit activation.
   */
  @Test
  public void admissionInactiveUntilExplicitActivation() {
    assertFalse(processor.isActivated());
    processor.start();
    assertFalse(processor.isActivated());
    processor.activate();
    assertTrue(processor.isActivated());
    processor.shutdown();
    assertFalse(processor.isActivated());
  }

  /**
   * Tests rejects changing admission capacity after initialization.
   */
  @Test
  public void rejectsChangingAdmissionCapacityAfterInitialization() {
    assertThrows(IllegalArgumentException.class, () -> processor.setAdmissionCapacity(2));
  }

  /**
   * Tests inactive login is closed rather than queued.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void inactiveLoginIsClosedRatherThanQueued() throws Exception {
    var realEvents = EventManager.newInstance();
    var lifecycle = ConnectionLifecycleImpl.newInstance(realEvents, serverApi, datagramChannelManager);
    lifecycle.initialize();
    lifecycle.subscribe(true, false);
    realEvents.subscribe();
    realEvents.emit(ServerEvent.SESSION_REQUEST_CONNECTION, session, message);
    verify(session).close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
    lifecycle.shutdown();
  }

  /**
   * Tests handle exception thrown by player connection retry emit.
   */
  @Test
  public void shouldHandleExceptionThrownByPlayerConnectionRetryEmit() {
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), any(), any()))
        .thenThrow(new RuntimeException("retry failed"));
    when(playerManager.getSnapshotPlayerCount()).thenReturn(0);

    processor.processLogin(session, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(session), eq(message), any());
  }

  /**
   * Tests handle IO exception from current session close on reconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleIOExceptionFromCurrentSessionCloseOnReconnection() throws Exception {
    Connection currentSession = mock(ConnectionContext.class);
    when(currentSession.isActivated()).thenReturn(true);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(session), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentSession));
    when(player.isInRoom()).thenReturn(false);
    Mockito.doThrow(new IOException("close error"))
        .when(currentSession).close(any(), any());

    processor.processLogin(session, message);
    verify(ConnectionContext.require(session)).associatePlayer(player);
  }

  /**
   * Tests handle IO exception from session close at max capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleIOExceptionFromSessionCloseAtMaxCapacity() throws Exception {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS);
    when(session.isActivated()).thenReturn(true);
    when(ConnectionContext.require(session).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    Mockito.doThrow(new IOException("close error")).when(session).close(any(), any());

    processor.processLogin(session, message);
    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(session), eq(message), eq(ConnectionEstablishedResult.REACHED_MAX_CONNECTION));
  }

  /**
   * Tests handle exception thrown by datagram validation emit.
   */
  @Test
  public void shouldHandleExceptionThrownByDatagramValidationEmit() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenThrow(new RuntimeException("validation failed"));

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager, Mockito.never()).emit(
        eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT), any(), any(), any());
  }

  /**
   * Tests handle datagram access when player contains session but session is empty.
   */
  @Test
  public void shouldHandleDatagramAccessWhenPlayerContainsSessionButSessionIsEmpty() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.empty());

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.SESSION_NOT_FOUND));
  }

  /**
   * Tests admission rejects burst beyond live task limit.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void admissionRejectsBurstBeyondLiveTaskLimit() throws Exception {
    var service = new BoundedAdmission(1);
    var started = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    service.activate();
    try {
      assertTrue(service.submit(() -> {
        started.countDown();
        try {
          release.await();
        } catch (InterruptedException stopped) {
          Thread.currentThread().interrupt();
        }
      }));
      assertTrue(started.await(5, TimeUnit.SECONDS));
      assertFalse(service.submit(() -> fail("A saturated request cannot be queued")));
      assertEquals(1, service.activeCount());
      assertEquals(1, service.rejectedCount());
    } finally {
      release.countDown();
      assertTrue(service.close(Duration.ofSeconds(5)));
    }
  }

  /**
   * Tests admission task failure releases capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void admissionTaskFailureReleasesCapacity() throws Exception {
    var service = new BoundedAdmission(1);
    var done = new CountDownLatch(1);
    service.activate();
    try {
      assertTrue(service.submit(() -> {
        done.countDown();
        throw new IllegalStateException("fixture failure");
      }));
      assertTrue(done.await(5, TimeUnit.SECONDS));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (service.activeCount() != 0 && System.nanoTime() < deadline) {
        Thread.sleep(1);
      }
      assertEquals(0, service.activeCount());
      assertTrue(service.submit(() -> { }));
    } finally {
      assertTrue(service.close(Duration.ofSeconds(5)));
    }
  }

  /**
   * Tests cover attempt to shutdown interrupted exception path.
   */
  @Test
  public void shouldCoverAttemptToShutdownInterruptedExceptionPath() {
    Thread.currentThread().interrupt();
    try {
      processor.shutdown();
    } finally {
      Thread.interrupted();
    }
  }

  /**
   * Tests admission rejects inactive and closed without executing.
   */
  @Test
  public void admissionRejectsInactiveAndClosedWithoutExecuting() {
    var service = new BoundedAdmission(1);
    assertFalse(service.submit(() -> fail("Inactive admission must reject")));
    assertTrue(service.close(Duration.ZERO));
    assertFalse(service.submit(() -> fail("Closed admission must reject")));
    assertThrows(IllegalStateException.class, service::activate);
  }
}

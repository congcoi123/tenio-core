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
 * Exercises connection lifecycle behavior through {@code processConnectionWillBeClosed}, {@code
 * processConnectionWillBeClosed}, {@code processConnectionReadMessage} and related scenarios.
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
  private ConnectionManager playerLifecycle;
  @Mock
  private PlayerManager playerManager;
  @Mock
  private ConnectionContext connection;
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
    processor.setConnectionManager(playerLifecycle);
    processor.setPlayerManager(playerManager);
    processor.setMaxNumberPlayers(MAX_PLAYERS);
    processor.setKeepPlayerOnDisconnection(false);
    processor.setNetworkReaderStatistic(networkReaderStatistic);
    processor.setNetworkWriterStatistic(networkWriterStatistic);
    processor.initialize();
    processor.subscribe(true, true);

    // Set up common connection behavior
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE))
        .thenReturn(true);
    when(ConnectionContext.require(connection).beginPlayerAssociationClose()).thenReturn(true);
    when(ConnectionContext.require(connection).associatePlayer(player))
        .thenReturn(true);
    when(connection.getName())
        .thenReturn(PLAYER_IDENTITY);
    when(connection.isStream())
        .thenReturn(true);
    when(player.getConnection())
        .thenReturn(Optional.of(connection));
  }

  private void processConnectionWillBeClosed(Connection connection) throws Exception {
    processConnectionWillBeClosed(connection, ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
  }

  private void processConnectionWillBeClosed(Connection connection,
                                          ConnectionDisconnectMode connectionDisconnectMode,
                                          PlayerDisconnectMode playerDisconnectMode) throws Exception {
    Method method =
        ConnectionLifecycleImpl.class.getDeclaredMethod("processConnectionWillBeClosed",
            Connection.class, ConnectionDisconnectMode.class, PlayerDisconnectMode.class);
    method.setAccessible(true);
    method.invoke(processor, connection, connectionDisconnectMode, playerDisconnectMode);
  }

  private void processConnectionReadMessage(Connection connection, DataCollection message) throws Exception {
    Method method =
            ConnectionLifecycleImpl.class.getDeclaredMethod("processConnectionReadMessage",
                    Connection.class, DataCollection.class);
    method.setAccessible(true);
    method.invoke(processor, connection, message);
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
    when(connection.isActivated()).thenReturn(true);
    when(eventManager.emit(ServerEvent.PLAYER_CONNECTION_RETRY, connection, message)).thenAnswer(invocation -> {
      entered.countDown();
      assertTrue(resume.await(5, TimeUnit.SECONDS));
      return Optional.of(player);
    });
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending = executor.submit(() -> processor.processLogin(connection, message));
      try {
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        processor.shutdown();
      } finally {
        resume.countDown();
      }
      pending.get(5, TimeUnit.SECONDS);
    }
    verify(connection, never()).associatePlayer(player);
    verify(eventManager, never()).emit(ServerEvent.PLAYER_CONNECTION_RESUMED, player, connection);
  }

  // Connection Handling Tests
  /**
   * Tests establish new connection when below max.
   */
  @Test
  public void shouldEstablishNewConnectionWhenBelowMax() {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS - 1);
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(connection), eq(message), eq(ConnectionEstablishedResult.SUCCESS));
  }

  /**
   * Tests reject connection when reached max.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldRejectConnectionWhenReachedMax() throws Exception {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS);
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(connection), eq(message), eq(ConnectionEstablishedResult.REACHED_MAX_CONNECTION));
    verify(connection).close(eq(ConnectionDisconnectMode.REACHED_MAX_CONNECTION),
        eq(PlayerDisconnectMode.CONNECTION_LOST));
  }

  /**
   * Tests handle player reconnection successfully.
   */
  @Test
  public void shouldHandlePlayerReconnectionSuccessfully() {
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection),
        eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isActivated()).thenReturn(true);
    when(player.isInRoom()).thenReturn(false);

    processor.processLogin(connection, message);

    verify(ConnectionContext.require(connection)).associatePlayer(player);
    verify(eventManager).emit(eq(ServerEvent.PLAYER_CONNECTION_RESUMED), eq(player), eq(connection));
  }

  // Connection Management Tests
  /**
   * Tests handle connection will be closed.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionWillBeClosed() throws Exception {
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.isInRoom()).thenReturn(false);
    when(player.getIdentity()).thenReturn(PLAYER_IDENTITY);

    processConnectionWillBeClosed(connection);

    verify(serverApi).unsubscribeFromAllChannels(player);
    verify(playerManager).removePlayerByIdentity(PLAYER_IDENTITY);
    verify(player).clean();
    verify(ConnectionContext.require(connection)).setName(null);
    verify(ConnectionContext.require(connection)).remove();
    verify(eventManager).emit(eq(ServerEvent.DISCONNECT_PLAYER), eq(player),
        eq(PlayerDisconnectMode.CLIENT_REQUEST));
    verify(eventManager).emit(eq(ServerEvent.CONNECTION_WILL_BE_CLOSED), eq(connection),
        eq(PlayerDisconnectMode.CLIENT_REQUEST));
  }

  /**
   * Tests not disconnect player when closing stale connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldNotDisconnectPlayerWhenClosingStaleConnection() throws Exception {
    Connection newerConnection = mock(ConnectionContext.class);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(newerConnection));

    processConnectionWillBeClosed(connection);

    verify(serverApi, never()).unsubscribeFromAllChannels(player);
    verify(serverApi, never()).leaveRoom(eq(player), any());
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), any(), any());
    verify(PlayerOwnership.require(player), never()).setConnection(null);
    verify(playerManager, never()).removePlayerByIdentity(any());
    verify(ConnectionContext.require(connection)).remove();
  }

  /**
   * Tests process connection read message.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldProcessConnectionReadMessage() throws Exception {
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);

    processConnectionReadMessage(connection, message);

    verify(ConnectionContext.require(connection)).setLastReadTime(any(Long.class));
    verify(ConnectionContext.require(connection)).increaseReadMessages();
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
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isStream()).thenReturn(true);
    when(ConnectionContext.require(connection).hasManagedStream()).thenReturn(true);
    when(playerLifecycle.attachAuthenticatedDatagram(datagramChannel, 1, connection, REMOTE_ADDRESS)).thenReturn(true);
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
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isStream()).thenReturn(true);
    when(ConnectionContext.require(connection).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramConveyId()).thenReturn(5);
    when(playerLifecycle.attachAuthenticatedDatagram(datagramChannel, 5, connection, REMOTE_ADDRESS))
        .thenReturn(true);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(playerLifecycle).attachAuthenticatedDatagram(datagramChannel, 5, connection, REMOTE_ADDRESS);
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
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isStream()).thenReturn(true);
    when(ConnectionContext.require(connection).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramConveyId()).thenReturn(5);
    when(playerLifecycle.attachAuthenticatedDatagram(datagramChannel, 5, connection, REMOTE_ADDRESS))
        .thenReturn(false);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.INVALID_TRANSPORT_KIND));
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
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(connection), eq(message), eq(ConnectionEstablishedResult.REACHED_MAX_CONNECTION));
  }

  /**
   * Tests keep player on disconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldKeepPlayerOnDisconnection() throws Exception {
    processor.setKeepPlayerOnDisconnection(true);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    reset(eventManager); // Clear previous interactions

    processConnectionWillBeClosed(connection, ConnectionDisconnectMode.LOST_IN_READ,
        PlayerDisconnectMode.CONNECTION_LOST);

    verify(PlayerOwnership.require(player)).setConnection(null);
    verify(serverApi, never()).unsubscribeFromAllChannels(player);
    verify(serverApi, never()).leaveRoom(eq(player), any());
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), eq(player), any());
    verify(playerManager, never()).removePlayerByIdentity(any());
    verify(player, never()).clean();
  }

  /**
   * Tests return early when connection not activated.
   */
  @Test
  public void shouldReturnEarlyWhenConnectionNotActivated() {
    // connection.isActivated() returns false by default in Mockito
    processor.processLogin(connection, message);
    verify(eventManager, never()).emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), any(), any());
    verify(eventManager, never()).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        any(), any(), any());
  }

  /**
   * Tests return early when transition state fails.
   */
  @Test
  public void shouldReturnEarlyWhenTransitionStateFails() {
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(false);
    processor.processLogin(connection, message);
    verify(eventManager, never()).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        any(), any(), any());
  }

  /**
   * Tests handle connection will be closed when not associated to done.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionWillBeClosedWhenNotAssociatedToDone() throws Exception {
    when(ConnectionContext.require(connection).beginPlayerAssociationClose()).thenReturn(false);
    processConnectionWillBeClosed(connection);
    verify(playerManager, never()).getPlayerByIdentity(any());
    verify(ConnectionContext.require(connection)).setName(null);
    verify(ConnectionContext.require(connection), never()).setAssociatedToPlayer(any());
    verify(ConnectionContext.require(connection)).remove();
  }

  /**
   * Tests handle connection will be closed when player is in room.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionWillBeClosedWhenPlayerIsInRoom() throws Exception {
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.isInRoom()).thenReturn(true);
    when(player.getIdentity()).thenReturn(PLAYER_IDENTITY);
    processConnectionWillBeClosed(connection);
    verify(serverApi).leaveRoom(eq(player), any());
  }

  /**
   * Tests handle connection will be closed when player is null.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionWillBeClosedWhenPlayerIsNull() throws Exception {
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(null);
    processConnectionWillBeClosed(connection);
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), any(), any());
    verify(ConnectionContext.require(connection)).setName(null);
    verify(ConnectionContext.require(connection)).remove();
  }

  /**
   * Tests handle connection read message when not associated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionReadMessageWhenNotAssociated() throws Exception {
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(false);
    processConnectionReadMessage(connection, message);
    verify(ConnectionContext.require(connection)).setLastReadTime(any(Long.class));
    verify(ConnectionContext.require(connection)).increaseReadMessages();
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests handle connection read message when player is null.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionReadMessageWhenPlayerIsNull() throws Exception {
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(null);
    processConnectionReadMessage(connection, message);
    verify(ConnectionContext.require(connection)).setLastReadTime(any(Long.class));
    verify(ConnectionContext.require(connection)).increaseReadMessages();
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests ignore message from superseded connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldIgnoreMessageFromSupersededConnection() throws Exception {
    Connection replacementConnection = mock(ConnectionContext.class);
    when(connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)).thenReturn(true);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(replacementConnection));

    processConnectionReadMessage(connection, message);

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
   * Tests handle datagram access when player has no connection.
   */
  @Test
  public void shouldHandleDatagramAccessWhenPlayerHasNoConnection() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(false);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.CONNECTION_NOT_FOUND));
  }

  /**
   * Tests handle datagram access when connection is not tcp.
   */
  @Test
  public void shouldHandleDatagramAccessWhenConnectionIsNotTcp() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isStream()).thenReturn(false);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.INVALID_TRANSPORT_KIND));
  }

  /**
   * Tests close old connection on reconnection when current connection is activated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldCloseOldConnectionOnReconnectionWhenCurrentConnectionIsActivated() throws Exception {
    Connection currentConnection = mock(ConnectionContext.class);
    when(currentConnection.isActivated()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentConnection));
    when(player.isInRoom()).thenReturn(false);
    processor.processLogin(connection, message);
    verify(currentConnection).close(
        eq(ConnectionDisconnectMode.RECONNECTION), eq(PlayerDisconnectMode.RECONNECTION));
  }

  /**
   * Tests let writer close old connection after final response on reconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldLetWriterCloseOldConnectionAfterFinalResponseOnReconnection() throws Exception {
    Connection currentConnection = mock(ConnectionContext.class);
    when(currentConnection.isActivated()).thenReturn(true);
    when(currentConnection.isCloseAfterPendingWriteMarked()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(ConnectionContext.require(connection).associatePlayer(player)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentConnection));
    when(player.isInRoom()).thenReturn(false);
    processor.processLogin(connection, message);

    var replacementOrder = inOrder(currentConnection, eventManager, connection);
    replacementOrder.verify(ConnectionContext.require(currentConnection)).prepareForReplacement();
    replacementOrder.verify(eventManager).emit(eq(ServerEvent.PLAYER_CONNECTION_REPLACING), eq(player),
        eq(currentConnection), eq(connection));
    replacementOrder.verify(ConnectionContext.require(connection)).associatePlayer(player);
    verify(currentConnection, never()).close(
        eq(ConnectionDisconnectMode.RECONNECTION), eq(PlayerDisconnectMode.RECONNECTION));
  }

  /**
   * Tests leave room on reconnection when player is in room.
   */
  @Test
  public void shouldLeaveRoomOnReconnectionWhenPlayerIsInRoom() {
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.empty());
    when(player.isInRoom()).thenReturn(true);
    processor.processLogin(connection, message);
    verify(serverApi).leaveRoom(eq(player), eq(PlayerLeaveRoomMode.RECONNECTION));
  }

  /**
   * Tests cover subscribe lambda for connection request connection.
   */
  @Test
  public void shouldCoverSubscribeLambdaForConnectionRequestConnection() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(playerLifecycle);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    realEventManager.emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
    realProcessor.shutdown();
  }

  /**
   * Tests cover subscribe lambda for connection will be closed.
   */
  @Test
  public void shouldCoverSubscribeLambdaForConnectionWillBeClosed() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(playerLifecycle);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    // CONNECTION_CLOSE_REQUESTED lambda calls processConnectionWillBeClosed synchronously
    realEventManager.emit(ServerEvent.CONNECTION_CLOSE_REQUESTED, connection,
        null, PlayerDisconnectMode.CLIENT_REQUEST);
    realProcessor.shutdown();
  }

  /**
   * Tests cover subscribe lambda for connection read message.
   */
  @Test
  public void shouldCoverSubscribeLambdaForConnectionReadMessage() {
    var realEventManager = EventManager.newInstance();
    var realProcessor = ConnectionLifecycleImpl.newInstance(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(playerLifecycle);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.setNetworkWriterStatistic(networkWriterStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    realEventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message);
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
    realProcessor.setConnectionManager(playerLifecycle);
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
    realEvents.emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
    verify(connection).close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
    lifecycle.shutdown();
  }

  /**
   * Tests handle exception thrown by player connection retry emit.
   */
  @Test
  public void shouldHandleExceptionThrownByPlayerConnectionRetryEmit() {
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), any(), any()))
        .thenThrow(new RuntimeException("retry failed"));
    when(playerManager.getSnapshotPlayerCount()).thenReturn(0);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(connection), eq(message), any());
  }

  /**
   * Tests handle IO exception from current connection close on reconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleIOExceptionFromCurrentConnectionCloseOnReconnection() throws Exception {
    Connection currentConnection = mock(ConnectionContext.class);
    when(currentConnection.isActivated()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentConnection));
    when(player.isInRoom()).thenReturn(false);
    Mockito.doThrow(new IOException("close error"))
        .when(currentConnection).close(any(), any());

    processor.processLogin(connection, message);
    verify(ConnectionContext.require(connection)).associatePlayer(player);
  }

  /**
   * Tests handle IO exception from connection close at max capacity.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleIOExceptionFromConnectionCloseAtMaxCapacity() throws Exception {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS);
    when(connection.isActivated()).thenReturn(true);
    when(ConnectionContext.require(connection).transitionAssociatedState(Connection.AssociatedState.NONE,
        Connection.AssociatedState.DOING)).thenReturn(true);
    Mockito.doThrow(new IOException("close error")).when(connection).close(any(), any());

    processor.processLogin(connection, message);
    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(connection), eq(message), eq(ConnectionEstablishedResult.REACHED_MAX_CONNECTION));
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
   * Tests handle datagram access when player contains connection but connection is empty.
   */
  @Test
  public void shouldHandleDatagramAccessWhenPlayerContainsConnectionButConnectionIsEmpty() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.empty());

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(Connection.EMPTY_DATAGRAM_CONVEY_ID),
        eq(AccessDatagramChannelResult.CONNECTION_NOT_FOUND));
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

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

import com.tenio.core.entity.define.result.ConnectionAdmission;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.api.ServerApi;
import com.tenio.core.command.client.ClientCommandManager;
import com.tenio.core.command.client.AuthenticatedCommandScope;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.entity.internal.PlayerOwnership;
import com.tenio.core.entity.implement.DefaultPlayer;
import com.tenio.core.entity.manager.PlayerManager;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.MessageIngress;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.ingress.DatagramIoHandler;
import com.tenio.core.network.ingress.implement.StreamIngress;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.datagram.DatagramChannelManager;
import com.tenio.core.service.admission.BoundedAdmission;
import com.tenio.core.service.admission.BoundedAdmission.SubmissionResult;
import com.tenio.core.recovery.DefaultRecoveryManager;
import com.tenio.core.recovery.RecoveryPolicy;
import com.tenio.core.server.player.PlayerLifecycleManager;
import com.tenio.core.transport.binding.ConnectionBinding;
import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import com.tenio.core.network.entity.connection.DatagramConnection;
import com.tenio.core.network.define.TransportKind;

/**
 * Exercises connection lifecycle behavior through {@code processConnectionWillBeClosed}, {@code
 * processConnectionWillBeClosed}, {@code processConnectionReadMessage} and related scenarios.
 */
@DisplayName("Unit Test Cases For ConnectionLifecycle")
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class ConnectionLifecycleTest {

    /**
     * Retry pause milliseconds for this fixture.
     */
    private static final int RETRY_PAUSE_MILLISECONDS = 1;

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
    public ConnectionLifecycleTest() {
    }

  /**
   * Player identity used by the lifecycle fixture.
   */
  private static final String PLAYER_IDENTITY = "test-player";
  /**
   * Configured capacity for the lifecycle fixture.
   */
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
  private ManagedConnection connection;
  @Mock
  private PlayerOwnership player;
  @Mock
  private DataCollection message;
  @Mock
  private DatagramSender datagramChannel;
  @Mock
  private NetworkReaderStatistic networkReaderStatistic;
  private ConnectionLifecycle processor;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  public void setUp() {
    processor = new ConnectionLifecycle(eventManager, serverApi, datagramChannelManager);
    processor.setConnectionManager(playerLifecycle);
    processor.setPlayerManager(playerManager);
    processor.setMaxNumberPlayers(MAX_PLAYERS);
    processor.setKeepPlayerOnDisconnection(false);
    processor.setNetworkReaderStatistic(networkReaderStatistic);
    processor.initialize();
    processor.subscribe(true, true);

    // Set up common connection behavior
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING))
        .thenReturn(true);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE))
        .thenReturn(true);
    when(ManagedConnection.require(connection).beginPlayerAssociationClose()).thenReturn(true);
    when(ManagedConnection.require(connection).associatePlayer(player))
        .thenReturn(true);
    when(connection.getName())
        .thenReturn(PLAYER_IDENTITY);
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(player.getConnection())
        .thenReturn(Optional.of(connection));
  }

  private void processConnectionWillBeClosed(ReliableConnection connection) throws Exception {
    processConnectionWillBeClosed(connection, ConnectionDisconnectMode.CLIENT_REQUEST,
        PlayerDisconnectMode.CLIENT_REQUEST);
  }

  private void processConnectionWillBeClosed(ReliableConnection connection,
                                          ConnectionDisconnectMode connectionDisconnectMode,
                                          PlayerDisconnectMode playerDisconnectMode) throws Exception {
    Method method =
        ConnectionLifecycle.class.getDeclaredMethod("processConnectionWillBeClosed",
            ReliableConnection.class, ConnectionDisconnectMode.class, PlayerDisconnectMode.class);
    method.setAccessible(true);
    method.invoke(processor, connection, connectionDisconnectMode, playerDisconnectMode);
  }

  private void processConnectionReadMessage(ReliableConnection connection, DataCollection message) throws Exception {
    Method method =
            ConnectionLifecycle.class.getDeclaredMethod("processConnectionReadMessage",
                    ReliableConnection.class, DataCollection.class);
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
      assertTrue(resume.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      return Optional.of(player);
    });
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending = executor.submit(() -> processor.processLogin(connection, message));
      try {
        assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        processor.shutdown();
      } finally {
        resume.countDown();
      }
      pending.get(FUTURE_WAIT_SECONDS, TimeUnit.SECONDS);
    }
    verify(connection, never()).associatePlayer(player);
    verify(eventManager, never()).emit(ServerEvent.PLAYER_CONNECTION_RESUMED, player, connection);
  }

  // ReliableConnection Handling Tests
  /**
   * Tests establish new connection when below max.
   */
  @Test
  public void shouldEstablishNewConnectionWhenBelowMax() {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS - 1);
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(ConnectionAdmission.accepted(connection, message)));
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
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(ConnectionAdmission.refused(connection, message)));
    verify(connection).close(eq(ConnectionDisconnectMode.REACHED_MAX_PLAYERS),
        eq(PlayerDisconnectMode.CONNECTION_LOST));
  }

  /**
   * A registered player-capacity refusal with a pending final reply must leave closure to the writer.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldPreserveFinalReplyWhenReachedMaxPlayers() throws Exception {
    when(playerManager.getSnapshotPlayerCount()).thenReturn(MAX_PLAYERS);
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(ConnectionAdmission.refused(connection, message)))).thenAnswer(invocation -> {
          when(connection.isCloseAfterPendingWriteMarked()).thenReturn(true);
          return null;
        });

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(ConnectionAdmission.refused(connection, message)));
    verify(connection, never()).close(any(), any());
  }

  /**
   * Tests handle player reconnection successfully.
   */
  @Test
  public void shouldHandlePlayerReconnectionSuccessfully() {
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING))
        .thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection),
        eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.isActivated()).thenReturn(true);
    when(player.isInRoom()).thenReturn(false);

    processor.processLogin(connection, message);

    verify(ManagedConnection.require(connection)).associatePlayer(player);
    verify(eventManager).emit(eq(ServerEvent.PLAYER_CONNECTION_RESUMED), eq(player), eq(connection));
  }

  // ReliableConnection Management Tests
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

    when(playerManager.beginRetirement(player)).thenReturn(true);
    processConnectionWillBeClosed(connection);

    verify(serverApi).unsubscribeFromAllChannels(player);
    verify(playerManager).beginRetirement(player);
    verify(player).clean();
    verify(ManagedConnection.require(connection)).setName(null);
    verify(ManagedConnection.require(connection)).remove();
    verify(eventManager).emit(eq(ServerEvent.DISCONNECT_PLAYER), eq(player),
        eq(PlayerDisconnectMode.CLIENT_REQUEST));
    verify(eventManager).emit(eq(ServerEvent.CONNECTION_WILL_BE_CLOSED), eq(connection),
        eq(PlayerDisconnectMode.CLIENT_REQUEST));
  }

  /**
   * Verifies observer failures do not strand a closed route or its registered player.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void closeObserverFailuresDoNotPreventCleanup() throws Exception {
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(player.getIdentity()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(playerManager.beginRetirement(player)).thenReturn(true);
    when(eventManager.emit(ServerEvent.CONNECTION_WILL_BE_CLOSED, connection, PlayerDisconnectMode.CLIENT_REQUEST))
        .thenThrow(new IllegalStateException("closing observer"));
    when(eventManager.emit(ServerEvent.DISCONNECT_PLAYER, player, PlayerDisconnectMode.CLIENT_REQUEST))
        .thenThrow(new IllegalStateException("disconnect observer"));

    processConnectionWillBeClosed(connection);

    verify(playerManager).beginRetirement(player);
    verify(player).clean();
    verify(ManagedConnection.require(connection)).setName(null);
    verify(ManagedConnection.require(connection)).remove();
  }

  /**
   * Tests not disconnect player when closing stale connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldNotDisconnectPlayerWhenClosingStaleConnection() throws Exception {
    ReliableConnection newerConnection = mock(ManagedConnection.class);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(newerConnection));

    processConnectionWillBeClosed(connection);

    verify(serverApi, never()).unsubscribeFromAllChannels(player);
    verify(serverApi, never()).leaveRoom(eq(player), any());
    verify(eventManager, never()).emit(eq(ServerEvent.DISCONNECT_PLAYER), any(), any());
    verify(PlayerOwnership.require(player), never()).setConnection(null);
    verify(playerManager, never()).beginRetirement(any());
    verify(ManagedConnection.require(connection)).remove();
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

    verify(ManagedConnection.require(connection)).setLastReadTime(any(Long.class));
    verify(ManagedConnection.require(connection)).increaseReadMessages();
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
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(ManagedConnection.require(connection).hasManagedStream()).thenReturn(true);
    var datagram = mock(DatagramConnection.class);
    when(playerLifecycle.attachAuthenticatedDatagram(datagramChannel, 1, connection, REMOTE_ADDRESS))
        .thenReturn(Optional.of(datagram));
    when(datagramChannelManager.nextDatagramRoutingId()).thenReturn(1);

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);

    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(datagram), eq(AccessDatagramChannelResult.SUCCESS));
  }

  /**
   * Tests staged datagram uses the checked association rather than the legacy writer path.
   */
  @Test
  void stagedDatagramUsesTheCheckedAssociationRatherThanTheLegacyWriterPath() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(ManagedConnection.require(connection).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramRoutingId()).thenReturn(5);
    var datagram = mock(DatagramConnection.class);
    when(playerLifecycle.attachAuthenticatedDatagram(datagramChannel, 5, connection, REMOTE_ADDRESS))
        .thenReturn(Optional.of(datagram));
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(playerLifecycle).attachAuthenticatedDatagram(datagramChannel, 5, connection, REMOTE_ADDRESS);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(datagram), eq(AccessDatagramChannelResult.SUCCESS));
  }

  /**
   * Tests staged datagram failed association does not publish A usable routing ID.
   */
  @Test
  void stagedDatagramFailedAssociationDoesNotPublishAUsableRoutingId() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(ManagedConnection.require(connection).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramRoutingId()).thenReturn(5);
    when(playerLifecycle.attachAuthenticatedDatagram(datagramChannel, 5, connection, REMOTE_ADDRESS))
        .thenReturn(Optional.empty());
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(null),
        eq(AccessDatagramChannelResult.INVALID_TRANSPORT_KIND));
  }

  /** Verifies exhaustion produces a refusal without attaching a companion. */
  @Test
  void datagramRoutingExhaustionRefusesAccess() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.getTransportKind()).thenReturn(TransportKind.STREAM);
    when(ManagedConnection.require(connection).hasManagedStream()).thenReturn(true);
    when(datagramChannelManager.nextDatagramRoutingId()).thenReturn(DatagramChannelManager.ROUTING_ID_EXHAUSTED);

    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);

    verify(playerLifecycle, never()).attachAuthenticatedDatagram(
        datagramChannel, DatagramChannelManager.ROUTING_ID_EXHAUSTED, connection, REMOTE_ADDRESS);
    verify(eventManager).emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT,
        player, null, AccessDatagramChannelResult.ROUTING_ID_EXHAUSTED);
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
        eq(null), eq(null),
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
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING))
        .thenReturn(true);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(ConnectionAdmission.refused(connection, message)));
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
    verify(playerManager, never()).beginRetirement(any());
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
    verify(eventManager, never()).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT), any());
  }

  /**
   * Tests return early when transition state fails.
   */
  @Test
  public void shouldReturnEarlyWhenTransitionStateFails() {
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(false);
    processor.processLogin(connection, message);
    verify(eventManager, never()).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT), any());
  }

  /**
   * Tests handle connection will be closed when not associated to done.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionWillBeClosedWhenNotAssociatedToDone() throws Exception {
    when(ManagedConnection.require(connection).beginPlayerAssociationClose()).thenReturn(false);
    processConnectionWillBeClosed(connection);
    verify(playerManager, never()).getPlayerByIdentity(any());
    verify(ManagedConnection.require(connection)).setName(null);
    verify(ManagedConnection.require(connection), never()).setAssociatedToPlayer(any());
    verify(ManagedConnection.require(connection)).remove();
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
    when(playerManager.beginRetirement(player)).thenReturn(true);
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
    verify(ManagedConnection.require(connection)).setName(null);
    verify(ManagedConnection.require(connection)).remove();
  }

  /**
   * Tests handle connection read message when not associated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionReadMessageWhenNotAssociated() throws Exception {
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(false);
    processConnectionReadMessage(connection, message);
    verify(ManagedConnection.require(connection)).setLastReadTime(any(Long.class));
    verify(ManagedConnection.require(connection)).increaseReadMessages();
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Verifies a failed readiness wait leaves enrollment and physical retirement to their owners.
   *
   * @throws Exception if the connection fixture fails
   */
  @Test
  void failedReadinessWaitDoesNotRetireTheCurrentEnrollment() throws Exception {
    var recovery = mock(DefaultRecoveryManager.class);
    processor.configureRecovery(recovery, mock(RecoveryPolicy.class));
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(recovery.isRecovering(player)).thenReturn(true);
    when(recovery.awaitReady(player)).thenReturn(false);

    processConnectionReadMessage(connection, message);

    verify(recovery).awaitReady(player);
    verify(recovery, never()).revoke(player);
    verify(connection, never()).close(any(), any());
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests handle connection read message when player is null.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleConnectionReadMessageWhenPlayerIsNull() throws Exception {
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    when(connection.getName()).thenReturn(PLAYER_IDENTITY);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(null);
    processConnectionReadMessage(connection, message);
    verify(ManagedConnection.require(connection)).setLastReadTime(any(Long.class));
    verify(ManagedConnection.require(connection)).increaseReadMessages();
    verify(eventManager, never()).emit(eq(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER), any(), any());
  }

  /**
   * Tests ignore message from superseded connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldIgnoreMessageFromSupersededConnection() throws Exception {
    ReliableConnection replacementConnection = mock(ManagedConnection.class);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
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
        eq(player), eq(null),
        eq(AccessDatagramChannelResult.CONNECTION_NOT_FOUND));
  }

  /**
   * Tests handle datagram access when connection is not stream.
   */
  @Test
  public void shouldHandleDatagramAccessWhenConnectionIsNotStream() {
    when(eventManager.emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.containsConnection()).thenReturn(true);
    when(player.getConnection()).thenReturn(Optional.of(connection));
    when(connection.getTransportKind()).thenReturn(TransportKind.UNKNOWN);
    processor.processDatagramAccess(datagramChannel, REMOTE_ADDRESS, message);
    verify(eventManager).emit(eq(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT),
        eq(player), eq(null),
        eq(AccessDatagramChannelResult.INVALID_TRANSPORT_KIND));
  }

  /**
   * Tests close old connection on reconnection when current connection is activated.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldCloseOldConnectionOnReconnectionWhenCurrentConnectionIsActivated() throws Exception {
    ReliableConnection currentConnection = mock(ManagedConnection.class);
    when(currentConnection.isActivated()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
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
    ReliableConnection currentConnection = mock(ManagedConnection.class);
    when(currentConnection.isActivated()).thenReturn(true);
    when(currentConnection.isCloseAfterPendingWriteMarked()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
    when(ManagedConnection.require(connection).associatePlayer(player)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentConnection));
    when(player.isInRoom()).thenReturn(false);
    processor.processLogin(connection, message);

    var replacementOrder = inOrder(currentConnection, eventManager, connection);
    replacementOrder.verify(ManagedConnection.require(currentConnection)).prepareForReplacement();
    replacementOrder.verify(eventManager).emit(eq(ServerEvent.PLAYER_CONNECTION_REPLACING), eq(player),
        eq(currentConnection), eq(connection));
    replacementOrder.verify(ManagedConnection.require(connection)).associatePlayer(player);
    verify(currentConnection, never()).close(
        eq(ConnectionDisconnectMode.RECONNECTION), eq(PlayerDisconnectMode.RECONNECTION));
  }

  /**
   * Tests leave room on reconnection when player is in room.
   */
  @Test
  public void shouldLeaveRoomOnReconnectionWhenPlayerIsInRoom() {
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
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
    var realEventManager = new EventManager();
    var realProcessor = new ConnectionLifecycle(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(playerLifecycle);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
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
    var realEventManager = new EventManager();
    var realProcessor = new ConnectionLifecycle(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(playerLifecycle);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.subscribe();
    // CONNECTION_CLOSE_REQUESTED lambda calls processConnectionWillBeClosed synchronously
    realEventManager.emit(ServerEvent.CONNECTION_CLOSE_REQUESTED, connection,
        null, PlayerDisconnectMode.CLIENT_REQUEST);
    realProcessor.shutdown();
  }

  /**
   * Tests a full Player mailbox drops one request per transport, preserves its connection and resumes execution.
   *
   * @throws Exception if the asynchronous fixture fails
   */
  @Test
  public void shouldCoverSubscribeLambdaForConnectionReadMessage() throws Exception {
    var realEventManager = new EventManager();
    var realProcessor = new ConnectionLifecycle(
        realEventManager, serverApi, datagramChannelManager);
    var commands = new ClientCommandManager();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var resumed = new CountDownLatch(1);
    var rejections = new AtomicInteger();
    when(connection.isActivated()).thenReturn(true);
    when(playerManager.getPlayerByIdentity(PLAYER_IDENTITY)).thenReturn(player);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
    realProcessor.configureClientCommands(commands, null);
    realProcessor.configureMailboxCapacities(1, 2);
    realProcessor.initialize();
    realProcessor.subscribe(true, true);
    realEventManager.on(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, params -> {
      resumed.countDown();
      return null;
    });
    realEventManager.on(ServerEvent.PLAYER_REQUEST_REJECTED, params -> {
      assertEquals(player, params[0]);
      assertEquals(PlayerRequestRejectionReason.MAILBOX_FULL, params[1]);
      assertEquals(null, params[2]);
      if (rejections.incrementAndGet() == 3) {
        throw new IllegalStateException("fixture rejection observer failure");
      }
      return null;
    });
    realEventManager.subscribe();
    try {
      commands.submitInbound(player, connection, () -> {
        entered.countDown();
        try {
          assertTrue(release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException stopped) {
          Thread.currentThread().interrupt();
        }
      });
      assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));

      var stream = new StreamIngress(realEventManager);
      stream.setNetworkReaderStatistic(networkReaderStatistic);
      stream.onFramedResult(connection, message);
      var decoder = mock(BinaryPacketDecoder.class);
      byte[] packet = {1};
      when(decoder.decodeWithSize(packet)).thenReturn(new BinaryPacketDecoder.DecodedPacket(message, 0));
      new MessageIngress(realEventManager, decoder, networkReaderStatistic).receive(connection, packet);
      var datagram = new DatagramIoHandler(realEventManager, networkReaderStatistic);
      datagram.connectionRead(connection, message);
      verify(networkReaderStatistic, times(3)).updateReadDroppedPackets(1);
      assertEquals(3L, commands.rejectedCommands());
      assertEquals(3, rejections.get());
      assertEquals(1, commands.outstandingCommands());
      verify(connection, never()).close();

      release.countDown();
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (commands.outstandingCommands() > 0 && System.nanoTime() < deadline) {
        Thread.onSpinWait();
      }
      assertEquals(0, commands.outstandingCommands());
      assertEquals(Boolean.TRUE, realEventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message));
      assertTrue(resumed.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      verify(connection, never()).close();
    } finally {
      release.countDown();
      realProcessor.shutdown();
    }
  }

  /**
   * A rejection reply is scoped to the original authenticated generation and does not
   * follow a Player to a replacement connection.
   *
   * @throws Exception if the asynchronous fixture fails
   */
  @Test
  void mailboxRejectionUsesOriginalGenerationAndSkipsStaleSender() throws Exception {
    var events = new EventManager();
    var manager = new ClientCommandManager();
    var owners = new PlayerLifecycleManager();
    var actual = new DefaultPlayer("rejection-owner");
    var original = mock(ManagedConnection.class);
    when(original.isActivated()).thenReturn(true);
    when(original.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    when(original.getName()).thenReturn("rejection-owner");
    when(original.getId()).thenReturn(11L);
    PlayerOwnership.require(actual).setConnection(original);
    when(playerManager.getPlayerByIdentity("rejection-owner")).thenReturn(actual);
    var incarnation = owners.login(actual, original, new ConnectionBinding());
    var owner = owners.capture(incarnation).orElseThrow();
    var lifecycle = new ConnectionLifecycle(events, serverApi, datagramChannelManager);
    lifecycle.setPlayerManager(playerManager);
    lifecycle.setPlayerLifecycleManager(owners);
    lifecycle.configureClientCommands(manager, null);
    lifecycle.configureMailboxCapacities(1, 2);
    lifecycle.initialize();
    lifecycle.subscribe(true, false);
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var rejected = new AtomicInteger();
    events.on(ServerEvent.PLAYER_REQUEST_REJECTED, params -> {
      assertEquals(actual, params[0]);
      assertEquals(owner, AuthenticatedCommandScope.forPlayer(actual).orElseThrow());
      rejected.incrementAndGet();
      return null;
    });
    events.subscribe();
    try {
      manager.submitInbound(actual, original, () -> {
        entered.countDown();
        try {
          assertTrue(release.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException stopped) {
          Thread.currentThread().interrupt();
        }
      });
      assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      assertEquals(Boolean.FALSE, events.emit(ServerEvent.CONNECTION_READ_MESSAGE, original, message));
      assertEquals(1, rejected.get());
      assertTrue(AuthenticatedCommandScope.forPlayer(actual).isEmpty());

      var replacement = mock(ManagedConnection.class);
      when(replacement.isActivated()).thenReturn(true);
      when(replacement.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
      when(replacement.getName()).thenReturn("rejection-owner");
      when(replacement.getId()).thenReturn(12L);
      PlayerOwnership.require(actual).setConnection(replacement);
      assertTrue(owners.attach(actual, replacement, new ConnectionBinding()));
      assertEquals(Boolean.TRUE, events.emit(ServerEvent.CONNECTION_READ_MESSAGE, original, message));
      assertEquals(1, rejected.get());
      verify(original, never()).close();
      verify(replacement, never()).close();
    } finally {
      release.countDown();
      lifecycle.shutdown();
    }
  }

  /**
   * Tests cover subscribe lambda for datagram channel request.
   */
  @Test
  public void shouldCoverSubscribeLambdaForDatagramChannelRequest() {
    var realEventManager = new EventManager();
    var realProcessor = new ConnectionLifecycle(
        realEventManager, serverApi, datagramChannelManager);
    realProcessor.setConnectionManager(playerLifecycle);
    realProcessor.setPlayerManager(playerManager);
    realProcessor.setMaxNumberPlayers(MAX_PLAYERS);
    realProcessor.setKeepPlayerOnDisconnection(false);
    realProcessor.setNetworkReaderStatistic(networkReaderStatistic);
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
    var realEvents = new EventManager();
    var lifecycle = new ConnectionLifecycle(realEvents, serverApi, datagramChannelManager);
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
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), any(), any()))
        .thenThrow(new RuntimeException("retry failed"));
    when(playerManager.getSnapshotPlayerCount()).thenReturn(0);

    processor.processLogin(connection, message);

    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT), any(ConnectionAdmission.class));
  }

  /**
   * Tests handle IO exception from current connection close on reconnection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  public void shouldHandleIOExceptionFromCurrentConnectionCloseOnReconnection() throws Exception {
    ReliableConnection currentConnection = mock(ManagedConnection.class);
    when(currentConnection.isActivated()).thenReturn(true);
    when(connection.isActivated()).thenReturn(true);
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
    when(eventManager.emit(eq(ServerEvent.PLAYER_CONNECTION_RETRY), eq(connection), eq(message)))
        .thenReturn(Optional.of(player));
    when(player.getConnection()).thenReturn(Optional.of(currentConnection));
    when(player.isInRoom()).thenReturn(false);
    Mockito.doThrow(new IOException("close error"))
        .when(currentConnection).close(any(), any());

    processor.processLogin(connection, message);
    verify(ManagedConnection.require(connection)).associatePlayer(player);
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
    when(ManagedConnection.require(connection).transitionAssociatedState(ReliableConnection.AssociatedState.NONE,
        ReliableConnection.AssociatedState.DOING)).thenReturn(true);
    Mockito.doThrow(new IOException("close error")).when(connection).close(any(), any());

    processor.processLogin(connection, message);
    verify(eventManager).emit(eq(ServerEvent.CONNECTION_ESTABLISHED_RESULT),
        eq(ConnectionAdmission.refused(connection, message)));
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
        eq(player), eq(null),
        eq(AccessDatagramChannelResult.CONNECTION_NOT_FOUND));
  }

  /**
   * Shared admission capacity rejects Stream, Message and Datagram without authentication.
   * Installed application observers receive typed results without duplicate framework warnings.
   * Without observers, one bounded warning covers the burst.
   *
   * @param observe whether application result handlers are installed
   * @param finalReply whether the first observer requests a final reliable response
   * @param loggingEnabled whether fallback logging is enabled
   * @throws Exception if a fixture operation fails
   */
  @ParameterizedTest
  @CsvSource({"true,false,true", "true,true,true", "false,false,true", "false,false,false", "true,false,false"})
  void saturatedAdmissionReportsTypedResultsOrBoundedFallback(boolean observe, boolean finalReply,
                                                               boolean loggingEnabled) throws Exception {
    var events = new EventManager();
    var lifecycle = new ConnectionLifecycle(events, serverApi, datagramChannelManager);
    lifecycle.setConnectionManager(playerLifecycle);
    lifecycle.setPlayerManager(playerManager);
    lifecycle.setNetworkReaderStatistic(networkReaderStatistic);
    lifecycle.setAdmissionCapacity(1);
    lifecycle.initialize();
    lifecycle.subscribe(true, true);
    var started = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var validationCount = new AtomicInteger();
    var reliableResults = new ArrayList<ConnectionAdmission<?>>();
    var datagramResults = new AtomicInteger();
    events.on(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION, params -> {
      validationCount.incrementAndGet();
      started.countDown();
      try {
        release.await();
      } catch (InterruptedException stopped) {
        Thread.currentThread().interrupt();
      }
      return Optional.empty();
    });
    if (observe) {
      events.on(ServerEvent.CONNECTION_ESTABLISHED_RESULT, params -> {
        var result = (ConnectionAdmission<?>) params[0];
        reliableResults.add(result);
        assertEquals(ConnectionEstablishedResult.REACHED_MAX_CONCURRENT_ADMISSIONS, result.result());
        assertTrue(result.isRefused());
        if (finalReply && reliableResults.size() == 1) {
          when(result.connection().orElseThrow().isCloseAfterPendingWriteMarked()).thenReturn(true);
        }
        if (reliableResults.size() == 2) {
          throw new IllegalStateException("fixture observer failure");
        }
        return null;
      });
      events.on(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT, params -> {
        if (params[2] == AccessDatagramChannelResult.REACHED_MAX_CONCURRENT_ADMISSIONS) {
          assertNull(params[0]);
          assertNull(params[1]);
          datagramResults.incrementAndGet();
        }
        return null;
      });
    }
    events.subscribe();
    var context = (LoggerContext) LogManager.getContext(false);
    var configuration = context.getConfiguration();
    var names = new String[]{ConnectionLifecycle.class.getName(), EventManager.class.getName()};
    var prior = new LoggerConfig[names.length];
    var log = new AdmissionRecordingAppender();
    log.start();
    for (int i = 0; i < names.length; i++) {
      prior[i] = configuration.getLoggers().get(names[i]);
      var capture = new LoggerConfig(names[i], loggingEnabled ? Level.DEBUG : Level.OFF, false);
      capture.addAppender(log, Level.DEBUG, null);
      configuration.removeLogger(names[i]);
      configuration.addLogger(names[i], capture);
    }
    context.updateLoggers();
    try {
      // Unstarted service is not saturation and cannot publish a capacity result.
      var inactive = mock(ManagedConnection.class);
      events.emit(ServerEvent.CONNECTION_REQUESTED, inactive, message);
      verify(inactive).close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
      assertTrue(reliableResults.isEmpty());

      lifecycle.activate();
      events.emit(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS, datagramChannel, REMOTE_ADDRESS, message);
      assertTrue(started.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      var stream = mock(ManagedConnection.class);
      when(stream.getTransportKind()).thenReturn(TransportKind.STREAM);
      var browser = mock(ManagedConnection.class);
      when(browser.getTransportKind()).thenReturn(TransportKind.MESSAGE);
      events.emit(ServerEvent.CONNECTION_REQUESTED, stream, message);
      events.emit(ServerEvent.CONNECTION_REQUESTED, browser, message);
      events.emit(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS, datagramChannel, REMOTE_ADDRESS, message);

      verify(stream, times(finalReply ? 0 : 1)).close(
          ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
      verify(browser).close(ConnectionDisconnectMode.REFUSED_CONNECTION, PlayerDisconnectMode.CONNECTION_LOST);
      verify(connection, never()).close(any(), any());
      verify(networkReaderStatistic, times(4)).updateReadDroppedPackets(1);
      assertEquals(1, validationCount.get());
      assertEquals(observe ? 2 : 0, reliableResults.size());
      assertEquals(observe ? 1 : 0, datagramResults.get());
      if (observe) {
        assertEquals(stream, reliableResults.getFirst().connection().orElseThrow());
        assertEquals(browser, reliableResults.getLast().connection().orElseThrow());
        assertEquals(message, reliableResults.getFirst().message().orElseThrow());
      }
      assertEquals(observe || !loggingEnabled ? 0 : 1, log.events.stream().filter(event -> event.getLevel() == Level.WARN
          && event.getMessage().getFormattedMessage().contains("ADMISSION CAPACITY")).count());
      assertFalse(log.events.stream().anyMatch(event -> event.getLevel() == Level.DEBUG
          && (event.getMessage().getFormattedMessage().contains("CONNECTION_ESTABLISHED_RESULT")
          || event.getMessage().getFormattedMessage().contains("ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT"))));
    } finally {
      release.countDown();
      lifecycle.shutdown();
      for (int i = 0; i < names.length; i++) {
        configuration.removeLogger(names[i]);
        if (prior[i] != null) {
          configuration.addLogger(names[i], prior[i]);
        }
      }
      context.updateLoggers();
      log.stop();
    }
  }

  /** Captures admission logs without relying on console formatting. */
  private static final class AdmissionRecordingAppender extends AbstractAppender {
    private final List<LogEvent> events;

    private AdmissionRecordingAppender() {
      super("AdmissionRecordingAppender", null, PatternLayout.createDefaultLayout(), false, Property.EMPTY_ARRAY);
      this.events = new CopyOnWriteArrayList<>();
    }

    /** @param event the captured log event */
    @Override
    public void append(LogEvent event) {
      events.add(event.toImmutable());
    }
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
      assertEquals(SubmissionResult.ACCEPTED, service.submit(() -> {
        started.countDown();
        try {
          release.await();
        } catch (InterruptedException stopped) {
          Thread.currentThread().interrupt();
        }
      }));
      assertTrue(started.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      assertEquals(SubmissionResult.SATURATED, service.submit(() -> fail("A saturated request cannot be queued")));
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
      assertEquals(SubmissionResult.ACCEPTED, service.submit(() -> {
        done.countDown();
        throw new IllegalStateException("fixture failure");
      }));
      assertTrue(done.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (service.activeCount() != 0 && System.nanoTime() < deadline) {
        Thread.sleep(RETRY_PAUSE_MILLISECONDS);
      }
      assertEquals(0, service.activeCount());
      assertEquals(SubmissionResult.ACCEPTED, service.submit(() -> { }));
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
    assertEquals(SubmissionResult.NOT_ACCEPTING, service.submit(() -> fail("Inactive admission must reject")));
    assertTrue(service.close(Duration.ZERO));
    assertEquals(SubmissionResult.NOT_ACCEPTING, service.submit(() -> fail("Closed admission must reject")));
    assertThrows(IllegalStateException.class, service::activate);
  }
}

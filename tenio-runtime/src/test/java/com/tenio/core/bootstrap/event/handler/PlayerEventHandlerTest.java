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

package com.tenio.core.bootstrap.event.handler;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.result.PlayerRequestRejectionReason;
import com.tenio.core.event.handler.implement.PlayerEventHandler;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.handler.event.EventDisconnectPlayer;
import com.tenio.core.handler.event.EventPlayerConnectionResumed;
import com.tenio.core.handler.event.EventPlayerConnectionRetry;
import com.tenio.core.handler.event.EventPlayerLogin;
import com.tenio.core.handler.event.EventReceivedMessageFromPlayer;
import com.tenio.core.handler.event.EventPlayerRequestRejected;
import com.tenio.core.handler.event.EventSendMessageToPlayer;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import java.lang.reflect.Field;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises player event handler behavior through {@code testInitialize}, {@code testPlayerLoginEvent}, {@code
 * testPlayerConnectionRetryEvent} and related scenarios.
 */
@DisplayName("Unit Test Cases For PlayerEventHandler")
class PlayerEventHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    PlayerEventHandlerTest() {
    }

  /**
   * Tests initialize with all null event listeners does not throw.
   */
  @Test
  @DisplayName("Test initialize with all null event listeners does not throw")
  void testInitialize() {
    PlayerEventHandler playerEventHandler = new PlayerEventHandler();
    playerEventHandler.initialize(EventManager.newInstance());
  }

  /**
   * Tests pLAYER_LOGIN event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test PLAYER_LOGIN event dispatches to listener")
  void testPlayerLoginEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager em = EventManager.newInstance();
    EventPlayerLogin<Player> mockEvent = mock(EventPlayerLogin.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventPlayerLogin");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    Player player = mock(Player.class);
    em.emit(ServerEvent.PLAYER_LOGIN, player);
    verify(mockEvent).onPlayerLogin(player);
  }

  /**
   * Tests pLAYER_CONNECTION_RETRY event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test PLAYER_CONNECTION_RETRY event dispatches to listener")
  void testPlayerConnectionRetryEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager em = EventManager.newInstance();
    EventPlayerConnectionRetry<Player, DataCollection> mockEvent =
        mock(EventPlayerConnectionRetry.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventPlayerConnectionRetry");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    ReliableConnection connection = mock(ConnectionContext.class);
    DataCollection message = mock(DataCollection.class);
    em.emit(ServerEvent.PLAYER_CONNECTION_RETRY, connection, message);
    verify(mockEvent).onPlayerConnectionRetry(connection, message);
  }

  /**
   * Tests pLAYER_CONNECTION_RESUMED event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test PLAYER_CONNECTION_RESUMED event dispatches to listener")
  void testPlayerConnectionResumedEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager em = EventManager.newInstance();
    EventPlayerConnectionResumed<Player> mockEvent = mock(EventPlayerConnectionResumed.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventPlayerConnectionResumed");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    Player player = mock(Player.class);
    ReliableConnection connection = mock(ConnectionContext.class);
    em.emit(ServerEvent.PLAYER_CONNECTION_RESUMED, player, connection);
    verify(mockEvent).onPlayerConnectionResumed(player, connection);
  }

  /**
   * Tests optional rejection dispatch for requests before and after command resolution.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  void testPlayerRequestRejectedEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager events = EventManager.newInstance();
    EventPlayerRequestRejected<Player> observer = mock(EventPlayerRequestRejected.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventPlayerRequestRejected");
    field.setAccessible(true);
    field.set(handler, observer);
    handler.initialize(events);
    events.subscribe();
    Player player = mock(Player.class);
    events.emit(ServerEvent.PLAYER_REQUEST_REJECTED, player, PlayerRequestRejectionReason.MAILBOX_FULL, null);
    events.emit(ServerEvent.PLAYER_REQUEST_REJECTED, player, PlayerRequestRejectionReason.RATE_LIMITED, (short) 42);
    verify(observer).onPlayerRequestRejected(player, PlayerRequestRejectionReason.MAILBOX_FULL, Optional.empty());
    verify(observer).onPlayerRequestRejected(player, PlayerRequestRejectionReason.RATE_LIMITED, Optional.of((short) 42));
  }

  /**
   * Tests rECEIVED_MESSAGE_FROM_PLAYER event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test RECEIVED_MESSAGE_FROM_PLAYER event dispatches to listener")
  void testReceivedMessageFromPlayerEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager em = EventManager.newInstance();
    EventReceivedMessageFromPlayer<Player, DataCollection> mockEvent =
        mock(EventReceivedMessageFromPlayer.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventReceivedMessageFromPlayer");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    Player player = mock(Player.class);
    DataCollection message = mock(DataCollection.class);
    em.emit(ServerEvent.RECEIVED_MESSAGE_FROM_PLAYER, player, message);
    verify(mockEvent).onReceivedMessageFromPlayer(player, message);
  }

  /**
   * Tests sEND_MESSAGE_TO_PLAYER event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test SEND_MESSAGE_TO_PLAYER event dispatches to listener")
  void testSendMessageToPlayerEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager em = EventManager.newInstance();
    EventSendMessageToPlayer<Player, DataCollection> mockEvent =
        mock(EventSendMessageToPlayer.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventSendMessageToPlayer");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    Player player = mock(Player.class);
    DataCollection message = mock(DataCollection.class);
    em.emit(ServerEvent.SEND_MESSAGE_TO_PLAYER, player, message);
    verify(mockEvent).onSendMessageToPlayer(player, message);
  }

  /**
   * Tests dISCONNECT_PLAYER event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test DISCONNECT_PLAYER event dispatches to listener")
  void testDisconnectPlayerEvent() throws Exception {
    PlayerEventHandler handler = new PlayerEventHandler();
    EventManager em = EventManager.newInstance();
    EventDisconnectPlayer<Player> mockEvent = mock(EventDisconnectPlayer.class);
    Field field = PlayerEventHandler.class.getDeclaredField("eventDisconnectPlayer");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    Player player = mock(Player.class);
    em.emit(ServerEvent.DISCONNECT_PLAYER, player, PlayerDisconnectMode.IDLE);
    verify(mockEvent).onDisconnectPlayer(player, PlayerDisconnectMode.IDLE);
  }
}

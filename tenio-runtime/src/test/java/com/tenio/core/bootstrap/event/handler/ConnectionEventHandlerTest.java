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

import com.tenio.core.entity.define.result.ConnectionAdmission;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.result.AccessDatagramChannelResult;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.event.handler.implement.ConnectionEventHandler;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.handler.event.EventAccessDatagramChannelRequestValidation;
import com.tenio.core.handler.event.EventAccessDatagramChannelRequestValidationResult;
import com.tenio.core.handler.event.EventConnectionEstablishedResult;
import com.tenio.core.handler.event.EventConnectionWillBeClosed;
import com.tenio.core.handler.event.EventWriteMessageToConnection;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import java.lang.reflect.Field;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Exercises connection event handler behavior through {@code testInitialize}, {@code
 * testConnectionRefusedEvent} and related scenarios.
 */
@DisplayName("Unit Test Cases For ConnectionEventHandler")
class ConnectionEventHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    ConnectionEventHandlerTest() {
    }

  /**
   * Tests initialize with all null event listeners does not throw.
   */
  @Test
  @DisplayName("Test initialize with all null event listeners does not throw")
  void testInitialize() {
    ConnectionEventHandler connectionEventHandler = new ConnectionEventHandler();
    connectionEventHandler.initialize(new EventManager());
  }

  /**
   * Tests early refusal dispatches to the unified listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @SuppressWarnings("unchecked")
  @DisplayName("Test refused establishment result dispatches to unified listener")
  void testConnectionRefusedEvent() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventConnectionEstablishedResult<DataCollection> mockEvent =
        mock(EventConnectionEstablishedResult.class);
    Field field = ConnectionEventHandler.class.getDeclaredField("eventConnectionEstablishedResult");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    ConnectionAdmission<DataCollection> admission = ConnectionAdmission.refused(
        new ConnectionRefusal("rejected-peer", "provider", Optional.empty()),
        ConnectionEstablishedResult.ADDRESS_BANNED);
    em.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, admission);
    verify(mockEvent).onConnectionEstablishedResult(admission);
  }

  /**
   * Tests cONNECTION_ESTABLISHED_RESULT event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test CONNECTION_ESTABLISHED_RESULT event dispatches to listener")
  void testConnectionEstablishedResultEvent() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventConnectionEstablishedResult<DataCollection> mockEvent =
        mock(EventConnectionEstablishedResult.class);
    Field field = ConnectionEventHandler.class.getDeclaredField("eventConnectionEstablishedResult");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    ReliableConnection connection = mock(ManagedConnection.class);
    DataCollection message = mock(DataCollection.class);
    var admission = ConnectionAdmission.accepted(connection, message);
    em.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, admission);
    verify(mockEvent).onConnectionEstablishedResult(admission);
  }

  /**
   * Tests cONNECTION_WILL_BE_CLOSED event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test CONNECTION_WILL_BE_CLOSED event dispatches to listener")
  void testConnectionWillBeClosedEvent() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventConnectionWillBeClosed mockEvent = mock(EventConnectionWillBeClosed.class);
    Field field = ConnectionEventHandler.class.getDeclaredField("eventConnectionWillBeClosed");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    ReliableConnection connection = mock(ManagedConnection.class);
    em.emit(ServerEvent.CONNECTION_WILL_BE_CLOSED, connection, PlayerDisconnectMode.CLIENT_REQUEST);
    verify(mockEvent).onConnectionWillBeClosed(connection, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests connection_WRITE_MESSAGE event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("Test CONNECTION_WRITE_MESSAGE event dispatches to listener")
  void testConnectionWriteMessageEvent() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventWriteMessageToConnection mockEvent = mock(EventWriteMessageToConnection.class);
    Field field = ConnectionEventHandler.class.getDeclaredField("eventWriteMessageToConnection");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    ReliableConnection connection = mock(ManagedConnection.class);
    Packet packet = new Packet();
    byte[] data = {1, 2};
    byte[] fragment = {3, 4};
    packet.setData(data);
    packet.setFragmentBuffer(fragment);
    doAnswer(invocation -> {
      Packet observed = invocation.getArgument(1);
      observed.getData()[0] = 9;
      observed.getFragmentBuffer()[0] = 9;
      return null;
    }).when(mockEvent).onWriteMessageToConnection(connection, packet);

    em.emit(ServerEvent.CONNECTION_WRITE_MESSAGE, connection, packet);

    assertArrayEquals(new byte[]{1, 2}, data);
    assertArrayEquals(new byte[]{3, 4}, fragment);
    verify(mockEvent).onWriteMessageToConnection(connection, packet);
  }

  /**
   * Tests aCCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION event dispatches to listener")
  void testAccessDatagramChannelRequestValidationEvent() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventAccessDatagramChannelRequestValidation<DataCollection> mockEvent =
        mock(EventAccessDatagramChannelRequestValidation.class);
    Field field = ConnectionEventHandler.class
        .getDeclaredField("eventAccessDatagramChannelRequestValidation");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    DataCollection message = mock(DataCollection.class);
    em.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION, message);
    verify(mockEvent).onAccessDatagramChannelRequestValidation(message);
  }

  /**
   * Tests aCCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT event dispatches to listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT event dispatches to listener")
  void testAccessDatagramChannelRequestValidationResultEvent() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventAccessDatagramChannelRequestValidationResult<Player> mockEvent =
        mock(EventAccessDatagramChannelRequestValidationResult.class);
    Field field = ConnectionEventHandler.class
        .getDeclaredField("eventAccessDatagramChannelRequestValidationResult");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    Player player = mock(Player.class);
    var datagram = mock(DatagramConnection.class);
    em.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT, player, datagram,
        AccessDatagramChannelResult.SUCCESS);
    verify(mockEvent).onAccessDatagramChannelRequestValidationResult(player, datagram,
        AccessDatagramChannelResult.SUCCESS);
  }

  /**
   * Tests aCCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT event with null player.
   *
   * @throws Exception if the fixture operation fails
   */
  @SuppressWarnings("unchecked")
  @Test
  @DisplayName("Test ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT event with null player")
  void testAccessDatagramChannelRequestValidationResultWithNullPlayer() throws Exception {
    ConnectionEventHandler handler = new ConnectionEventHandler();
    EventManager em = new EventManager();
    EventAccessDatagramChannelRequestValidationResult<Player> mockEvent =
        mock(EventAccessDatagramChannelRequestValidationResult.class);
    Field field = ConnectionEventHandler.class
        .getDeclaredField("eventAccessDatagramChannelRequestValidationResult");
    field.setAccessible(true);
    field.set(handler, mockEvent);
    handler.initialize(em);
    em.subscribe();
    em.emit(ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT, null, null,
        AccessDatagramChannelResult.PLAYER_NOT_FOUND);
    verify(mockEvent).onAccessDatagramChannelRequestValidationResult(null, null,
        AccessDatagramChannelResult.PLAYER_NOT_FOUND);
  }
}

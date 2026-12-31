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

package com.tenio.core.handler.event;

import com.tenio.core.entity.define.result.ConnectionAdmission;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.common.data.DataCollection;
import com.tenio.core.entity.Player;
import com.tenio.core.entity.Room;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerLeaveRoomMode;
import com.tenio.core.entity.define.mode.RoomRemoveMode;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.define.result.PlayerJoinedRoomResult;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.entity.Channel;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Exercises event handler interfaces behavior through {@code testEventReceivedMessageFromPlayer}, {@code
 * testEventSendMessageToPlayer}, {@code testEventServerInitialization} and related scenarios.
 */
@DisplayName("Unit Test Cases For EventHandler Interfaces")
class EventHandlerInterfacesTest {

    /**
     * Creates a test instance for JUnit.
     */
    EventHandlerInterfacesTest() {
    }

  /**
   * Tests eventReceivedMessageFromPlayer.
   */
  @Test
  @DisplayName("Test EventReceivedMessageFromPlayer")
  void testEventReceivedMessageFromPlayer() {
    EventReceivedMessageFromPlayer<Player, DataCollection> handler = (player, message) -> {
    };
    handler.onReceivedMessageFromPlayer(Mockito.mock(Player.class), Mockito.mock(DataCollection.class));
  }

  /**
   * Tests eventSendMessageToPlayer.
   */
  @Test
  @DisplayName("Test EventSendMessageToPlayer")
  void testEventSendMessageToPlayer() {
    EventSendMessageToPlayer<Player, DataCollection> handler = (player, message) -> {
    };
    handler.onSendMessageToPlayer(Mockito.mock(Player.class), Mockito.mock(DataCollection.class));
  }

  /**
   * Tests eventServerInitialization.
   */
  @Test
  @DisplayName("Test EventServerInitialization")
  void testEventServerInitialization() {
    EventServerInitialization handler = (serverName) -> {
    };
    handler.onServerInitialization("server");
  }

  /**
   * Tests eventDisconnectPlayer.
   */
  @Test
  @DisplayName("Test EventDisconnectPlayer")
  void testEventDisconnectPlayer() {
    EventDisconnectPlayer<Player> handler = (player, mode) -> {
    };
    handler.onDisconnectPlayer(Mockito.mock(Player.class), PlayerDisconnectMode.IDLE);
  }

  /**
   * Tests eventWriteMessageToConnection.
   */
  @Test
  @DisplayName("Test EventWriteMessageToConnection")
  void testEventWriteMessageToConnection() {
    EventWriteMessageToConnection handler = (connection, packet) -> {
    };
    handler.onWriteMessageToConnection(Mockito.mock(ManagedConnection.class), Mockito.mock(Packet.class));
  }

  /**
   * Tests eventBroadcastToChannel.
   */
  @Test
  @DisplayName("Test EventBroadcastToChannel")
  void testEventBroadcastToChannel() {
    EventBroadcastToChannel<Player, DataCollection> handler = (channel, player, message) -> {
    };
    handler.onBroadcastToChannel(Mockito.mock(Channel.class), Mockito.mock(Player.class),
        Mockito.mock(DataCollection.class));
  }

  /**
   * Tests eventRoomWillBeRemoved.
   */
  @Test
  @DisplayName("Test EventRoomWillBeRemoved")
  void testEventRoomWillBeRemoved() {
    EventRoomWillBeRemoved<Room> handler = (room, mode) -> {
    };
    handler.onRoomWillBeRemoved(Mockito.mock(Room.class), RoomRemoveMode.WHEN_EMPTY);
  }

  /**
   * Tests eventPlayerLogin.
   */
  @Test
  @DisplayName("Test EventPlayerLogin")
  void testEventPlayerLogin() {
    EventPlayerLogin<Player> handler = player -> {
    };
    handler.onPlayerLogin(Mockito.mock(Player.class));
  }

  /**
   * Tests eventPlayerSubscribedChannel.
   */
  @Test
  @DisplayName("Test EventPlayerSubscribedChannel")
  void testEventPlayerSubscribedChannel() {
    EventPlayerSubscribedChannel<Player> handler = (channel, player) -> {
    };
    handler.onPlayerSubscribedChannel(Mockito.mock(Channel.class), Mockito.mock(Player.class));
  }

  /**
   * Tests eventChannelCreated.
   */
  @Test
  @DisplayName("Test EventChannelCreated")
  void testEventChannelCreated() {
    EventChannelCreated handler = channel -> {
    };
    handler.onChannelCreated(Mockito.mock(Channel.class));
  }

  /**
   * Tests eventServerTeardown.
   */
  @Test
  @DisplayName("Test EventServerTeardown")
  void testEventServerTeardown() {
    EventServerTeardown handler = serverName -> {
    };
    handler.onServerTeardown("server");
  }

  /**
   * Tests eventFetchedCcuInfo.
   */
  @Test
  @DisplayName("Test EventFetchedCcuInfo")
  void testEventFetchedCcuInfo() {
    EventFetchedCcuInfo handler = numberPlayers -> {
    };
    handler.onFetchedCcuInfo(42);
  }

  /**
   * Tests eventChannelWillBeRemoved.
   */
  @Test
  @DisplayName("Test EventChannelWillBeRemoved")
  void testEventChannelWillBeRemoved() {
    EventChannelWillBeRemoved handler = channel -> {
    };
    handler.onChannelWillBeRemoved(Mockito.mock(Channel.class));
  }

  /**
   * Tests eventPlayerJoinedRoomResult.
   */
  @Test
  @DisplayName("Test EventPlayerJoinedRoomResult")
  void testEventPlayerJoinedRoomResult() {
    EventPlayerJoinedRoomResult<Player, Room> handler = (player, room, result) -> {
    };
    handler.onPlayerJoinedRoomResult(Mockito.mock(Player.class), Mockito.mock(Room.class),
        PlayerJoinedRoomResult.SUCCESS);
  }

  /**
   * Tests eventFetchedBandwidthInfo.
   */
  @Test
  @DisplayName("Test EventFetchedBandwidthInfo")
  void testEventFetchedBandwidthInfo() {
    EventFetchedBandwidthInfo handler =
        (readBytes, readPackets, readDroppedPackets, writtenBytes, writtenPackets, writtenDroppedPacketsByPolicy, writtenDroppedPacketsByFull) -> {
        };
    handler.onFetchedBandwidthInfo(1L, 2L, 3L, 4L, 5L, 6L, 7L);
  }

  /**
   * Tests eventPlayerConnectionRetry.
   */
  @Test
  @DisplayName("Test EventPlayerConnectionRetry")
  void testEventPlayerConnectionRetry() {
    EventPlayerConnectionRetry<Player, DataCollection> handler =
        (connection, message) -> Optional.empty();
    var result = handler.onPlayerConnectionRetry(Mockito.mock(ManagedConnection.class),
        Mockito.mock(DataCollection.class));
    assertTrue(result.isEmpty());
  }

  /**
   * Tests eventPlayerBeforeLeaveRoom.
   */
  @Test
  @DisplayName("Test EventPlayerBeforeLeaveRoom")
  void testEventPlayerBeforeLeaveRoom() {
    EventPlayerBeforeLeaveRoom<Player, Room> handler = (player, room, mode) -> {
    };
    handler.onPlayerBeforeLeaveRoom(Mockito.mock(Player.class), Mockito.mock(Room.class),
        PlayerLeaveRoomMode.CONNECTION_CLOSED);
  }

  /**
   * Tests eventConnectionEstablishedResult.
   */
  @Test
  @DisplayName("Test EventConnectionEstablishedResult")
  void testEventConnectionEstablishedResult() {
    EventConnectionEstablishedResult<DataCollection> handler = admission -> {
    };
    handler.onConnectionEstablishedResult(ConnectionAdmission.accepted(
        Mockito.mock(ManagedConnection.class), Mockito.mock(DataCollection.class)));
  }

  /**
   * Tests eventConnectionWillBeClosed.
   */
  @Test
  @DisplayName("Test EventConnectionWillBeClosed")
  void testEventConnectionWillBeClosed() {
    EventConnectionWillBeClosed handler = (connection, mode) -> {
    };
    handler.onConnectionWillBeClosed(Mockito.mock(ManagedConnection.class), PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /**
   * Tests eventPlayerUnsubscribedChannel.
   */
  @Test
  @DisplayName("Test EventPlayerUnsubscribedChannel")
  void testEventPlayerUnsubscribedChannel() {
    EventPlayerUnsubscribedChannel<Player> handler = (channel, player) -> {
    };
    handler.onPlayerUnsubscribedChannel(Mockito.mock(Channel.class), Mockito.mock(Player.class));
  }

  /**
   * Tests refused establishment using the same event interface.
   */
  @Test
  @DisplayName("Test refused EventConnectionEstablishedResult")
  void testRefusedConnectionAdmissionEvent() {
    EventConnectionEstablishedResult<DataCollection> handler = admission -> {
    };
    handler.onConnectionEstablishedResult(ConnectionAdmission.refused(
        new ConnectionRefusal("peer", "provider", Optional.empty()), ConnectionEstablishedResult.ADDRESS_BANNED));
  }
}

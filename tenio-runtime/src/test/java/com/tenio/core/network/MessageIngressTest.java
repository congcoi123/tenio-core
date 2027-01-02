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

package com.tenio.core.network;

import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import org.junit.jupiter.api.Test;

/**
 * Verifies complete-message application processing without any physical transport implementation.
 *
 * @since 2.0.0
 */
class MessageIngressTest {

    /**
     * Creates a test instance for JUnit.
     */
    MessageIngressTest() {
    }

  /** A duplicate initial message cannot emit another admission event. */
  @Test
  void initialRequestIsReservedBeforeEvent() {
    var events = mock(EventManager.class);
    var decoder = mock(BinaryPacketDecoder.class);
    var statistics = mock(NetworkReaderStatistic.class);
    var connection = mock(ManagedConnection.class);
    var message = mock(DataCollection.class);
    byte[] packet = {1, 2, 3};
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.NONE)).thenReturn(true);
    when(connection.tryQueueInitialConnectionRequest()).thenReturn(true, false);
    when(decoder.decodeWithSize(packet)).thenReturn(new BinaryPacketDecoder.DecodedPacket(message, 0));

    var ingress = new MessageIngress(events, decoder, statistics);
    ingress.receive(connection, packet);
    ingress.receive(connection, packet);

    verify(events).emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
    verify(statistics, times(2)).updateReadPackets(1);
    verify(connection, times(2)).addReadBytes(packet.length);
    verify(connection, times(2)).setLastReliableReadTime(anyLong());
  }

  /** Inactive, empty and associating input must not reach packet decoding. */
  @Test
  void emptyInactiveAndAssociatingMessagesDoNotDecode() {
    var events = mock(EventManager.class);
    var decoder = mock(BinaryPacketDecoder.class);
    var statistics = mock(NetworkReaderStatistic.class);
    var connection = mock(ManagedConnection.class);
    var ingress = new MessageIngress(events, decoder, statistics);

    ingress.receive(connection, new byte[0]);
    ingress.receive(connection, new byte[] {1});
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DOING)).thenReturn(true);
    ingress.receive(connection, new byte[] {1});

    verifyNoInteractions(events, decoder, statistics);
  }

  /**
   * An established connection receives a whole message; a full queue is counted as a drop.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void establishedMessageCountsRejectedDispatchOnce() throws Exception {
    var events = mock(EventManager.class);
    var decoder = mock(BinaryPacketDecoder.class);
    var statistics = mock(NetworkReaderStatistic.class);
    var connection = mock(ManagedConnection.class);
    var message = mock(DataCollection.class);
    byte[] packet = {1, 2, 3};
    when(connection.isActivated()).thenReturn(true);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    when(decoder.decodeWithSize(packet)).thenReturn(new BinaryPacketDecoder.DecodedPacket(message, 0));
    when(events.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message, 0)).thenReturn(false);

    new MessageIngress(events, decoder, statistics).receive(connection, packet);

    verify(decoder).decodeWithSize(packet);
    verify(events).emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message, 0);
    verify(statistics).updateReadBytes(packet.length);
    verify(statistics).updateReadDroppedPackets(1);
    verify(connection).setLastReliableReadTime(anyLong());
    verify(connection, never()).close();
    verifyNoMoreInteractions(events);
  }
}

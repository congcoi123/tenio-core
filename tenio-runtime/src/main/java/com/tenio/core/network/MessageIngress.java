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

import com.tenio.common.logger.SystemLogger;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.configuration.define.ServerEvent;
import java.io.IOException;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.statistic.NetworkReaderStatistic;

/**
 * Processes complete reliable messages after a provider has admitted the physical connection.
 *
 * <p>Message boundaries are preserved by the provider: the runtime does not add or strip a
 * stream length prefix. The provider owns negotiation, fragmentation, size validation and
 * physical closure. This dispatcher owns admission-request reservation, reliable receive
 * accounting, application decoding and bounded inbound queue dispatch. Call it in message
 * order for each connection; no order is assumed across different channels.
 *
 * @see Network
 * @since 2.0.0
 */
public final class MessageIngress extends SystemLogger {

  private final EventManager eventManager;
  private final BinaryPacketDecoder binaryPacketDecoder;
  private final NetworkReaderStatistic networkReaderStatistic;

  /**
   * Creates a dispatcher backed by the runtime event, decoder and traffic accounting services.
   *
   * @param eventManager asynchronous application events
   * @param binaryPacketDecoder decoder of a complete application packet
   * @param networkReaderStatistic aggregate receive accounting
   */
  public MessageIngress(EventManager eventManager, BinaryPacketDecoder binaryPacketDecoder,
      NetworkReaderStatistic networkReaderStatistic) {
    this.eventManager = eventManager;
    this.binaryPacketDecoder = binaryPacketDecoder;
    this.networkReaderStatistic = networkReaderStatistic;
  }

  /**
   * Dispatches a complete nonempty binary message from an admitted connection.
   * Inactive connections and in-progress associations do not update receive accounting.
   * An initial request is reserved before emitting the event so duplicate requests cannot
   * race admission. An established connection submits to bounded Player execution.
   *
   * @param connection current physical connection that received the message
   * @param binaries complete validated application bytes
   */
  public void receive(Connection connection, byte[] binaries) {
    if (binaries.length == 0) {
      return;
    }
    if (!connection.isActivated()) {
      if (isDebugEnabled()) {
        debug("READ MESSAGE CHANNEL", "Connection is inactivated: ", connection.toString());
      }
      return;
    }

    if (connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)) {
      if (isDebugEnabled()) {
        debug("READ MESSAGE CHANNEL",
            "Connection is associating to a player, rejects message: ", connection.toString());
      }
      return;
    }

    ConnectionContext.require(connection).addReadBytes(binaries.length);
    ConnectionContext.require(connection).setLastReliableReadTime(TimeUtility.currentTimeMillis());
    networkReaderStatistic.updateReadBytes(binaries.length);
    networkReaderStatistic.updateReadPackets(1);

    var message = binaryPacketDecoder.decode(binaries);
    if (message == null) {
      return;
    }

    if (connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)) {
      // Reserve before the asynchronous event; a second pre-admission frame
      // must not compete with the first connection request.
      if (ConnectionContext.require(connection).tryQueueInitialConnectionRequest()) {
        eventManager.emit(ServerEvent.SESSION_REQUEST_CONNECTION, connection, message);
      }
    } else if (connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)) {
      if (Boolean.FALSE.equals(eventManager.emit(ServerEvent.SESSION_READ_MESSAGE, connection, message))) {
          networkReaderStatistic.updateReadDroppedPackets(1);
          try {
            connection.close();
          } catch (IOException failure) {
            if (isErrorEnabled()) {
              error(failure, "Reliable input execution capacity exhausted");
            }
          }
        }
    }
  }
}

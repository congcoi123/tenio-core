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

package com.tenio.core.network.ingress.implement;

import com.tenio.common.data.DataCollection;
import com.tenio.common.utility.TimeUtility;
import com.tenio.core.configuration.define.ServerEvent;
import java.io.IOException;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.ingress.frame.BinaryPacketFramer;
import com.tenio.core.network.ingress.frame.PacketFramingListener;

/**
 * Frames ordered stream bytes, reserves the first request and dispatches decoded messages.
 *
 * @since 2.0.0
 */
public class StreamIngress extends AbstractIoHandler implements PacketFramingListener {

  private final BinaryPacketFramer binaryPacketFramer;

  /**
   * Creates the ingress for a configured packet decoder.
   * @param eventManager server event dispatcher
   */
  public StreamIngress(EventManager eventManager) {
    super(eventManager);
    binaryPacketFramer = new BinaryPacketFramer();
  }

  @Override
  public void onFramedResult(Connection connection, DataCollection message) {
    if (message == null) {
      if (isDebugEnabled()) {
        debug("READ STREAM", "Trying to decode a null message on connection: ",
            connection.toString());
      }
      return;
    }

    networkReaderStatistic.updateReadPackets(1);

    if (connection.isAssociatedToPlayer(Connection.AssociatedState.DOING)) {
      if (isDebugEnabled()) {
        debug("READ STREAM", "Connection is associating to a player: ", connection.toString(),
            " Rejected message: ", message);
      }
      return;
    }

    if (connection.isAssociatedToPlayer(Connection.AssociatedState.NONE)) {
      // Reserve before the asynchronous event; a second pre-admission frame
      // must not compete with the first connection request.
      if (ConnectionContext.require(connection).tryQueueInitialConnectionRequest()) {
        eventManager.emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
      }
    } else if (connection.isAssociatedToPlayer(Connection.AssociatedState.DONE)) {
      if (Boolean.FALSE.equals(eventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message))) {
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

  /**
   * Receives ordered bytes on the exact accepted connection.
   * @param connection current connection
   * @param binaries received bytes
   */
  public void connectionRead(Connection connection, byte[] binaries) {
    if (binaries.length > 0) {
      // Record stream receipt before decoding; datagrams share the inbound processor.
      ConnectionContext.require(connection).setLastReliableReadTime(TimeUtility.currentTimeMillis());
    }
    binaryPacketFramer.framing(connection, binaries);
  }

  /**
   * Returns the configured packet decoder.
   * @return decoder
   */
  public BinaryPacketDecoder getPacketDecoder() {
    return binaryPacketFramer.getBinaryPacketDecoder();
  }

  /**
   * Configures the packet decoder before ingress starts.
   * @param packetDecoder decoder
   */
  public void setPacketDecoder(BinaryPacketDecoder packetDecoder) {
    binaryPacketFramer.setBinaryPacketDecoder(packetDecoder);
    binaryPacketFramer.setPacketFramingResult(this);
  }
}

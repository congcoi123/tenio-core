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
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.manager.AbstractManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.ingress.frame.BinaryPacketFramer;
import com.tenio.core.network.ingress.frame.PacketFramingListener;

/**
 * Frames ordered stream bytes, reserves the first request and dispatches decoded messages.
 *
 * @since 2.0.0
 */
public final class StreamIngress extends AbstractManager implements PacketFramingListener {

  private final BinaryPacketFramer binaryPacketFramer;
  private NetworkReaderStatistic networkReaderStatistic;

  /**
   * Creates the ingress for a configured packet decoder.
   * @param eventManager server event dispatcher
   */
  public StreamIngress(EventManager eventManager) {
    this(eventManager, BinaryPacketFramer.DEFAULT_MAX_FRAME_BYTES);
  }

  /**
   * Creates the Stream ingress for a validated runtime frame budget.
   *
   * @param eventManager server event manager
   * @param maximumFrameBytes maximum encoded frame body size
   */
  public StreamIngress(EventManager eventManager, int maximumFrameBytes) {
    super(eventManager);
    binaryPacketFramer = new BinaryPacketFramer(maximumFrameBytes);
  }

  @Override
  public void onFramedResult(ReliableConnection connection, DataCollection message) {
    onFramedResult(connection, message, 0);
  }

  @Override
  public void onFramedResult(ReliableConnection connection, DataCollection message, int bytes) {
    if (message == null) {
      if (isDebugEnabled()) {
        debug("READ STREAM", "Trying to decode a null message on connection: ",
            connection.toString());
      }
      return;
    }

    networkReaderStatistic.updateReadPackets(1);

    if (connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DOING)) {
      if (isDebugEnabled()) {
        debug("READ STREAM", "ReliableConnection is associating to a player: ", connection.toString(),
            " Rejected message: ", message);
      }
      return;
    }

    if (connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.NONE)) {
      // Reserve before the asynchronous event; a second pre-admission frame
      // must not compete with the first connection request.
      if (ManagedConnection.require(connection).tryQueueInitialConnectionRequest()) {
        eventManager.emit(ServerEvent.CONNECTION_REQUESTED, connection, message);
      }
    } else if (connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)) {
      if (Boolean.FALSE.equals(eventManager.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message, bytes))) {
        networkReaderStatistic.updateReadDroppedPackets(1);
      }
    }
  }

  /**
   * Receives ordered bytes on the exact accepted connection.
   * @param connection current connection
   * @param binaries received bytes
   */
  public void connectionRead(ReliableConnection connection, byte[] binaries) {
    if (binaries.length > 0) {
      // Record reliable Stream receipt before decoding; Datagram traffic must not renew this timestamp.
      ManagedConnection.require(connection).setLastReliableReadTime(TimeUtility.currentTimeMillis());
    }
    try {
      binaryPacketFramer.framing(connection, binaries);
    } catch (BinaryPacketFramer.InvalidFrameLength failure) {
      networkReaderStatistic.updateReadDroppedPackets(1);
      throw failure;
    }
  }

  /**
   * Releases partial input after the Stream ingress owner has finished.
   *
   * @param connection retired physical connection
   */
  public void discard(ReliableConnection connection) {
    binaryPacketFramer.discard(connection);
  }



  /**
   * Configures shared network read counters before ingress starts.
   *
   * @param statistics the server network read counters
   */
  public void setNetworkReaderStatistic(NetworkReaderStatistic statistics) {
    networkReaderStatistic = statistics;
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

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

package com.tenio.core.network.zero.engine.writer.implement;

import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import java.io.IOException;

/**
 * The Datagram writing handler.
 */
public final class DatagramWriterHandler extends AbstractWriterHandler {

  private DatagramWriterHandler() {
  }

  /**
   * Retrieves a new instance of datagram writer handler.
   *
   * @return a new instance of {@link DatagramWriterHandler}
   */
  public static DatagramWriterHandler newInstance() {
    return new DatagramWriterHandler();
  }

  @Override
  public void send(OutboundQueue outboundQueue, Connection connection, Packet packet) {
    // retrieve the datagram channel instance from connection
    var datagramChannel = ConnectionContext.require(connection).fetchDatagramChannel();

    // the InetSocketAddress should be saved and updated when the datagram channel receive
    // messages from the client
    var remoteAddress = connection.getDatagramRemoteAddress();

    // the datagram need to be declared first, something went wrong here, need to
    // log the exception content
    if (datagramChannel == null) {
      if (isErrorEnabled()) {
        error("{DATAGRAM CHANNEL SEND} ", "UDP Packet cannot be sent to ", connection.toString(),
            ", no DatagramChannel was set");
      }
      return;
    } else if (remoteAddress == null) {
      if (isErrorEnabled()) {
        error("{DATAGRAM CHANNEL SEND} ", "UDP Packet cannot be sent to ", connection.toString(),
            ", no InetSocketAddress was set");
      }
      return;
    }

    packet = getPacketEncoder().encode(packet);

    // the datagram channel will send data by packet, so no fragment using here
    byte[] sendingData = packet.getData();
    if (sendingData == null || sendingData.length == 0) {
      if (isDebugEnabled()) {
        debug("DATAGRAM CHANNEL SEND", "Empty data, nothing to write for connection: ", connection);
      }
      // now the packet can be safely removed
      outboundQueue.take();
      return;
    }

    // clear the buffer first
    getBuffer().clear();

    // buffer size is not enough, need to be allocated more bytes
    if (getBuffer().capacity() < sendingData.length) {
      if (isDebugEnabled()) {
        debug("DATAGRAM CHANNEL SEND", "Allocate new buffer from ", getBuffer().capacity(),
            " to ", sendingData.length, " bytes");
      }
      allocateBuffer(sendingData.length);
    }

    // copy data to buffer
    getBuffer().put(sendingData);

    // ready to send
    getBuffer().flip();

    int writtenBytes;
    try {
      // send data to the client
      writtenBytes = datagramChannel.send(getBuffer(), remoteAddress);
    } catch (IOException exception) {
      if (isErrorEnabled()) {
        error(exception, "Error occurred in writing on connection: ", connection.toString());
      }
      return;
    }

    // update statistic data
    getNetworkWriterStatistic().updateWrittenBytes(writtenBytes);
    getNetworkWriterStatistic().updateWrittenPackets(1);

    // update statistic data for connection
    ConnectionContext.require(connection).addWrittenBytes(writtenBytes);

    // it is always safe to remove the packet from queue hence it should be sent
    outboundQueue.take();

    // if the outbound queue still contains more packets, connection is activated, then put the
    // connection back to the tickets queue
    if (connection.isActivated() && !outboundQueue.isSnapshotEmpty()) {
      getConnectionTicketsQueue(connection.getId()).add(connection);
    }
  }
}

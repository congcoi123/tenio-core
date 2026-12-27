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

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.zero.fixture.HistoricalConnectionContext;
import com.tenio.core.utility.ExceptionUtility;
import java.io.IOException;
import java.nio.channels.SelectionKey;

/**
 * The Socket writing handler.
 */
public final class SocketWriterHandler extends AbstractWriterHandler {

  private SocketWriterHandler() {
  }

  /**
   * Creates a new instance of the socket writer handler.
   *
   * @return a new instance of {@link SocketWriterHandler}
   */
  public static SocketWriterHandler newInstance() {
    return new SocketWriterHandler();
  }

  @Override
  public void send(OutboundQueue outboundQueue, Connection connection, Packet packet) {
    var channel = HistoricalConnectionContext.socketOf(connection);

    // this channel can be deactivated by some reasons, no need to throw an exception here
    if (channel == null || !channel.isOpen() || !channel.isConnected()) {
      if (isDebugEnabled()) {
        debug("SOCKET CHANNEL SEND", "Skipping this packet, found null/closed socket for connection ",
            connection);
      }
      // in this case, just disconnect the connection if possible, it's no longer help writing data
      try {
        outboundQueue.clear();
        if (connection.isActivated()) {
          connection.close(ConnectionDisconnectMode.LOST_IN_WRITTEN, PlayerDisconnectMode.CONNECTION_LOST);
        }
      } catch (IOException exception) {
        if (isErrorEnabled()) {
          error(exception, "Error occurred in writing on connection: ", connection.toString());
        }
        return;
      }
      return;
    }

    // Encode exactly once. A fragmented packet already contains the encoded remainder.
    if (!packet.isFragmented()) {
      packet.hasLengthPrefixed(true);
      packet = getPacketEncoder().encode(packet);
    }
    // set priority for packet left unsent data (fragment)
    byte[] sendingData = packet.isFragmented() ? packet.getFragmentBuffer() : packet.getData();
    if (sendingData == null || sendingData.length == 0) {
      if (isDebugEnabled()) {
        debug("SOCKET CHANNEL SEND", "Empty data, nothing to write for connection: ", connection);
      }
      // now the packet can be safely removed
      outboundQueue.take();
      if (packet.isMarkedAsLast()) {
        closeAfterFinalPacket(outboundQueue, connection);
      }
      return;
    }

    // buffer size is not enough, need to be allocated more bytes
    if (getBuffer().capacity() < sendingData.length) {
      if (isDebugEnabled()) {
        debug("SOCKET CHANNEL SEND", "Allocate new buffer from ", getBuffer().capacity(), " to ",
            sendingData.length, " bytes");
      }
      allocateBuffer(sendingData.length);
    }

    // clear the buffer first
    getBuffer().clear();

    // copy data to the buffer
    getBuffer().put(sendingData);

    // ready to write on socket
    getBuffer().flip();

    // expect to write all data in buffer
    int expectedWritingBytes = getBuffer().remaining();
    int realWrittenBytes;

    // but it's up to the channel, so it's possible to get left unsent bytes
    try {
      realWrittenBytes = channel.write(getBuffer());
      var selectionKey = HistoricalConnectionContext.keyOf(connection);
      int currentOps = selectionKey.interestOps();
      // in this case, the channel is not interested in writing, so we are asking for it
      if (getBuffer().hasRemaining()) {
        if ((currentOps & SelectionKey.OP_WRITE) == 0) {
          selectionKey.interestOps(currentOps | SelectionKey.OP_WRITE);
          wakeupSelector(selectionKey);
        }
      } else {
        // nothing left to be written, the channel should not wait for that action, remove it
        if ((currentOps & SelectionKey.OP_WRITE) != 0) {
          selectionKey.interestOps(currentOps & ~SelectionKey.OP_WRITE);
          wakeupSelector(selectionKey);
        }
      }

    } catch (IOException exception) {
      if (isErrorEnabled() && !ExceptionUtility.messageContains(exception,
          ExceptionUtility.IGNORE_LOGGING_EXCEPTIONS)) {
        error(exception, "Error occurred in writing on connection: ", connection.toString());
      }
      // in this case, just disconnect the connection, it's no longer help writing data
      try {
        outboundQueue.clear();
        if (connection.isActivated()) {
          connection.close(ConnectionDisconnectMode.LOST_IN_WRITTEN, PlayerDisconnectMode.CONNECTION_LOST);
        }
      } catch (IOException exception1) {
        if (isErrorEnabled()) {
          error(exception1, "Error occurred in writing on connection: ", connection.toString());
        }
        return;
      }
      return;
    }

    // update statistic data
    getNetworkWriterStatistic().updateWrittenBytes(realWrittenBytes);

    // update statistic data for the connection too
    ConnectionContext.require(connection).addWrittenBytes(realWrittenBytes);

    // the left unwritten bytes should be remained to the queue for next process
    if (realWrittenBytes < expectedWritingBytes) {
      // create new bytes array to hold the left unsent bytes
      byte[] leftUnwrittenBytes = new byte[getBuffer().remaining()];

      // get bytes array value from buffer
      getBuffer().get(leftUnwrittenBytes);

      // save those bytes to the packet for next manipulation
      packet.setFragmentBuffer(leftUnwrittenBytes);
    } else {
      // the packet is complete; clear the retained remainder so a later queue operation or
      // packet reuse cannot mistake stale bytes for an unfinished write
      packet.setFragmentBuffer(null);

      // update the statistic data
      getNetworkWriterStatistic().updateWrittenPackets(1);

      // now the packet can be safely removed
      outboundQueue.take();

      // in case this packet is the last one, it closes the connection
      if (packet.isMarkedAsLast()) {
        closeAfterFinalPacket(outboundQueue, connection);
        return;
      }

      // if the outbound queue still contains more packets, connection is activated, and its channel
      // is alive, then put the connection back to the tickets queue
      if (connection.isActivated() && channel.isOpen() && channel.isConnected() && !outboundQueue.isSnapshotEmpty()) {
        getConnectionTicketsQueue(connection.getId()).add(connection);
      }
    }
  }

  /** Wakes the selector so interest-set changes made by a writer worker are observed promptly. */
  private void wakeupSelector(SelectionKey selectionKey) {
    var selector = selectionKey.selector();
    if (selector != null && selector.isOpen()) {
      selector.wakeup();
    }
  }

  private void closeAfterFinalPacket(OutboundQueue outboundQueue, Connection connection) {
    outboundQueue.clear();
    try {
      if (connection.isActivated()) {
        connection.close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
      }
    } catch (IOException exception) {
      if (isErrorEnabled()) {
        error(exception, "Error occurred in writing on connection: ", connection.toString());
      }
    }
  }

}

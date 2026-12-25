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

package com.tenio.core.network.zero.handler.implement;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.InboundQueueFullException;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.zero.handler.DatagramIoHandler;

import java.io.IOException;
import java.net.SocketAddress;
import com.tenio.core.transport.channel.DatagramSender;

/**
 * The implementation for datagram IO handler.
 */
public final class DatagramIoHandlerImpl extends AbstractIoHandler implements DatagramIoHandler {

  private DatagramIoHandlerImpl(EventManager eventManager) {
    super(eventManager);
  }

  /**
   * Retrieves a new instance of datagram handler.
   *
   * @param eventManager an instance of {@link EventManager}
   * @return a new instance of {@link DatagramIoHandler}
   */
  public static DatagramIoHandler newInstance(EventManager eventManager) {
    return new DatagramIoHandlerImpl(eventManager);
  }

  @Override
  public void channelRead(DatagramSender datagramChannel, SocketAddress remoteAddress,
                          DataCollection message) {
    eventManager.emit(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS, datagramChannel,
        remoteAddress, message);
  }

  @Override
  public void sessionRead(Connection session, DataCollection message) {
    try {
      ConnectionContext.require(session).enqueueInbound(message);
    } catch (InboundQueueFullException exception) {
      networkReaderStatistic.updateReadDroppedPackets(1);
    }
  }

  @Override
  public void channelException(DatagramSender datagramChannel, Exception exception) {
    // do nothing, the exception was already logged
  }

  @Override
  public void sessionException(Connection session, Exception exception) {
      try {
          session.close();
      } catch (IOException exception1) {
        if (isErrorEnabled()) {
          error(exception1, "Session closed with error: ", session.toString());
        }
      }
  }
}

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

import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.zero.fixture.HistoricalAddressRejection;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.utility.SocketUtility;
import com.tenio.core.network.ingress.implement.StreamIngress;
import com.tenio.core.network.zero.fixture.HistoricalSocketConnections;
import com.tenio.core.network.zero.handler.SocketIoHandler;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import java.io.IOException;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;

/**
 * Historical Zero native socket lifecycle; framing uses the current stream ingress.
 */
public final class SocketIoHandlerImpl extends StreamIngress
    implements SocketIoHandler {

  private SocketIoHandlerImpl(EventManager eventManager) {
    super(eventManager);
  }

  /**
   * Creates a new instance of the socket handler.
   *
   * @param eventManager the instance of {@link EventManager}
   * @return a new instance of {@link SocketIoHandler}
   */
  public static SocketIoHandler newInstance(EventManager eventManager) {
    return new SocketIoHandlerImpl(eventManager);
  }

  @Override
  public void channelActive(SocketChannel socketChannel, SelectionKey selectionKey) {
    HistoricalSocketConnections.forManager(connectionManager).createSocketConnection(socketChannel, selectionKey);
  }

  @Override
  public void channelActive(SocketChannel socketChannel, SelectionKey selectionKey,
                            ReliableStreamRegistration registration) {
    HistoricalSocketConnections.forManager(connectionManager).createSocketConnection(socketChannel, selectionKey, registration);
  }

  @Override
  public void channelInactive(SocketChannel socketChannel,
                              SelectionKey selectionKey,
                              ConnectionDisconnectMode connectionDisconnectMode) {
    var connection = HistoricalSocketConnections.forManager(connectionManager).getConnectionBySocket(socketChannel);
    if (connection != null && connection.isActivated()) {
      // if the socket is handled by its connection, let the connection processes
      try {
        connection.close(connectionDisconnectMode, PlayerDisconnectMode.CONNECTION_LOST);
      } catch (IOException exception) {
        if (isErrorEnabled()) {
          error(exception, "Connection closed with error: ", connection.toString());
        }
      }
    } else {
      // let the socket be closed
      try {
        SocketUtility.closeSocket(socketChannel, selectionKey);
      } catch (IOException exception) {
        if (isErrorEnabled()) {
          error(exception, "Socket closed with error: ", socketChannel.toString());
        }
      }
    }
  }

  @Override
  public void connectionException(ClientConnection connection, Exception exception) {
    // handle refused connection, it should send to the client the reason before closing connection
    if (exception instanceof HistoricalAddressRejection refusal) {
      eventManager.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, ConnectionAdmission.refused(
          new ConnectionRefusal(connection.id(), connection.providerId(), connection.remoteAddress()), refusal.result()));
    }
  }

  @Override
  public void connectionException(Connection connection, Exception exception) {
      try {
          connection.close();
      } catch (IOException exception1) {
        if (isErrorEnabled()) {
          error(exception1, "Connection closed with error: ", connection.toString());
        }
      }
  }

}

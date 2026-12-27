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

package com.tenio.core.network.zero.handler;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.ingress.BaseIoHandler;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;

/**
 * The Socket IO handler.
 */
public interface SocketIoHandler extends BaseIoHandler {

  /**
   * When a new message comes from a connection then this method is invoked.
   *
   * @param connection  the {@link Connection} using to communicate to client side
   * @param binaries an array of {@code byte} data sent by client side
   */
  void connectionRead(Connection connection, byte[] binaries);

  /**
   * When the first connection signal sent from client side to the server via socket (TCP) channel
   * then this method is invoked.
   *
   * @param socketChannel the active {@link SocketChannel}
   * @param selectionKey  the {@link SelectionKey} used to distinguish each socket channel in a selector
   */
  void channelActive(SocketChannel socketChannel, SelectionKey selectionKey);

  /**
   * Channel active.
   *
   * @param socketChannel fixture socket channel
   * @param selectionKey selector registration exercised by the fixture
   * @param registration fixture registration
   */
  default void channelActive(SocketChannel socketChannel, SelectionKey selectionKey,
                             ReliableStreamRegistration registration) {
    channelActive(socketChannel, selectionKey);
  }

  /**
   * When a disconnection signal sent from client side to the server via socket (TCP) channel
   * then this method is invoked.
   *
   * @param socketChannel            the inactive {@link SocketChannel}
   * @param selectionKey             the {@link SelectionKey}, selected for the socket channel by a selector
   * @param connectionDisconnectMode the {@link ConnectionDisconnectMode}
   */
  void channelInactive(SocketChannel socketChannel,
                       SelectionKey selectionKey,
                       ConnectionDisconnectMode connectionDisconnectMode);

  /**
   * Reports a physical connection failure from the historical engine.
   *
   * @param connection the refused physical provider facade
   * @param exception     an {@link Exception} emerging
   */
  void connectionException(ClientConnection connection, Exception exception);

  /**
   * Retrieves the packet decoder.
   *
   * @return an instance of {@link BinaryPacketDecoder}
   * @since 0.6.7
   */
  BinaryPacketDecoder getPacketDecoder();

  /**
   * Sets the packet decoder for the socket, every packet should be decoded for
   * the following steps. In theory, every kind of decoder should be acceptable,
   * for example a text decoder. However, this server is using binary decoder for all processes.
   *
   * @param packetDecoder an instance of {@link BinaryPacketDecoder}
   */
  void setPacketDecoder(BinaryPacketDecoder packetDecoder);
}

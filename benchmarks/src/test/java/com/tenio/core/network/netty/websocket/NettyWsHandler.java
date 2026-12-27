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

package com.tenio.core.network.netty.websocket;

import com.tenio.core.network.entity.connection.ConnectionRefusal;
import com.tenio.core.entity.define.result.ConnectionEstablishedResult;
import com.tenio.core.entity.define.result.ConnectionAdmission;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.network.MessageIngress;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.netty.HistoricalWebSocketConnections;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.transport.netty.NettyClientConnectionBridge;
import com.tenio.core.transport.netty.NettyClientConnectionBridge;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PongWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.util.ReferenceCountUtil;
import java.io.IOException;
import java.net.InetSocketAddress;

/**
 * Receive all messages sent from clients side. It converts serialize data to a system's object
 * for convenience and easy to use. It also handles the logic for the processing of players and
 * connections.
 */
public final class NettyWsHandler extends ChannelInboundHandlerAdapter {

  private final EventManager eventManager;
  private final HistoricalWebSocketConnections connectionManager;
  private final ConnectionFilter connectionFilter;
  private final MessageIngress messageIngress;
  private final NettyWsHandlerPrivateLogger logger;
  private final NettyClientConnectionBridge connectionBridge = new NettyClientConnectionBridge();

  private NettyWsHandler(EventManager eventManager, HistoricalWebSocketConnections connectionManager,
                         ConnectionFilter connectionFilter, BinaryPacketDecoder binaryPacketDecoder,
                         NetworkReaderStatistic networkReaderStatistic) {
    this.eventManager = eventManager;
    this.connectionManager = connectionManager;
    this.connectionFilter = connectionFilter;
    messageIngress = new MessageIngress(eventManager, binaryPacketDecoder, networkReaderStatistic);
    logger = new NettyWsHandlerPrivateLogger();
  }

  /**
   * Creates a new instance of the websocket handler.
   *
   * @param eventManager           the instance of {@link EventManager}
   * @param connectionManager         the instance of {@link HistoricalWebSocketConnections}
   * @param connectionFilter       the instance of {@link ConnectionFilter}
   * @param binaryPacketDecoder    the instance of {@link BinaryPacketDecoder}
   * @param networkReaderStatistic the instance of {@link NetworkReaderStatistic}
   * @return a new instance of {@link NettyWsHandler}
   */
  public static NettyWsHandler newInstance(EventManager eventManager, HistoricalWebSocketConnections connectionManager,
                                           ConnectionFilter connectionFilter,
                                           BinaryPacketDecoder binaryPacketDecoder,
                                           NetworkReaderStatistic networkReaderStatistic) {
    return new NettyWsHandler(eventManager, connectionManager, connectionFilter,
        binaryPacketDecoder, networkReaderStatistic);
  }

  @Override
  public void channelInactive(ChannelHandlerContext ctx) {
    connectionBridge.channelInactive(ctx.channel(), null);
    var connection = connectionManager.getConnectionByWebSocket(ctx.channel());
    // if the socket is handled by its connection, let the connection processes
    if (connection != null && connection.isActivated()) {
      try {
        connection.close(ConnectionDisconnectMode.LOST_IN_READ, PlayerDisconnectMode.CONNECTION_LOST);
      } catch (IOException exception) {
        if (logger.isErrorEnabled()) {
          logger.error(exception, "Connection: ", connection.toString());
        }
      }
    } else {
      // let the socket be closed
      ctx.channel().close();
    }
  }

  @Override
  public void channelRead(ChannelHandlerContext ctx, Object raw) {
    try {
      connectionBridge.attach(ctx.channel());
      if (raw instanceof PingWebSocketFrame ping) {
        ctx.writeAndFlush(new PongWebSocketFrame(ping.content().retain()));
        return;
      }
      if (raw instanceof CloseWebSocketFrame close) {
        ctx.writeAndFlush(close.retain()).addListener(future -> {
          try {
            var connection = connectionManager.getConnectionByWebSocket(ctx.channel());
            if (connection != null && connection.isActivated()) {
              connection.close(ConnectionDisconnectMode.CLIENT_REQUEST,
                  PlayerDisconnectMode.CLIENT_REQUEST);
            }
          } catch (IOException exception) {
            if (logger.isErrorEnabled()) {
              logger.error(exception, "Unable to close WebSocket connection");
            }
          } finally {
            ctx.close();
          }
        });
        return;
      }
      if (raw instanceof TextWebSocketFrame) {
        ctx.writeAndFlush(new CloseWebSocketFrame(1003, "Binary TenIO messages required"))
            .addListener(ChannelFutureListener.CLOSE);
        return;
      }
      // only allow this type of frame
      if (!(raw instanceof BinaryWebSocketFrame frame)) {
        return;
      }
      // convert the BinaryWebSocketFrame to bytes' array
      var buffer = frame.content();
      var binaries = new byte[buffer.readableBytes()];
      buffer.getBytes(buffer.readerIndex(), binaries);
      if (binaries.length == 0) {
        ctx.writeAndFlush(new CloseWebSocketFrame(1002, "Empty TenIO packet"))
            .addListener(ChannelFutureListener.CLOSE);
        return;
      }

      var connection = connectionManager.getConnectionByWebSocket(ctx.channel());

      if (connection == null) {
        var address = ((InetSocketAddress) ctx.channel().remoteAddress()).getAddress().getHostAddress();
        var result = connectionFilter.validateAndAddAddress(address);
        if (result != ConnectionEstablishedResult.SUCCESS) {
          var peer = new NettyClientConnectionBridge().attach(ctx.channel());
          try {
            eventManager.emit(ServerEvent.CONNECTION_ESTABLISHED_RESULT, ConnectionAdmission.refused(
                new ConnectionRefusal(peer.id(), peer.providerId(), peer.remoteAddress()), result));
          } finally {
            ctx.channel().close();
          }
          return;
        }

        connection = connectionManager.createWebSocketConnection(ctx.channel());
      }

      messageIngress.receive(connection, binaries);
    } finally {
      ReferenceCountUtil.release(raw);
    }
  }

  @Override
  public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
    var connection = connectionManager.getConnectionByWebSocket(ctx.channel());
    if (connection != null) {
      if (logger.isErrorEnabled()) {
        logger.error(cause, "Connection: ", connection.toString());
      }
        try {
            connection.close();
        } catch (IOException exception) {
          if (logger.isErrorEnabled()) {
            logger.error(exception, "Connection closed with error: ", connection.toString());
          }
        }
    } else {
      if (logger.isErrorEnabled()) {
        logger.error(cause, "Exception was occurred on channel: ", ctx.channel().toString());
      }
    }
    connectionBridge.channelInactive(ctx.channel(), cause);
    ctx.close();
  }
}

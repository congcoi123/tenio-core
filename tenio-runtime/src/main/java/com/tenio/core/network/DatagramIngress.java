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
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.zero.engine.reader.policy.DatagramPacketPolicy;
import com.tenio.core.network.zero.handler.DatagramIoHandler;
import com.tenio.core.transport.api.BoundDatagramListener;
import com.tenio.core.transport.channel.DatagramSender;
import java.net.SocketAddress;
import java.util.Objects;

/**
 * Dispatches complete connectionless datagrams from a provider-owned listener.
 * Datagrams preserve packet boundaries but offer no ordering or delivery
 * guarantee. Unknown associations go through the application access validation
 * event; known associations must match the current authenticated connection
 * and observed remote peer before entering the request queue.
 * Oversized or capacity-rejected packets are accounted for as drops rather
 * than treated as truncated messages.
 *
 * @see Network
 *
 * @since 2.0.0
 */
final class DatagramIngress extends SystemLogger implements BoundDatagramListener.Listener {

  private final ConnectionManager connections;
  private final BinaryPacketDecoder decoder;
  private final DatagramPacketPolicy policy;
  private final NetworkReaderStatistic statistics;
  private final DatagramIoHandler handler;
  private final DatagramAssociationScope scope;

  DatagramIngress(ConnectionManager connections, BinaryPacketDecoder decoder,
      DatagramPacketPolicy policy, NetworkReaderStatistic statistics, DatagramIoHandler handler) {
    this(connections, decoder, policy, statistics, handler, null);
  }

  /**
   * Creates ingress for one bound Datagram listener with exact peer Stream ownership.
   * @param connections physical connection registry
   * @param decoder complete-packet decoder
   * @param policy application datagram packet policy
   * @param statistics shared network counters
   * @param handler framework access validation and packet delivery
   * @param scope matching named Stream scope, or null for historical raw fixtures
   */
  DatagramIngress(ConnectionManager connections, BinaryPacketDecoder decoder,
      DatagramPacketPolicy policy, NetworkReaderStatistic statistics, DatagramIoHandler handler,
      DatagramAssociationScope scope) {
    this.scope = scope;
    this.connections = Objects.requireNonNull(connections);
    this.decoder = Objects.requireNonNull(decoder);
    this.policy = Objects.requireNonNull(policy);
    this.statistics = Objects.requireNonNull(statistics);
    this.handler = Objects.requireNonNull(handler);
  }

  @Override
  public void received(int bytes) {
    statistics.updateReadBytes(bytes);
    statistics.updateReadPackets(1);
  }

  @Override
  public void dropped() {
    statistics.updateReadDroppedPackets(1);
  }

  @Override
  public void packet(DatagramSender channel, SocketAddress remote, byte[] bytes) {
    if (scope != null && !scope.isAvailable()) {
      dropped();
      return;
    }
    var decoded = policy.applyPolicy(decoder.decode(bytes));
    int convey = decoded.getLeft();
    var connection = connections.getConnectionByDatagram(convey);
    if (connection == null) {
      // Only the existing application access-validation event may authenticate a new UDP peer.
      // Only an association request needs a tagged sender. Known packets do not allocate one.
      var sender = scope == null ? channel : scope.sender(channel);
      handler.channelRead(sender, remote, decoded.getRight());
      return;
    }
    // A convey ID alone is not sufficient to change the authenticated UDP endpoint.
    if (!connection.isActivated() || !ConnectionContext.hasManagedStream(connection) || !connection.hasDatagramAssociation()
        || connection.getDatagramConveyId() != convey
        || scope != ConnectionContext.require(connection).namedStreamScope()
        || (scope != null && !scope.isAvailable())
        || !Objects.equals(connection.getDatagramRemoteAddress(), remote)) {
      dropped();
      return;
    }
    ConnectionContext.require(connection).addReadBytes(bytes.length);
    handler.sessionRead(connection, decoded.getRight());
  }

  @Override
  public void failed(Exception failure) {
    if (isErrorEnabled()) {
      // Do not write untrusted packet contents to the log.
      error("Datagram receive or dispatch failed: ", failure.getClass().getSimpleName());
    }
  }
}

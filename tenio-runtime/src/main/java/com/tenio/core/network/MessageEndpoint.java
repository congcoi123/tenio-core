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
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.DatagramAssociationPolicy;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.api.ClientConnection;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import com.tenio.core.network.entity.connection.DatagramConnection;
import com.tenio.core.network.entity.connection.internal.DatagramConnectionContext;

/**
 * Connects provider-owned complete messages to the runtime connection and packet lifecycle.
 * Only the exact physical connection receives its responses; no fallback to another route.
 *
 * @since 2.0.0
 */
final class MessageEndpoint extends SystemLogger implements BoundMessageListener.Listener, OutboundEndpoint {

  private final ConcurrentHashMap<ClientConnection, ReliableConnection> connections = new ConcurrentHashMap<>();
  private final ConnectionManager manager;
  private final MessageIngress ingress;
  private final BinaryPacketEncoder encoder;
  private final NetworkWriterStatistic writerStatistics;
  private final BooleanSupplier admitting;
  private final DatagramAssociationScope scope;

  /**
   * Creates the bridge with a shared topology admission gate.
   * @param manager physical connection registry
   * @param ingress bounded dispatcher
   * @param encoder application encoder
   * @param writerStatistics outbound accounting
   * @param admitting whether the complete topology admits clients
   * @param scope exact named reliable listener ownership
   */
  MessageEndpoint(ConnectionManager manager, MessageIngress ingress,
      BinaryPacketEncoder encoder, NetworkWriterStatistic writerStatistics, BooleanSupplier admitting,
      DatagramAssociationScope scope) {
    this.admitting = admitting;
    this.scope = scope;
    this.manager = manager;
    this.ingress = ingress;
    this.encoder = encoder;
    this.writerStatistics = writerStatistics;
  }

  @Override
  public void received(ClientConnection peer, byte[] message) {
    if (!admitting.getAsBoolean()) {
      peer.closeAsync();
      return;
    }
    if (peer.state() != ClientConnection.State.OPEN || message.length == 0) {
      return;
    }
    ReliableConnection connection = connections.get(peer);
    if (connection == null) {
      connection = manager.createMessageConnection(peer, scope);
      if (connection == null) {
        peer.closeAsync();
        return;
      }
      connections.put(peer, connection);
    }
    ingress.receive(connection, message);
  }

  @Override
  public void closed(ClientConnection peer, boolean orderly, Throwable cause) {
    ReliableConnection connection = connections.remove(peer);
    if (connection == null || !connection.isActivated()) {
      return;
    }
    close(connection, orderly);
  }

  private void close(ReliableConnection connection, boolean orderly) {
    try {
      if (connection.isActivated()) {
        connection.close(orderly ? ConnectionDisconnectMode.CLIENT_REQUEST : ConnectionDisconnectMode.LOST_IN_READ,
            orderly ? PlayerDisconnectMode.CLIENT_REQUEST : PlayerDisconnectMode.CONNECTION_LOST);
      }
    } catch (IOException | RuntimeException failure) {
      if (isErrorEnabled()) {
        error(failure, "Message connection retirement failed: ", connection.getId());
      }
    }
  }

  @Override
  public boolean owns(ReliableConnection connection, DeliveryRoute path) {
    if (path == DeliveryRoute.PREFER_DATAGRAM) {
      return false;
    }
    var peer = manager.getConnectionBinding(connection.getId())
        .flatMap(binding -> binding.clientConnection()).orElse(null);
    return peer != null && connections.get(peer) == connection
        && (path != DeliveryRoute.DATAGRAM_ONLY
            || (peer.state() == ClientConnection.State.OPEN
                && connection.getDatagramConnection().filter(DatagramConnection::isAvailable).isPresent()
                && ConnectionContext.require(connection).namedReliableScope() == scope));
  }

  @Override
  public void dispatch(OutboundDispatch response, List<ReliableConnection> recipients, DeliveryRoute path,
                       boolean markedAsLast, EventManager events) {
    if (path == DeliveryRoute.PREFER_DATAGRAM) {
      return;
    }
    var current = recipients.stream().filter(connection -> owns(connection, path)).toList();
    if (current.isEmpty()) {
      return;
    }
    var kind = path == DeliveryRoute.DATAGRAM_ONLY ? TransportKind.DATAGRAM : TransportKind.MESSAGE;
    var packet = OutboundPackets.create(response, current, kind, markedAsLast);
    if (path == DeliveryRoute.DATAGRAM_ONLY) {
      writeDatagrams(packet);
    } else {
      write(packet);
    }
    current.forEach(connection -> events.emit(ServerEvent.CONNECTION_WRITE_MESSAGE, connection, packet));
  }

  /**
   * Sends unprefixed Datagram packets through the exact authenticated companion of each
   * Message connection. A failed local send never falls back to or closes the reliable route.
   * @param packet resolved Datagram packet and physical recipients
   */
  void writeDatagrams(Packet packet) {
    byte[] encoded = null;
    for (ReliableConnection connection : packet.getRecipients()) {
      if (!connection.isActivated() || !owns(connection, DeliveryRoute.DATAGRAM_ONLY)
          || !connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)) {
        continue;
      }
      var context = ConnectionContext.require(connection);
      try {
        if (encoded == null) {
          var copy = packet.deepCopy();
          copy.hasLengthPrefixed(false);
          encoded = encoder.encode(copy).getData();
        }
        var datagram = connection.getDatagramConnection().orElse(null);
        if (!(datagram instanceof DatagramConnectionContext route)) {
          context.addDroppedPackets(1);
          continue;
        }
        var sender = route.sender();
        var peer = route.getRemoteAddress();
        if (encoded != null && encoded.length > 0 && route.isAvailable()
            && DatagramAssociationScope.matches(scope, sender)
            && DatagramAssociationPolicy.matchesPeer(connection.getRemoteAddress(), peer)
            && connection.isActivated()
            && connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)
            && owns(connection, DeliveryRoute.DATAGRAM_ONLY)
            && sender.send(ByteBuffer.wrap(encoded).asReadOnlyBuffer(), peer) == encoded.length) {
          context.addWrittenBytes(encoded.length);
          writerStatistics.updateWrittenBytes(encoded.length);
          writerStatistics.updateWrittenPackets(1);
          continue;
        }
      } catch (IOException | RuntimeException failure) {
        // A failed Datagram offer never closes the reliable Message connection.
      }
      context.addDroppedPackets(1);
    }
  }

  /**
   * Encodes and sends a complete packet on each current physical message route.
   * Local completion is not an application acknowledgement.
   * @param packet outbound application packet
   */
  void write(Packet packet) {
    byte[] encoded = null;
    int originalSize = packet.getOriginalSize();
    for (ReliableConnection connection : packet.getRecipients()) {
      if (!connection.isActivated()) {
        continue;
      }
      boolean scheduled = false;
      try {
        var peer = manager.getConnectionBinding(connection.getId())
            .flatMap(binding -> binding.clientConnection()).orElse(null);
        if (peer == null || connections.get(peer) != connection || peer.state() != ClientConnection.State.OPEN) {
          continue;
        }
        var channel = peer.transportConnection().messages().orElseThrow();
        if (!channel.isWritable()) {
          ConnectionContext.require(connection).addDroppedPackets(1);
          writerStatistics.updateWrittenDroppedPacketsByFull(1);
          if (isWarnEnabled() && ConnectionContext.require(connection).pollOutboundQueueFullWarning()) {
            warn("[Outbound Queue Full] Rejected message packet; connectionId: ", connection.getId());
          }
          continue;
        }
        if (encoded == null) {
          encoded = encoder.encode(packet.deepCopy()).getData();
        }
        var completion = channel.send(ByteBuffer.wrap(encoded).asReadOnlyBuffer());
        ConnectionContext.require(connection).addWrittenBytes(originalSize);
        writerStatistics.updateWrittenBytes(originalSize);
        writerStatistics.updateWrittenPackets(1);
        if (packet.isMarkedAsLast()) {
          completion.whenComplete((unused, failure) -> close(connection, true));
        }
        scheduled = true;
      } finally {
        if (!scheduled && packet.isMarkedAsLast()) {
          close(connection, true);
        }
      }
    }
  }
}

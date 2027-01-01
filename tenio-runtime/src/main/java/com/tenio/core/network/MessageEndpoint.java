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
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.api.BoundMessageListener;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Connects provider-owned complete messages to the runtime connection and packet lifecycle.
 * Only the exact physical connection receives its responses; no fallback to another route.
 *
 * @since 2.0.0
 */
final class MessageEndpoint extends SystemLogger implements BoundMessageListener.Listener, OutboundEndpoint {

  private final ConcurrentHashMap<ClientConnection, ReliableOutboundRoute> connections;
  private final ConnectionManager manager;
  private final MessageIngress ingress;
  private final BinaryPacketEncoder encoder;
  private final NetworkWriterStatistic writerStatistics;
  private final BooleanSupplier admitting;
  private final DatagramAssociationScope scope;
  private final ExecutorService application;
  private final ReliableOutboundRoute.Counters outboundCounters;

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
    this(manager, ingress, encoder, writerStatistics, admitting, scope,
        Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("tenio-message-application-", 0).factory()));
  }

  /**
   * Creates the endpoint with its owned execution service.
   * @param manager physical connection registry
   * @param ingress bounded dispatcher
   * @param encoder application encoder
   * @param writerStatistics outbound accounting
   * @param admitting topology admission gate
   * @param scope named reliable listener ownership
   * @param application endpoint-owned execution service
   */
  MessageEndpoint(ConnectionManager manager, MessageIngress ingress,
      BinaryPacketEncoder encoder, NetworkWriterStatistic writerStatistics, BooleanSupplier admitting,
      DatagramAssociationScope scope, ExecutorService application) {
    this.connections = new ConcurrentHashMap<>();
    this.application = application;
    this.outboundCounters = new ReliableOutboundRoute.Counters();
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
    var route = connections.get(peer);
    if (route == null) {
      ReliableConnection connection = manager.createMessageConnection(peer, scope);
      if (connection == null) {
        peer.closeAsync();
        return;
      }
      try {
        var channel = peer.transportConnection().messages().orElseThrow();
        route = new ReliableOutboundRoute(connection, scope, application, encoder,
            packet -> writeMessage(channel, connection, packet), () -> {
                close(connection, true);
                return peer.closeAsync();
            }, () -> close(connection, true), () -> close(connection, false),
            writerStatistics, outboundCounters);
        connections.put(peer, route);
      } catch (RuntimeException | Error failure) {
        close(connection, false);
        peer.closeAsync();
        throw failure;
      }
    }
    ingress.receive(route.connection(), message);
  }

  @Override
  public void closed(ClientConnection peer, boolean orderly, Throwable cause) {
    var route = connections.remove(peer);
    if (route == null) {
      return;
    }
    route.finish();
    close(route.connection(), orderly);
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
    var route = peer == null ? null : connections.get(peer);
    return route != null && route.connection() == connection
        && (path != DeliveryRoute.DATAGRAM_ONLY
            || (peer.state() == ClientConnection.State.OPEN
                && connection.getDatagramConnection().filter(DatagramConnection::isAvailable).isPresent()
                && ManagedConnection.require(connection).namedReliableScope() == scope));
  }

  @Override
  public void dispatch(OutboundDispatch response, List<ReliableConnection> recipients, DeliveryRoute path,
                       boolean markedAsLast, EventManager events) {
    if (path == DeliveryRoute.PREFER_DATAGRAM) {
      return;
    }
    var kind = path == DeliveryRoute.DATAGRAM_ONLY ? TransportKind.DATAGRAM : TransportKind.MESSAGE;
    Packet template = null;
    for (ReliableConnection connection : recipients) {
      if (!owns(connection, path)) {
        continue;
      }
      if (template == null) {
        template = OutboundPackets.create(response, null, kind, markedAsLast);
      }
      var packet = template.deepCopy();
      packet.setRecipients(List.of(connection));
      send(connection, packet);
      events.emit(ServerEvent.CONNECTION_WRITE_MESSAGE, connection, packet);
    }
  }

  /**
   * Offers a packet to the exact current physical route.
   * @param connection target physical connection
   * @param packet dedicated outbound packet
   */
  void send(ReliableConnection connection, Packet packet) {
    var peer = manager.getConnectionBinding(connection.getId())
        .flatMap(binding -> binding.clientConnection()).orElse(null);
    var route = peer == null ? null : connections.get(peer);
    if (route != null && route.connection() == connection && peer.state() == ClientConnection.State.OPEN) {
      route.offer(packet);
    }
  }

  private CompletionStage<Void> writeMessage(ReliableMessageChannel channel, ReliableConnection connection,
                                              Packet packet) {
    var copy = packet.deepCopy();
    copy.hasLengthPrefixed(false);
    byte[] encoded = encoder.encode(copy).getData();
    // Exactly one send is in flight for this route. Provider completion controls the next write.
    return channel.send(ByteBuffer.wrap(encoded).asReadOnlyBuffer()).thenRun(() -> {
      ManagedConnection.require(connection).addWrittenBytes(encoded.length);
      writerStatistics.updateWrittenBytes(encoded.length);
      writerStatistics.updateWrittenPackets(1);
    });
  }

  /**
   * Fences and retires outstanding routes and releases the endpoint-owned executor.
   * Called after physical listener closure, including unsuccessful startup.
   */
  void stop() {
    connections.forEach((peer, route) -> {
      route.finish();
      close(route.connection(), false);
    });
    connections.clear();
    application.shutdown();
  }

  /**
   * Observes termination of the endpoint's owned application executor.
   * @param timeout maximum wait
   * @param unit wait unit
   * @return whether the executor terminated
   * @throws InterruptedException if the waiting thread was interrupted
   */
  boolean awaitStopped(long timeout, TimeUnit unit) throws InterruptedException {
    return application.awaitTermination(timeout, unit);
  }
}

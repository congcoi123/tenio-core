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
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.codec.encoder.StreamPacketEncoder;
import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.ingress.implement.StreamIngress;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.lifecycle.StagedTransportRetirement;
import com.tenio.core.transport.staging.StreamPacketEndpoint;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import com.tenio.core.network.entity.connection.DatagramConnection;

/**
 * Provider-managed stream endpoint using the current connection and packet lifecycle.
 * The historical raw fixture is isolated and loopback-only; named listeners use their prepared plans.
 */
public final class StreamEndpoint extends SystemLogger implements OutboundEndpoint {
  private final ConcurrentHashMap<Long, ReliableOutboundRoute> routes;
  private final ExecutorService application;
  private final StagedTransportRetirement retirement;
  private final StreamPacketEndpoint endpoint;
  /**
   * Maximum bytes submitted in one stream write chunk.
   */
  private static final int WRITE_CHUNK_BYTES = 64 * 1024;
  private final NetworkWriterStatistic writeStats;
  private final ReliableOutboundRoute.Counters outboundCounters;
  /**
   * Maximum pending input chunks on a primary stream route.
   */
  private static final int PRIMARY_INPUT_CHUNKS = 256;
  /**
   * Maximum pending input bytes on a primary stream route.
   */
  private static final int PRIMARY_INPUT_BYTES = 1024 * 1024;

  /**
   * Creates one named physical Stream listener without opening its shared topology admission gate.
   * @param settings exact provider configuration and route capacity
   * @param events framework event manager
   * @param connections physical connection manager
   * @param decoder packet decoder
   * @param encoder packet encoder
   * @param readStats network read statistics
   * @param writeStats network write statistics
   * @param admission nonblocking topology readiness predicate
   * @param scope exact named Stream companion identity
   * @since 2.0.0
   */
  StreamEndpoint(ConfiguredStreamListener settings, EventManager events, ConnectionManager connections,
      BinaryPacketDecoder decoder, BinaryPacketEncoder encoder,
      NetworkReaderStatistic readStats, NetworkWriterStatistic writeStats,
      BooleanSupplier admission, DatagramAssociationScope scope, int maximumFrameBytes, OutboundWriteDeadlines deadlines) {
    this(settings.provider(), settings.config(), settings.maxConnections(),
        events, connections, decoder, encoder, readStats, writeStats, admission, scope, maximumFrameBytes, deadlines);
  }

  private StreamEndpoint(DrainableStreamTransportProvider provider, TransportServerConfig config, int maxConnections,
      EventManager events, ConnectionManager connections, BinaryPacketDecoder decoder, BinaryPacketEncoder encoder,
      NetworkReaderStatistic readStats, NetworkWriterStatistic writeStats,
      BooleanSupplier admission, DatagramAssociationScope scope, int maximumFrameBytes, OutboundWriteDeadlines deadlines) {
    this.routes = new ConcurrentHashMap<>();
    this.application = Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("tenio-stream-application-", 0).factory());
    this.retirement = new StagedTransportRetirement(application);
    this.outboundCounters = new ReliableOutboundRoute.Counters();
    this.writeStats = Objects.requireNonNull(writeStats);
    var handler = new StreamIngress(events, maximumFrameBytes);
    handler.setPacketDecoder(Objects.requireNonNull(decoder));
    handler.setNetworkReaderStatistic(readStats);
    var framing = new StreamPacketEncoder(Objects.requireNonNull(encoder));
    StreamPacketEndpoint.ApplicationLifecycleFactory bindingFactory = stream -> {
          if (!admission.getAsBoolean()) {
            throw new IllegalStateException(
                "Named Stream topology is not accepting application connections");
          }
          var remote = stream.remoteAddress().orElseThrow();
          if (!(remote instanceof InetSocketAddress peer)) {
            throw new IllegalStateException("Stream peer has no internet socket address");
          }
          ReliableConnection connection = connections.createNamedStreamConnection(stream, peer, provider.id(), scope);
          if (connection == null) {
            return null;
          }
          final ReliableOutboundRoute route;
          try {
            route = new ReliableOutboundRoute(connection, scope, application, encoder, (packet, allowed) -> {
                  var bytes = framing.apply(packet);
                  int length = bytes.remaining();
                  return writePacket(stream, bytes, allowed).thenRun(() -> {
                      this.writeStats.updateWrittenBytes(length);
                      this.writeStats.updateWrittenPackets(1);
                      ManagedConnection.require(connection).addWrittenBytes(length);
                  });
              }, () -> {
                  closeConnection(connection, true);
                  return stream.closeAsync();
              }, () -> closeConnection(connection, true), stream::closeAsync, this.writeStats, outboundCounters, deadlines);
            routes.put(connection.getId(), route);
          } catch (RuntimeException | Error failure) {
            try {
              closeConnection(connection, false);
            } catch (RuntimeException cleanup) {
              failure.addSuppressed(cleanup);
            }
            throw failure;
          }
          return new StreamPacketEndpoint.ApplicationBinding() {
            @Override
            public void onBytes(byte[] bytes) {
              ManagedConnection.require(connection).addReadBytes(bytes.length);
              readStats.updateReadBytes(bytes.length);
              handler.connectionRead(connection, bytes);
            }

            @Override
            public void onClosed(Throwable cause) {
              handler.discard(connection);
              routes.remove(connection.getId(), route);
              route.finish();
              closeConnection(connection, false);
              // A final reply or replacement can have already won ReliableConnection.close on
              // another thread. EOF is not proof that its Core callbacks have returned.
              ManagedConnection.require(connection).streamCleanup().toCompletableFuture().join();
            }
          };
        };
    endpoint = StreamPacketEndpoint.configured(provider, config, maxConnections,
            PRIMARY_INPUT_CHUNKS, PRIMARY_INPUT_BYTES,
            application, bindingFactory, this::report, admission);
  }

  CompletionStage<Void> start() {
    return endpoint.start();
  }

  /**
   * Reports the listener address after successful startup.
   *
   * @return the exact configured bound address
   */
  public Optional<InetSocketAddress> localAddress() {
    return endpoint.localAddress();
  }

  /**
   * Summarizes use of this Stream endpoint.
   *
   * @return aggregate counters showing whether clients used this staged route
   */
  public StreamPacketEndpoint.RouteSnapshot snapshot() {
    return endpoint.routeSnapshot();
  }

  /**
   * Observes only reliable stream and datagram offers handled by owned routes, not application requests, work
   * expired after admission, or packets offered to connections whose route is gone.
   * Counters are sampled independently of transport traffic and route counters.
   *
   * @return cumulative staged outbound queue admission observations
   */
  public QueueSnapshot queueSnapshot() {
    return new QueueSnapshot(outboundCounters.admitted.sum(), outboundCounters.rejectedCapacity.sum(),
        outboundCounters.rejectedPolicy.sum(), outboundCounters.rejectedOther.sum(), outboundCounters.ignoredClosing.sum());
  }

  /**
   * Aggregate staged queue admission observations; not end-to-end packet loss.
   *
   * @param admitted number of writes accepted by the queue
   * @param rejectedCapacity number of writes rejected at capacity
   * @param rejectedPolicy number of writes rejected by policy
   * @param rejectedOther number of writes rejected for other reasons
   * @param ignoredClosing number of writes ignored during closure
   */
  public record QueueSnapshot(long admitted, long rejectedCapacity, long rejectedPolicy,
                              long rejectedOther, long ignoredClosing) { }

  /**
   * Summarizes local Datagram send attempts.
   *
   * @return aggregate local datagram send attempts, not end-to-end acknowledgements
   */
  public DatagramSnapshot datagramSnapshot() {
    return new DatagramSnapshot(outboundCounters.datagramsSent.sum(), outboundCounters.datagramsDropped.sum());
  }

  /**
   * Completed local sends and locally dropped datagrams for the staged physical routes.
   *
   * @param sent local send attempts counted as successful
   * @param dropped local send attempts that were dropped
   */
  public record DatagramSnapshot(long sent, long dropped) { }

  /**
   * Summarizes endpoint traffic and callback timing.
   *
   * @return staging-only traffic and callback timing, not game-tick measurements
   */
  public StreamPacketEndpoint.TrafficSnapshot trafficSnapshot() {
    return endpoint.trafficSnapshot();
  }

  /**
   * Stops the route; waits for connection cleanup and dedicated application executor termination.
   *
   * @return the real drain and cleanup outcome
   */
  public CompletionStage<Void> stop() {
    return retirement.stop(endpoint::stop);
  }

  boolean isSuccessfullyRetired() {
    return retirement.isSuccessfullyRetired();
  }

  @Override
  public boolean owns(ReliableConnection connection, DeliveryRoute path) {
    return path != DeliveryRoute.PREFER_DATAGRAM && owns(connection)
        && (path != DeliveryRoute.DATAGRAM_ONLY
            || connection.getDatagramConnection().filter(DatagramConnection::isAvailable).isPresent());
  }

  @Override
  public void dispatch(OutboundDispatch response, List<ReliableConnection> recipients, DeliveryRoute path,
                       boolean markedAsLast, EventManager events) {
    var type = path == DeliveryRoute.DATAGRAM_ONLY ? TransportKind.DATAGRAM : TransportKind.STREAM;
    Packet template = null;
    for (ReliableConnection connection : recipients) {
      if (!owns(connection, path)) {
        continue;
      }
      if (template == null) {
        template = OutboundPackets.create(response, null, type, markedAsLast);
      }
      var packet = template.deepCopy();
      send(connection, packet);
      events.emit(ServerEvent.CONNECTION_WRITE_MESSAGE, connection, packet);
    }
  }

  boolean owns(ReliableConnection connection) {
    var route = routes.get(connection.getId());
    return route != null && route.connection() == connection;
  }

  void send(ReliableConnection connection, Packet packet) {
    var route = routes.get(connection.getId());
    if (route != null && route.connection() == connection) {
      route.offer(packet);
    }
  }

  // The legacy encoder may produce frames bigger than a provider's bounded write window.
  // The route dispatcher waits for all chunks before progressing to the next packet.
  static CompletionStage<Void> writePacket(StreamPacketEndpoint.ApplicationConnection connection,
      ByteBuffer bytes) {
    return writePacket(connection, bytes, () -> true);
  }

  private static CompletionStage<Void> writePacket(StreamPacketEndpoint.ApplicationConnection connection,
      ByteBuffer bytes, BooleanSupplier allowed) {
    ByteBuffer remaining = bytes.asReadOnlyBuffer();
    CompletionStage<Void> completion = CompletableFuture.completedFuture(null);
    while (remaining.hasRemaining()) {
      int count = Math.min(WRITE_CHUNK_BYTES, remaining.remaining());
      ByteBuffer chunk = remaining.slice(remaining.position(), count).asReadOnlyBuffer();
      remaining.position(remaining.position() + count);
      completion = completion.thenCompose(ignored -> allowed.getAsBoolean()
          ? connection.write(chunk) : CompletableFuture.failedStage(new WriteAfterCloseException()));
    }
    return completion;
  }

  private static void closeConnection(ReliableConnection connection, boolean requested) {
    try {
      connection.close(requested ? ConnectionDisconnectMode.CLIENT_REQUEST
              : ConnectionDisconnectMode.LOST_IN_READ,
          requested ? PlayerDisconnectMode.CLIENT_REQUEST : PlayerDisconnectMode.CONNECTION_LOST);
    } catch (IOException failure) {
      throw new UncheckedIOException("Staged connection cleanup failed", failure);
    }
  }

  private void report(Throwable failure) {
    if (isWarnEnabled()) {
      Throwable cause = primary(failure);
      if (cause != null) {
        // Do not log request content, endpoints or player identities from arbitrary exceptions.
        warn("Stream route failed: ", cause.getClass().getSimpleName());
      }
    }
  }

  private static Throwable primary(Throwable failure) {
    while (failure instanceof CompletionException && failure.getCause() != null) {
      failure = failure.getCause();
    }
    return failure;
  }
}

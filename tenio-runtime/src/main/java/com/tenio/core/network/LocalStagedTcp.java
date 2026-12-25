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

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.define.TransportType;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.connection.manager.DatagramAssociationPolicy;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.handler.implement.SocketIoHandlerImpl;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.channel.WriteAfterCloseException;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.LocalStagedTcpSettings;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.legacy.protocol.LegacyTcpPacketEncoder;
import com.tenio.core.transport.legacy.protocol.OutboundQueueDispatcher;
import com.tenio.core.transport.lifecycle.StagedTransportRetirement;
import com.tenio.core.transport.staging.StagedTcpPacketEndpoint;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.LongAdder;

/**
 * Provider-managed TCP application route using the existing session and packet lifecycle.
 * The public pilot construction remains loopback-only; the named primary listener is configured separately.
 */
public final class LocalStagedTcp implements OutboundEndpoint {
  private static final System.Logger LOG = System.getLogger(LocalStagedTcp.class.getName());
  private final ConcurrentHashMap<Long, Route> routes = new ConcurrentHashMap<>();
  private final ExecutorService application = Executors.newThreadPerTaskExecutor(
      Thread.ofVirtual().name("tenio-local-staging-", 0).factory());
  private final StagedTransportRetirement retirement = new StagedTransportRetirement(application);
  private final StagedTcpPacketEndpoint endpoint;
  private static final int WRITE_CHUNK_BYTES = 64 * 1024;
  private final NetworkWriterStatistic writeStats;
  private static final int PRIMARY_INPUT_CHUNKS = 256;
  private static final int PRIMARY_INPUT_BYTES = 1024 * 1024;
  private final LongAdder admittedPackets = new LongAdder();
  private final LongAdder rejectedCapacity = new LongAdder();
  private final LongAdder rejectedPolicy = new LongAdder();
  private final LongAdder rejectedOther = new LongAdder();
  private final LongAdder ignoredClosing = new LongAdder();
  private final LongAdder datagramsSent = new LongAdder();
  private final LongAdder datagramsDropped = new LongAdder();

  LocalStagedTcp(LocalStagedTcpSettings settings, EventManager events, ConnectionManager sessions,
      BinaryPacketDecoder decoder, BinaryPacketEncoder encoder,
      NetworkReaderStatistic readStats, NetworkWriterStatistic writeStats) {
    this(TransportProviders.requireDrainableStream(TransportProviders.discover(
        LocalStagedTcp.class.getClassLoader()), "nio-tcp"),
        new TransportServerConfig("127.0.0.1", settings.port(), Map.of()), settings.maxConnections(), true,
        events, sessions, decoder, encoder, readStats, writeStats);
  }

  LocalStagedTcp(ConfiguredStreamListener settings, EventManager events, ConnectionManager sessions,
      BinaryPacketDecoder decoder, BinaryPacketEncoder encoder,
      NetworkReaderStatistic readStats, NetworkWriterStatistic writeStats) {
    this(settings.provider(), settings.config(), settings.maxConnections(), false,
        events, sessions, decoder, encoder, readStats, writeStats);
  }

  private LocalStagedTcp(DrainableStreamTransportProvider provider, TransportServerConfig config, int maxConnections, boolean localOnly,
      EventManager events, ConnectionManager sessions, BinaryPacketDecoder decoder, BinaryPacketEncoder encoder,
      NetworkReaderStatistic readStats, NetworkWriterStatistic writeStats) {
    this.writeStats = Objects.requireNonNull(writeStats);
    var handler = SocketIoHandlerImpl.newInstance(events);
    handler.setPacketDecoder(Objects.requireNonNull(decoder));
    handler.setNetworkReaderStatistic(readStats);
    var framing = new LegacyTcpPacketEncoder(Objects.requireNonNull(encoder));
    StagedTcpPacketEndpoint.ApplicationLifecycleFactory bindingFactory = connection -> {
          var remote = connection.remoteAddress().orElseThrow();
          if (!(remote instanceof InetSocketAddress peer)) {
            throw new IllegalStateException("Staged TCP peer has no internet socket address");
          }
          Connection session = localOnly ? sessions.createStagedTcpConnection(connection, peer)
              : sessions.createConfiguredTcpConnection(connection, peer, provider.id());
          final Route route;
          try {
            route = new Route(session, connection, framing, encoder);
            routes.put(session.getId(), route);
          } catch (RuntimeException | Error failure) {
            try {
              closeSession(session, false);
            } catch (RuntimeException cleanup) {
              failure.addSuppressed(cleanup);
            }
            throw failure;
          }
          return new StagedTcpPacketEndpoint.ApplicationBinding() {
            @Override
            public void onBytes(byte[] bytes) {
              ConnectionContext.require(session).addReadBytes(bytes.length);
              readStats.updateReadBytes(bytes.length);
              handler.sessionRead(session, bytes);
            }

            @Override
            public void onClosed(Throwable cause) {
              routes.remove(session.getId(), route);
              route.finish();
              closeSession(session, false);
              // A final reply or replacement can have already won Connection.close on
              // another thread. EOF is not proof that its Core callbacks have returned.
              ConnectionContext.require(session).stagedTcpCleanup().toCompletableFuture().join();
            }
          };
        };
    endpoint = localOnly ? StagedTcpPacketEndpoint.withApplicationLifecycle(provider, config.port(),
        maxConnections, LocalStagedTcpSettings.MAX_INPUT_CHUNKS, LocalStagedTcpSettings.MAX_INPUT_BYTES,
        application, bindingFactory, LocalStagedTcp::report)
        : StagedTcpPacketEndpoint.configured(provider, config, maxConnections,
            PRIMARY_INPUT_CHUNKS, PRIMARY_INPUT_BYTES,
            application, bindingFactory, LocalStagedTcp::report);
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

  /** @return aggregate counters showing whether clients used this staged route */
  public StagedTcpPacketEndpoint.RouteSnapshot snapshot() {
    return endpoint.routeSnapshot();
  }

  /**
   * Observes only TCP/UDP offers handled by staged routes, not application requests, work
   * expired after admission, or packets offered to sessions whose route is gone.
   * Counters are sampled independently of transport traffic and route counters.
   *
   * @return cumulative staged outbound queue admission observations
   */
  public QueueSnapshot queueSnapshot() {
    return new QueueSnapshot(admittedPackets.sum(), rejectedCapacity.sum(),
        rejectedPolicy.sum(), rejectedOther.sum(), ignoredClosing.sum());
  }

  /** Aggregate staged queue admission observations; not end-to-end packet loss. */
  public record QueueSnapshot(long admitted, long rejectedCapacity, long rejectedPolicy,
                              long rejectedOther, long ignoredClosing) { }

  /** @return aggregate local staged UDP send attempts, not end-to-end acknowledgements */
  public DatagramSnapshot datagramSnapshot() {
    return new DatagramSnapshot(datagramsSent.sum(), datagramsDropped.sum());
  }

  /** Completed local sends and locally dropped datagrams for the staged physical routes. */
  public record DatagramSnapshot(long sent, long dropped) { }

  /** @return staging-only traffic and callback timing, not game-tick measurements */
  public StagedTcpPacketEndpoint.TrafficSnapshot trafficSnapshot() {
    return endpoint.trafficSnapshot();
  }

  /**
   * Stops the route; waits for session cleanup and dedicated application executor termination.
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
  public boolean owns(Connection session, DeliveryRoute path) {
    return path != DeliveryRoute.PREFER_DATAGRAM && owns(session);
  }

  @Override
  public void dispatch(OutboundDispatch response, List<Connection> recipients, DeliveryRoute path,
                       boolean markedAsLast, EventManager events) {
    var type = path == DeliveryRoute.DATAGRAM_ONLY ? TransportType.UDP : TransportType.TCP;
    for (Connection connection : recipients) {
      if (!owns(connection, path)) {
        continue;
      }
      var packet = OutboundPackets.create(response, null, type, markedAsLast);
      send(connection, packet);
      events.emit(ServerEvent.SESSION_WRITE_MESSAGE, connection, packet);
    }
  }

  boolean owns(Connection session) {
    var route = routes.get(session.getId());
    return route != null && route.session == session;
  }

  void send(Connection session, Packet packet) {
    var route = routes.get(session.getId());
    if (route != null && route.session == session) {
      route.offer(packet);
    }
  }

  // The legacy encoder may produce frames bigger than a provider's bounded write window.
  // The route dispatcher waits for all chunks before progressing to the next packet.
  static CompletionStage<Void> writePacket(StagedTcpPacketEndpoint.ApplicationConnection connection,
      ByteBuffer bytes) {
    ByteBuffer remaining = bytes.asReadOnlyBuffer();
    CompletionStage<Void> completion = CompletableFuture.completedFuture(null);
    while (remaining.hasRemaining()) {
      int count = Math.min(WRITE_CHUNK_BYTES, remaining.remaining());
      ByteBuffer chunk = remaining.slice(remaining.position(), count).asReadOnlyBuffer();
      remaining.position(remaining.position() + count);
      completion = completion.thenCompose(ignored -> connection.write(chunk));
    }
    return completion;
  }

  private static void closeSession(Connection session, boolean requested) {
    try {
      session.close(requested ? ConnectionDisconnectMode.CLIENT_REQUEST
              : ConnectionDisconnectMode.LOST_IN_READ,
          requested ? PlayerDisconnectMode.CLIENT_REQUEST : PlayerDisconnectMode.CONNECTION_LOST);
    } catch (IOException failure) {
      throw new UncheckedIOException("Staged session cleanup failed", failure);
    }
  }

  private static void report(Throwable failure) {
    Throwable cause = primary(failure);
    if (cause != null) {
      // Do not log request content, endpoints or player identities from arbitrary exceptions.
      LOG.log(System.Logger.Level.WARNING, "Staged TCP route failed: {0}",
          cause.getClass().getSimpleName());
    }
  }

  static Throwable outboundWarningCause(Throwable failure) {
    Throwable cause = primary(failure);
    return cause instanceof WriteAfterCloseException ? null : cause;
  }

  private static Throwable primary(Throwable failure) {
    while (failure instanceof CompletionException && failure.getCause() != null) {
      failure = failure.getCause();
    }
    return failure;
  }

  /**
   * Owns a staged connection application route, its queue and serialized dispatch and retirement.
   */
  private final class Route {
    private final Connection session;
    private final StagedTcpPacketEndpoint.ApplicationConnection connection;
    private final OutboundQueue queue;
    private final OutboundQueueDispatcher dispatcher;
    private boolean scheduled;
    private boolean closed;
    private boolean finalQueued;

    Route(Connection session, StagedTcpPacketEndpoint.ApplicationConnection connection,
        LegacyTcpPacketEncoder framing, BinaryPacketEncoder encoder) {
      this.session = session;
      this.connection = connection;
      queue = ConnectionContext.require(session).fetchOutboundQueue();
      dispatcher = OutboundQueueDispatcher.withPacketWriterAndFinalPacketClose(queue, packet -> {
        if (packet.isUdp()) {
          sendOneDatagram(packet, encoder);
          return CompletableFuture.completedFuture(null);
        }
        var bytes = framing.apply(packet);
        int length = bytes.remaining();
        return writePacket(connection, bytes).thenRun(() -> {
          writeStats.updateWrittenBytes(length);
          writeStats.updateWrittenPackets(1);
          ConnectionContext.require(session).addWrittenBytes(length);
        });
      }, ignored -> { }, () -> {
        closeSession(session, true);
        return connection.closeAsync();
      });
    }

    private void sendOneDatagram(Packet packet, BinaryPacketEncoder encoder) {
      try {
        var copy = packet.deepCopy();
        copy.hasLengthPrefixed(false);
        var encoded = encoder.encode(copy).getData();
        synchronized (this) {
          if (!closed && session.isActivated() && session.containsUdp()
              && encoded != null && encoded.length > 0
              && sendDatagram(encoded)) {
            datagramsSent.increment();
            writeStats.updateWrittenBytes(encoded.length);
            writeStats.updateWrittenPackets(1);
            ConnectionContext.require(session).addWrittenBytes(encoded.length);
            return;
          }
        }
      } catch (IOException | RuntimeException failure) {
        // A datagram failure must not close or corrupt the reliable TCP stream.
      }
      datagramsDropped.increment();
      ConnectionContext.require(session).addDroppedPackets(1);
    }

    private boolean sendDatagram(byte[] encoded) throws IOException {
      var sender = ConnectionContext.require(session).fetchDatagramChannel();
      var peer = session.getDatagramRemoteAddress();
      return sender != null && sender.isAvailable()
          && DatagramAssociationPolicy.matchesPeer(session.getSocketRemoteAddress(), peer)
          && sender.send(ByteBuffer.wrap(encoded), peer) == encoded.length;
    }

    void offer(Packet packet) {
      boolean schedule = false;
      boolean rejectedFinal = false;
      synchronized (this) {
        if (closed || finalQueued || !session.isActivated()) {
          ignoredClosing.increment();
          return;
        }
        var result = queue.put(packet);
        if (result == OutboundQueue.Admission.ENQUEUED) {
          admittedPackets.increment();
          finalQueued = packet.isMarkedAsLast();
          if (!scheduled) {
            scheduled = true;
            schedule = true;
          }
        } else {
          rejectedFinal = packet.isMarkedAsLast();
          ConnectionContext.require(session).addDroppedPackets(1);
          if (result.isCapacityRejection()) {
            rejectedCapacity.increment();
            writeStats.updateWrittenDroppedPacketsByFull(1);
          } else if (result.isPolicyRejection()) {
            rejectedPolicy.increment();
            writeStats.updateWrittenDroppedPacketsByPolicy(1);
          } else {
            rejectedOther.increment();
          }
        }
      }
      if (rejectedFinal) {
        closeSession(session, true);
      } else if (schedule) {
        submit();
      }
    }

    private void submit() {
      try {
        application.execute(this::drainOne);
      } catch (RuntimeException rejected) {
        fail(rejected);
      }
    }

    private void drainOne() {
      synchronized (this) {
        if (closed || !session.isActivated()) {
          scheduled = false;
          return;
        }
      }
      try {
        dispatcher.dispatchNext().whenComplete((sent, failure) -> {
          if (failure != null) {
            fail(failure);
            return;
          }
          boolean more;
          synchronized (this) {
            more = !closed && session.isActivated() && !queue.isSnapshotEmpty();
            if (!more) {
              scheduled = false;
            }
          }
          if (more) {
            submit();
          }
        });
      } catch (RuntimeException failure) {
        fail(failure);
      }
    }

    private void fail(Throwable failure) {
      finish();
      report(outboundWarningCause(failure));
      connection.closeAsync();
    }

    synchronized void finish() {
      closed = true;
      scheduled = false;
    }
  }
}

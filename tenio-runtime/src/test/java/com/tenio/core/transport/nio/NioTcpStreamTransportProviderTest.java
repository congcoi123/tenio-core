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

package com.tenio.core.transport.nio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.transport.protocol.OrderedReliablePacketWriter;
import com.tenio.core.transport.protocol.ReliablePacketStream;
import com.tenio.core.transport.protocol.SerialPacketIngress;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * Exercises nio tcp stream transport provider behavior through {@code
 * optInProviderAdvertisesOneRealBidirectionalStream}, {@code
 * readsWaitForListenerAndPreserveByteOrderWithReadOnlyViews}, {@code
 * orderedWriterEmitsExactBytesFromTwoAcceptedBuffersAndCloses} and related scenarios.
 */
class NioTcpStreamTransportProviderTest {

  /**
   * Creates a test instance for JUnit.
   */
  NioTcpStreamTransportProviderTest() {
  }
  /**
   * Maximum wait for a fixture operation to complete.
   */
  private static final int TIMEOUT = 4;
  private static final NioTcpStreamTransportProvider PROVIDER = new NioTcpStreamTransportProvider();

  /**
   * Tests opt in provider advertises one real bidirectional stream.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void optInProviderAdvertisesOneRealBidirectionalStream() throws Exception {
    assertEquals("nio-tcp", PROVIDER.id());
    var registry = TransportProviders.discover(getClass().getClassLoader());
    assertInstanceOf(NioTcpStreamTransportProvider.class,
        TransportProviders.requireDrainableStream(registry, PROVIDER.id()));
    try (Fixture fixture = new Fixture()) {
      var caps = fixture.connection.capabilities();
      assertEquals(PROVIDER.capabilities(), caps);
      assertTrue(caps.reliableOrderedStream());
      assertTrue(caps.bidirectionalStreams());
      assertEquals(1, caps.maxBidirectionalStreams());
      assertFalse(caps.multipleStreams());
      assertFalse(caps.unidirectionalStreams());
      assertFalse(caps.unreliableDatagrams());
      assertTrue(fixture.connection.datagrams().isEmpty());
      assertTrue(fixture.connection.messages().isEmpty());
      assertSame(fixture.stream,
          get(fixture.connection.streams().orElseThrow().openBidirectionalStream()));
      assertInstanceOf(UnsupportedOperationException.class,
          failure(fixture.connection.streams().orElseThrow().openUnidirectionalStream()));
    }
  }

  /**
   * Verifies exact native identity and idempotent physical retirement through the real stream provider.
   *
   * @throws Exception if a listener or peer operation fails
   */
  @Test
  void clientFacadeClosesTheActualStreamAndKeepsDistinctIdentifiers() throws Exception {
    try (Fixture first = new Fixture(); Fixture second = new Fixture()) {
      var binding = new ClientConnection(PROVIDER.id(), first.connection);
      assertNotEquals(first.connection.id(), second.connection.id());
      assertEquals(first.peer.getLocalSocketAddress(), binding.remoteAddress().orElseThrow());
      var close = binding.closeAsync();
      get(close);
      assertSame(close, binding.closeAsync());
      assertEquals(ClientConnection.State.CLOSED, binding.state());
      assertTrue(binding.closedAt().isPresent());
      assertEquals(-1, first.peer.getInputStream().read());
    }
  }

  /**
   * Tests reads wait for listener and preserve byte order with read only views.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void readsWaitForListenerAndPreserveByteOrderWithReadOnlyViews() throws Exception {
    try (Fixture fixture = new Fixture()) {
      byte[] original = {1, 2, 3, 4, 5, 6};
      var incoming = fixture.peer.getOutputStream();
      incoming.write(original, 0, 2);
      incoming.flush();
      incoming.write(original, 2, 4);
      incoming.flush();
      var collected = new CompletableFuture<byte[]>();
      var bytes = new ByteArrayOutputStream();
      fixture.stream.setListener(listener(data -> {
        assertTrue(data.isReadOnly());
        byte[] chunk = new byte[data.remaining()];
        data.get(chunk);
        bytes.writeBytes(chunk);
        if (bytes.size() >= original.length) {
          collected.complete(bytes.toByteArray());
        }
      }, cause -> { }));
      assertArrayEquals(original, get(collected));
    }
  }

  /**
   * Tests ordered writer emits exact bytes from two accepted buffers and closes.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void orderedWriterEmitsExactBytesFromTwoAcceptedBuffersAndCloses() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var writer = new OrderedReliablePacketWriter(fixture.stream);
      var first = ByteBuffer.wrap(new byte[] {0, 5, 6, 0});
      first.position(1);
      first.limit(3);
      var write1 = writer.write(first);
      var write2 = writer.write(ByteBuffer.wrap(new byte[] {7, 8, 9}));
      var close = writer.closeAsync();
      assertArrayEquals(new byte[] {5, 6, 7, 8, 9},
          fixture.peer.getInputStream().readNBytes(5));
      assertEquals(-1, fixture.peer.getInputStream().read());
      get(write1);
      get(write2);
      get(close);
      assertEquals(1, first.position());
      assertEquals(3, first.limit());
    }
  }

  /**
   * Tests stopping acceptor does not stop handed off data plane.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void stoppingAcceptorDoesNotStopHandedOffDataPlane() throws Exception {
    try (Fixture fixture = new Fixture()) {
      get(fixture.server.stop());
      get(fixture.stream.write(ByteBuffer.wrap(new byte[] {11})));
      assertEquals(11, fixture.peer.getInputStream().read());
    }
  }

  /**
   * Tests clean peer eof notifies listener and shares connection close outcome.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void cleanPeerEofNotifiesListenerAndSharesConnectionCloseOutcome() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var end = new CompletableFuture<Throwable>();
      fixture.stream.setListener(listener(data -> { }, end::complete));
      fixture.peer.shutdownOutput();
      assertEquals(null, get(end));
      var close = fixture.stream.closeAsync();
      assertSame(close, fixture.connection.closeAsync());
      get(close);
      assertEquals(-1, fixture.peer.getInputStream().read());
      assertInstanceOf(IllegalStateException.class,
          failure(fixture.stream.write(ByteBuffer.wrap(new byte[] {1}))));
    }
  }

  /**
   * Tests slow application does not block socket writes and eof drains accepted input.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void slowApplicationDoesNotBlockSocketWritesAndEofDrainsAcceptedInput() throws Exception {
    try (var application = Executors.newVirtualThreadPerTaskExecutor();
         var fixture = new Fixture()) {
      var entered = new CountDownLatch(1);
      var release = new CountDownLatch(1);
      var observed = new ByteArrayOutputStream();
      var socketEnd = new CompletableFuture<Throwable>();
      var ingress = new SerialPacketIngress(application, chunk -> {
        if (observed.size() == 0) {
          entered.countDown();
          await(release);
        }
        observed.writeBytes(chunk);
      }, 8, 1024);
      var bridge = ReliablePacketStream.attach(fixture.stream, ingress::submit, cause -> {
        ingress.finish(cause);
        socketEnd.complete(cause);
      });
      try {
        fixture.peer.getOutputStream().write(1);
        fixture.peer.getOutputStream().flush();
        assertTrue(entered.await(TIMEOUT, TimeUnit.SECONDS));
        get(bridge.write(ByteBuffer.wrap(new byte[] {9})));
        assertEquals(9, fixture.peer.getInputStream().read());

        fixture.peer.getOutputStream().write(new byte[] {2, 3});
        fixture.peer.getOutputStream().flush();
        fixture.peer.shutdownOutput();
        assertEquals(null, get(socketEnd));
        assertFalse(ingress.termination().toCompletableFuture().isDone());
        release.countDown();
        get(ingress.termination());
        assertArrayEquals(new byte[] {1, 2, 3}, observed.toByteArray());
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests callback can queue an echo without waiting for the io worker.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void callbackCanQueueAnEchoWithoutWaitingForTheIoWorker() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var reply = new CompletableFuture<CompletionStage<Void>>();
      fixture.stream.setListener(listener(data -> reply.complete(fixture.stream.write(data)),
          cause -> { }));
      fixture.peer.getOutputStream().write(91);
      fixture.peer.getOutputStream().flush();
      assertEquals(91, fixture.peer.getInputStream().read());
      get(get(reply));
    }
  }

  /**
   * Tests inbound listener failure terminates transport and is preserved for late listeners.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void inboundListenerFailureTerminatesTransportAndIsPreservedForLateListeners() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var error = new IllegalStateException("synthetic application failure");
      var end = new CompletableFuture<Throwable>();
      fixture.stream.setListener(listener(data -> {
        throw error;
      }, end::complete));
      fixture.peer.getOutputStream().write(1);
      fixture.peer.getOutputStream().flush();
      assertSame(error, get(end));
      assertSame(error, failure(fixture.connection.closeAsync()));
      var late = new CompletableFuture<Throwable>();
      fixture.stream.setListener(listener(data -> { }, late::complete));
      assertSame(error, get(late));
      assertEquals(-1, fixture.peer.getInputStream().read());
    }
  }

  /**
   * Tests outbound admission bounds bytes and releases capacity after write.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void outboundAdmissionBoundsBytesAndReleasesCapacityAfterWrite() throws Exception {
    try (Fixture fixture = new Fixture()) {
      CountDownLatch inside = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      fixture.stream.setListener(listener(data -> {
        inside.countDown();
        await(release);
      }, cause -> { }));
      fixture.peer.getOutputStream().write(1);
      fixture.peer.getOutputStream().flush();
      try {
        assertTrue(inside.await(TIMEOUT, TimeUnit.SECONDS));
        byte[] full = new byte[256 * 1024];
        full[0] = 77;
        var queued = fixture.stream.write(ByteBuffer.wrap(full));
        assertInstanceOf(IOException.class,
            failure(fixture.stream.write(ByteBuffer.wrap(new byte[] {5}))));
        release.countDown();
        assertArrayEquals(full, fixture.peer.getInputStream().readNBytes(full.length));
        get(queued);
        get(fixture.stream.write(ByteBuffer.wrap(new byte[] {5})));
        assertEquals(5, fixture.peer.getInputStream().read());
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests outbound admission bounds count and queued bytes are copied.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void outboundAdmissionBoundsCountAndQueuedBytesAreCopied() throws Exception {
    try (Fixture fixture = new Fixture()) {
      CountDownLatch inside = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      fixture.stream.setListener(listener(data -> {
        inside.countDown();
        await(release);
      }, cause -> { }));
      fixture.peer.getOutputStream().write(1);
      fixture.peer.getOutputStream().flush();
      try {
        assertTrue(inside.await(TIMEOUT, TimeUnit.SECONDS));
        List<CompletionStage<Void>> accepted = new ArrayList<>();
        byte[] expected = new byte[128];
        for (int i = 0; i < expected.length; i++) {
          expected[i] = (byte) i;
          byte[] caller = {expected[i]};
          accepted.add(fixture.stream.write(ByteBuffer.wrap(caller)));
          caller[0] = 0;
        }
        assertInstanceOf(IOException.class,
            failure(fixture.stream.write(ByteBuffer.wrap(new byte[] {1}))));
        assertTrue(accepted.getFirst().toCompletableFuture().cancel(false));
        release.countDown();
        assertArrayEquals(expected, fixture.peer.getInputStream().readNBytes(expected.length));
        for (var stage : accepted) {
          get(stage);
        }
      } finally {
        release.countDown();
      }
    }
  }

  /**
   * Tests empty write does not consume queue capacity and second active listener is rejected.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void emptyWriteDoesNotConsumeQueueCapacityAndSecondActiveListenerIsRejected() throws Exception {
    try (Fixture fixture = new Fixture()) {
      var current = listener(data -> { }, cause -> { });
      fixture.stream.setListener(current);
      assertThrows(IllegalStateException.class,
          () -> fixture.stream.setListener(listener(data -> { }, cause -> { })));
      get(fixture.stream.write(ByteBuffer.allocate(0)));
      get(fixture.stream.write(ByteBuffer.wrap(new byte[] {61})));
      assertEquals(61, fixture.peer.getInputStream().read());
    }
  }

  /**
   * Tests failed handoff aborts the stream connection even without A read listener.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void failedHandoffAbortsTheStreamConnectionEvenWithoutAReadListener() throws Exception {
    var server = PROVIDER.createServer(new TransportServerConfig("127.0.0.1", 0, Map.of()));
    var arrived = new CompletableFuture<TransportConnection>();
    var error = new IllegalStateException("synthetic handoff failure");
    server.setListener(new TransportListener() {
      @Override public void onConnection(TransportConnection candidate) {
        arrived.complete(candidate);
        throw error;
      }
      @Override public void onFailure(Throwable failure) { }
    });
    get(server.start());
    try (var peer = new Socket()) {
      peer.connect(server.localAddress().orElseThrow(), TIMEOUT * 1000);
      peer.setSoTimeout(TIMEOUT * 1000);
      assertEquals(-1, peer.getInputStream().read());
      assertSame(error, failure(get(arrived).closeAsync()));
      assertSame(error, failure(server.stop()));
    } finally {
      server.stop();
    }
  }

  /**
   * Tests packet bridge composes with the real tcp provider without inventing frame boundaries.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void packetBridgeComposesWithTheRealTcpProviderWithoutInventingFrameBoundaries()
      throws Exception {
    try (Fixture fixture = new Fixture()) {
      // The decoder below is a fixture for two-byte records, not TenIO packet framing.
      var accumulated = new ByteArrayOutputStream();
      var framed = new CompletableFuture<List<Integer>>();
      var eof = new CompletableFuture<Throwable>();
      var bridge = ReliablePacketStream.attach(fixture.stream, bytes -> {
        accumulated.writeBytes(bytes);
        if (accumulated.size() >= 4) {
          byte[] records = accumulated.toByteArray();
          framed.complete(List.of((records[0] << 8) | records[1],
              (records[2] << 8) | records[3]));
        }
      }, eof::complete);

      var peerWrites = fixture.peer.getOutputStream();
      peerWrites.write(0);
      peerWrites.flush();
      peerWrites.write(new byte[] {5, 0, 7});
      peerWrites.flush();
      assertEquals(List.of(5, 7), get(framed));

      var first = bridge.write(ByteBuffer.wrap(new byte[] {0, 9}));
      var second = bridge.write(ByteBuffer.wrap(new byte[] {0, 11}));
      var close = bridge.closeAsync();
      assertArrayEquals(new byte[] {0, 9, 0, 11}, fixture.peer.getInputStream().readNBytes(4));
      assertEquals(-1, fixture.peer.getInputStream().read());
      get(first);
      get(second);
      get(close);
      assertEquals(null, get(eof));
    }
  }

  /**
   * Tests expired close drain settles pending writes even when worker was busy.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void expiredCloseDrainSettlesPendingWritesEvenWhenWorkerWasBusy() throws Exception {
    try (var listener = ServerSocketChannel.open();
         var scheduler = Executors.newSingleThreadScheduledExecutor()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      try (var peer = SocketChannel.open(listener.getLocalAddress());
           var accepted = listener.accept()) {
        var reactor = new NioTcpStreamReactor(failure -> { });
        var connection = new NioTcpStreamConnection(accepted, reactor,
            TimeUnit.MILLISECONDS.toNanos(100));
        reactor.retire();
        var stream = get(connection.streams().orElseThrow().openBidirectionalStream());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        stream.setListener(listener(data -> {
          entered.countDown();
          await(release);
        }, cause -> { }));
        try {
          peer.write(ByteBuffer.wrap(new byte[] {1}));
          assertTrue(entered.await(TIMEOUT, TimeUnit.SECONDS));
          var write = stream.write(ByteBuffer.wrap(new byte[] {2}));
          var close = stream.closeAsync();
          scheduler.schedule(release::countDown, 250, TimeUnit.MILLISECONDS);
          var timeout = failure(close);
          assertInstanceOf(IOException.class, timeout);
          assertTrue(timeout.getMessage().contains("drain"));
          assertSame(timeout, failure(write));
          assertFalse(accepted.isOpen());
        } finally {
          release.countDown();
          get(connection.closeAsync().handle((value, error) -> null));
        }
      }
    }
  }

  /**
   * Demonstrates that a blocked callback cannot stall another stream on the same
   * selector, that an idle write wakes the owner, and that stopping the listener
   * leaves handed-off sockets alive until their own retirement.
   *
   * @throws Exception if a connection, callback or shutdown fails
   */
  @Test
  void sharedReactorIsolatesBlockedPeerAndRetiresAfterLastConnection() throws Exception {
    var before = Thread.getAllStackTraces().keySet();
    var server = PROVIDER.createServer(new TransportServerConfig("127.0.0.1", 0, Map.of()));
    var accepted = new LinkedBlockingQueue<TransportConnection>();
    var connections = new ArrayList<TransportConnection>();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    server.setListener(new TransportListener() {
      @Override public void onConnection(TransportConnection candidate) {
        accepted.add(candidate);
      }
      @Override public void onFailure(Throwable failure) { }
    });
    try (var first = new Socket(); var healthy = new Socket()) {
      get(server.start());
      first.connect(server.localAddress().orElseThrow(), TIMEOUT * 1000);
      healthy.connect(server.localAddress().orElseThrow(), TIMEOUT * 1000);
      first.setSoTimeout(TIMEOUT * 1000);
      healthy.setSoTimeout(TIMEOUT * 1000);
      var blocked = accepted.poll(TIMEOUT, TimeUnit.SECONDS);
      assertNotNull(blocked);
      connections.add(blocked);
      var active = accepted.poll(TIMEOUT, TimeUnit.SECONDS);
      assertNotNull(active);
      connections.add(active);
      var reactors = Thread.getAllStackTraces().keySet().stream()
          .filter(thread -> !before.contains(thread))
          .filter(thread -> thread.getName().equals("tenio-nio-tcp-reactor"))
          .toList();
      assertEquals(1, reactors.size());
      var blockedStream = get(blocked.streams().orElseThrow().openBidirectionalStream());
      var activeStream = get(active.streams().orElseThrow().openBidirectionalStream());
      blockedStream.setListener(listener(bytes -> {
        entered.countDown();
        await(release);
      }, cause -> { }));
      var activeRead = new CompletableFuture<Integer>();
      activeStream.setListener(listener(bytes -> activeRead.complete((int) bytes.get()), cause -> { }));
      first.getOutputStream().write(1);
      assertTrue(entered.await(TIMEOUT, TimeUnit.SECONDS));
      var delayed = blockedStream.write(ByteBuffer.wrap(new byte[] {3}));
      get(activeStream.write(ByteBuffer.wrap(new byte[] {7})));
      assertEquals(7, healthy.getInputStream().read());
      healthy.getOutputStream().write(9);
      assertEquals(9, get(activeRead));
      assertFalse(delayed.toCompletableFuture().isDone());
      get(server.stop());
      assertTrue(reactors.getFirst().isAlive());
      release.countDown();
      assertEquals(3, first.getInputStream().read());
      get(delayed);
      get(blocked.closeAsync());
      get(active.closeAsync());
      reactors.getFirst().join(TIMEOUT * 1000L);
      assertFalse(reactors.getFirst().isAlive());
    } finally {
      release.countDown();
      for (var connection : connections) {
        get(connection.closeAsync().handle((done, error) -> null));
      }
      get(server.stop().handle((done, error) -> null));
    }
  }

  private static StreamListener listener(Consumer<ByteBuffer> bytes, Consumer<Throwable> end) {
    return new StreamListener() {
      @Override public void onData(ByteBuffer data) { bytes.accept(data); }
      @Override public void onClosed(Throwable cause) { end.accept(cause); }
    };
  }

  private static <T> T get(CompletionStage<T> operation) throws Exception {
    return operation.toCompletableFuture().get(TIMEOUT, TimeUnit.SECONDS);
  }

  private static Throwable failure(CompletionStage<?> operation) throws Exception {
    Throwable error = get(operation.handle((value, cause) -> cause));
    assertNotNull(error);
    return error instanceof CompletionException wrapped ? wrapped.getCause() : error;
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(TIMEOUT, TimeUnit.SECONDS));
    } catch (InterruptedException error) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(error);
    }
  }

  /**
   * Test fixture used by {@code NioTcpStreamTransportProviderTest}, with {@code close} operations.
   */
  private static final class Fixture implements AutoCloseable {
    private final NioTcpTransportServer server;
    private final Socket peer;
    private final TransportConnection connection;
    private final ReliableStream stream;

    Fixture() throws Exception {
      this.peer = new Socket();
      server = PROVIDER.createServer(new TransportServerConfig("127.0.0.1", 0, Map.of()));
      var accepted = new LinkedBlockingQueue<TransportConnection>();
      server.setListener(new TransportListener() {
        @Override public void onConnection(TransportConnection candidate) {
          accepted.add(candidate);
        }
        @Override public void onFailure(Throwable failure) { }
      });
      TransportConnection acquired = null;
      try {
        get(server.start());
        peer.connect(server.localAddress().orElseThrow(), TIMEOUT * 1000);
        peer.setSoTimeout(TIMEOUT * 1000);
        acquired = accepted.poll(TIMEOUT, TimeUnit.SECONDS);
        assertNotNull(acquired);
        connection = acquired;
        stream = get(connection.streams().orElseThrow().openBidirectionalStream());
      } catch (Exception | AssertionError failure) {
        try {
          get(server.stop());
          if (acquired == null) {
            acquired = accepted.poll();
          }
          if (acquired != null) {
            acquired.closeAsync();
          }
        } catch (Exception cleanup) {
          failure.addSuppressed(cleanup);
        }
        try {
          peer.close();
        } catch (IOException cleanup) {
          failure.addSuppressed(cleanup);
        }
        throw failure;
      }
    }

    @Override
    public void close() {
      try {
        get(connection.closeAsync().handle((value, error) -> null));
      } catch (Exception failure) {
        throw new IllegalStateException(failure);
      } finally {
        try {
          get(server.stop().handle((value, error) -> null));
          peer.close();
        } catch (Exception failure) {
          throw new IllegalStateException(failure);
        }
      }
    }
  }

  /** Direct provider construction enforces the same upper socket hint bounds as the named schema. */
  @Test
  void directSocketHintsRespectProviderSchema() throws Exception {
    for (String key : List.of("acceptor-buffer-size", "reader-buffer-size", "writer-buffer-size")) {
      for (String invalid : List.of("0", "-1", "1048577", Integer.toString(Integer.MAX_VALUE))) {
        var config = new TransportServerConfig("127.0.0.1", 0, Map.of(key, invalid));
        assertThrows(IllegalArgumentException.class, () -> PROVIDER.createServer(config));
      }
      for (String valid : List.of("1", "1048576")) {
        var config = new TransportServerConfig("127.0.0.1", 0, Map.of(key, valid));
        var server = PROVIDER.createServer(config);
        get(server.stop());
      }
    }
  }

  /** A failed callback launch cannot lose the just-written completion or resend its bytes. */
  @Test
  void callbackLaunchFailureSettlesWrittenAndPendingStages() throws Exception {
    try (var listener = ServerSocketChannel.open()) {
      listener.bind(new InetSocketAddress("127.0.0.1", 0));
      try (var peer = SocketChannel.open(listener.getLocalAddress());
           var accepted = listener.accept();
           var healthyPeer = SocketChannel.open(listener.getLocalAddress());
           var healthyAccepted = listener.accept()) {
        var reactor = new NioTcpStreamReactor(failure -> { });
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var launchFailure = new IllegalStateException("fixture callback launch failure");
        var connection = new NioTcpStreamConnection(accepted, reactor, TimeUnit.SECONDS.toNanos(1), task -> {
          entered.countDown();
          try {
            assertTrue(release.await(TIMEOUT, TimeUnit.SECONDS));
          } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
          }
          throw launchFailure;
        });
        var healthy = new NioTcpStreamConnection(healthyAccepted, reactor);
        reactor.retire();
        var stream = get(connection.streams().orElseThrow().openBidirectionalStream());
        var healthyStream = get(healthy.streams().orElseThrow().openBidirectionalStream());
        var written = stream.write(ByteBuffer.wrap(new byte[] {1}));
        CompletionStage<Void> pending;
        try {
          assertTrue(entered.await(TIMEOUT, TimeUnit.SECONDS));
          pending = stream.write(ByteBuffer.wrap(new byte[] {2}));
        } finally {
          release.countDown();
        }
        assertSame(launchFailure, failure(written));
        assertSame(launchFailure, failure(pending));
        assertSame(launchFailure, failure(connection.closeAsync()));
        get(healthyStream.write(ByteBuffer.wrap(new byte[] {3})));
        peer.socket().setSoTimeout((int) TimeUnit.SECONDS.toMillis(TIMEOUT));
        healthyPeer.socket().setSoTimeout((int) TimeUnit.SECONDS.toMillis(TIMEOUT));
        assertEquals(1, peer.socket().getInputStream().read());
        assertEquals(-1, peer.socket().getInputStream().read());
        assertEquals(3, healthyPeer.socket().getInputStream().read());
        get(healthy.closeAsync());
      }
    }
  }
}

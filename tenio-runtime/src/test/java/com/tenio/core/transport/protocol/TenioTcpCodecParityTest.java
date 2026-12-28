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

package com.tenio.core.transport.protocol;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.tenio.common.data.DataCollection;
import com.tenio.common.data.DataUtility;
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroMap;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.codec.CodecUtility;
import com.tenio.core.network.codec.compression.BinaryPacketCompressor;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoderImpl;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoderImpl;
import com.tenio.core.network.codec.encoder.StreamPacketEncoder;
import com.tenio.core.network.codec.packet.PacketReadState;
import com.tenio.core.network.entity.connection.implement.ConnectionImpl;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.ingress.frame.BinaryPacketFramer;
import com.tenio.core.network.ingress.implement.StreamIngress;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportListener;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.channel.StreamId;
import com.tenio.core.transport.channel.StreamListener;
import com.tenio.core.transport.configuration.TransportServerConfig;
import com.tenio.core.network.entity.outbound.internal.OutboundQueueDispatcher;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Exercises the existing TenIO framing and serialization without changing the live route. */
class TenioTcpCodecParityTest {

  /**
   * Creates a test instance for JUnit.
   */
  TenioTcpCodecParityTest() {
  }
  /**
   * Maximum fixture operation wait in seconds.
   */
  private static final int TIMEOUT_SECONDS = 5;

  /**
   * Tests split length and body then coalesced next frame matches direct framer.
   *
   * @param payloadLength fixture payload length
   */
  @ParameterizedTest
  @ValueSource(ints = {16, 40_000, 70_000})
  void splitLengthAndBodyThenCoalescedNextFrameMatchesDirectFramer(int payloadLength) {
    byte[] payload = new byte[payloadLength];
    new Random(31).nextBytes(payload);
    byte[] first = encode(DataUtility.newZeroMap().putString("name", "first")
        .putByteArray("payload", payload));
    byte[] following = encode(DataUtility.newMsgMap().putString("name", "second"));
    byte[] wire = join(first, following);
    boolean big = payloadLength > BinaryPacketEncoder.MAX_BYTES_FOR_NORMAL_SIZE;
    assertEquals(big, CodecUtility.decodeFirstHeaderByte(first[0]).isBigSized());

    var baseline = new ArrayList<DataCollection>();
    var directConnection = new FramingConnection();
    frameDecoder(baseline::add).framing(directConnection, wire);

    var observed = new ArrayList<DataCollection>();
    var candidateConnection = new FramingConnection();
    var parser = frameDecoder(observed::add);
    var chunkSource = new ChunkSource();
    ReliablePacketStream.attach(chunkSource, bytes -> parser.framing(candidateConnection, bytes),
        ignored -> { });

    int headerLength = 1 + (big ? Integer.BYTES : Short.BYTES);
    for (int i = 0; i < headerLength; i++) {
      chunkSource.deliver(wire, i, 1);
      assertTrue(observed.isEmpty(), "length header alone is not a packet");
    }
    int bodyCut = first.length - 2;
    chunkSource.deliver(wire, headerLength, bodyCut - headerLength);
    assertTrue(observed.isEmpty(), "partial body must not be delivered");
    chunkSource.deliver(wire, bodyCut, wire.length - bodyCut);

    assertEquals(2, baseline.size());
    assertEquals(2, observed.size());
    for (var result : List.of(baseline, observed)) {
      var decoded = (ZeroMap) result.getFirst();
      assertEquals("first", decoded.getString("name"));
      assertArrayEquals(payload, decoded.getByteArray("payload"));
      assertEquals("second", ((MsgPackMap) result.get(1)).getString("name"));
    }
    assertEquals(PacketReadState.WAIT_NEW_PACKET, ConnectionContext.require(directConnection).getPacketReadState());
    assertEquals(PacketReadState.WAIT_NEW_PACKET, ConnectionContext.require(candidateConnection).getPacketReadState());
  }

  /**
   * Tests length boundary keeps exact prefix and payload.
   *
   * @param encodedLength fixture encoded length
   */
  @ParameterizedTest
  @ValueSource(ints = {65_535, 65_536})
  void lengthBoundaryKeepsExactPrefixAndPayload(int encodedLength) {
    var data = DataUtility.newZeroMap().putByteArray("payload", new byte[0]);
    int overhead = data.toBinaries().length;
    byte[] payload = new byte[encodedLength - overhead];
    new Random(12).nextBytes(payload);
    data.putByteArray("payload", payload);
    byte[] body = data.toBinaries();
    assertEquals(encodedLength, body.length);

    byte[] packet = encode(data);
    byte[] expectedPrefix = encodedLength == 65_535
        ? new byte[] {(byte) 0x80, (byte) 0xff, (byte) 0xff}
        : new byte[] {(byte) 0xc0, 0, 1, 0, 0};
    assertArrayEquals(join(expectedPrefix, body), packet);

    var output = new ArrayList<DataCollection>();
    var admittedConnection = new FramingConnection();
    var parser = frameDecoder(output::add);
    var chunks = new ChunkSource();
    ReliablePacketStream.attach(chunks, bytes -> parser.framing(admittedConnection, bytes), ignored -> { });
    int split = expectedPrefix.length - 1;
    chunks.deliver(packet, 0, split);
    assertTrue(output.isEmpty());
    chunks.deliver(packet, split, packet.length - split);
    assertEquals(1, output.size());
    assertArrayEquals(payload, ((ZeroMap) output.getFirst()).getByteArray("payload"));
  }

  /**
   * Tests compressed and plain frames keep their own state across interleaved connections.
   */
  @Test
  void compressedAndPlainFramesKeepTheirOwnStateAcrossInterleavedConnections() {
    var compressor = new TestGzipCompressor();
    var encoder = new BinaryPacketEncoderImpl();
    encoder.setCompressor(compressor);
    encoder.setCompressionThresholdBytes(512);
    String expected = "shrine-".repeat(256);
    var large = DataUtility.newZeroMap().putString("name", expected);
    byte[] compressed = encode(large, encoder);
    byte[] plain = encode(DataUtility.newMsgMap().putString("name", "plain"), encoder);
    assertTrue(CodecUtility.decodeFirstHeaderByte(compressed[0]).isCompressed());
    assertFalse(CodecUtility.decodeFirstHeaderByte(plain[0]).isCompressed());

    var decoder = new BinaryPacketDecoderImpl();
    decoder.setCompressor(compressor);
    var framer = new BinaryPacketFramer();
    framer.setBinaryPacketDecoder(decoder);
    var connectionA = new FramingConnection();
    var connectionB = new FramingConnection();
    var outputA = new ArrayList<DataCollection>();
    var outputB = new ArrayList<DataCollection>();
    framer.setPacketFramingResult((admittedConnection, frame) -> {
      if (admittedConnection == connectionA) {
        outputA.add(frame);
      } else if (admittedConnection == connectionB) {
        outputB.add(frame);
      }
    });
    var routeA = new ChunkSource();
    var routeB = new ChunkSource();
    ReliablePacketStream.attach(routeA, bytes -> framer.framing(connectionA, bytes), ignored -> { });
    ReliablePacketStream.attach(routeB, bytes -> framer.framing(connectionB, bytes), ignored -> { });

    routeA.deliver(compressed, 0, 2);
    routeB.deliver(plain, 0, 4);
    assertTrue(outputA.isEmpty());
    assertTrue(outputB.isEmpty());

    routeB.deliver(plain, 4, plain.length - 4);
    assertTrue(outputA.isEmpty());
    assertEquals(1, outputB.size());
    assertEquals("plain", ((MsgPackMap) outputB.getFirst()).getString("name"));

    byte[] remainderAndNext = join(Arrays.copyOfRange(compressed, 2, compressed.length),
        plain);
    routeA.deliver(remainderAndNext, 0, remainderAndNext.length);
    assertEquals(2, outputA.size());
    assertEquals(expected, ((ZeroMap) outputA.getFirst()).getString("name"));
    assertEquals("plain", ((MsgPackMap) outputA.get(1)).getString("name"));
    assertEquals(1, outputB.size());
    assertEquals(PacketReadState.WAIT_NEW_PACKET, ConnectionContext.require(connectionA).getPacketReadState());
    assertEquals(PacketReadState.WAIT_NEW_PACKET, ConnectionContext.require(connectionB).getPacketReadState());
  }

  /**
   * Tests opt in tcp delivers real codec messages and flushes exact final bytes before eof.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void streamDeliversRealCodecMessagesAndFlushesExactFinalBytesBeforeEof() throws Exception {
    byte[] first = encode(DataUtility.newZeroMap().putString("name", "oak"));
    byte[] following = encode(DataUtility.newMsgMap().putString("name", "pine"));
    byte[] wire = join(first, following);
    withLoopbackStream((peer, stream) -> {
      var inbox = new LinkedBlockingQueue<DataCollection>();
      var terminated = new CompletableFuture<Throwable>();
      var admittedConnection = new FramingConnection();
      var parser = frameDecoder(inbox::add);
      var bridge = ReliablePacketStream.attach(stream, bytes -> parser.framing(admittedConnection, bytes),
          terminated::complete);
      peer.getOutputStream().write(wire);
      peer.getOutputStream().flush();
      assertEquals("oak", ((ZeroMap) take(inbox)).getString("name"));
      assertEquals("pine", ((MsgPackMap) take(inbox)).getString("name"));

      var sent1 = bridge.write(ByteBuffer.wrap(first));
      var sent2 = bridge.write(ByteBuffer.wrap(following));
      var drained = bridge.closeAsync();
      assertArrayEquals(wire, peer.getInputStream().readNBytes(wire.length));
      assertEquals(-1, peer.getInputStream().read(), "EOF must follow the final frame");
      get(sent1);
      get(sent2);
      get(drained);
      assertNull(get(terminated));
      assertTrue(inbox.isEmpty(), "exactly two decoded frames must be delivered");
    });
  }

  /**
   * Tests stream handler routes messages and real outbound queue writes in order.
   *
   * @param associated fixture associated
   * @throws Exception if the fixture operation fails
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void streamHandlerRoutesMessagesAndRealOutboundQueueWritesInOrder(boolean associated)
      throws Exception {
    var events = routingEvents();
    var admittedConnection = new RoutingConnection(associated);
    var loginRequests = new LinkedBlockingQueue<DataCollection>();
    doAnswer(call -> {
      loginRequests.add(call.getArgument(2));
      return null;
    }).when(events).emit(eq(ServerEvent.CONNECTION_REQUESTED), same(admittedConnection),
        any(DataCollection.class));

    var stats = NetworkReaderStatistic.newInstance();
    var handler = new StreamIngress(events);
    handler.setPacketDecoder(new BinaryPacketDecoderImpl());
    handler.setNetworkReaderStatistic(stats);

    var input = DataUtility.newZeroMap().putString("name", "request");
    var response1 = DataUtility.newZeroMap().putString("name", "first response");
    var response2 = DataUtility.newMsgMap().putString("name", "last response");
    var firstPacket = packet(response1);
    var finalPacket = packet(response2);
    finalPacket.setMarkedAsLast(true);
    byte[] expected = join(encode(response1), encode(response2));

    var queue = OutboundQueueImpl.newInstance();
    queue.configureMaxSize(4);
    queue.configureOutboundQueuePolicy((ignored, packet, capacityExceeded) -> Decision.ACCEPT);
    assertEquals(OutboundQueue.Admission.ENQUEUED, queue.put(firstPacket));
    assertEquals(OutboundQueue.Admission.ENQUEUED, queue.put(finalPacket));
    assertEquals(OutboundQueue.Admission.ENQUEUED,
        queue.put(packet(DataUtility.newZeroMap().putString("name", "must not be sent"))));

    withLoopbackStream((peer, stream) -> {
      try (var application = Executors.newVirtualThreadPerTaskExecutor()) {
        var ingress = new SerialPacketIngress(application,
            bytes -> handler.connectionRead(admittedConnection, bytes), 16, 64 * 1024);
        ingress.termination().whenComplete((ignored, failure) -> {
          if (failure != null) {
            stream.closeAsync();
          }
        });
        var bridge = ReliablePacketStream.attach(stream, ingress::submit, ingress::finish);
        var dispatcher = OutboundQueueDispatcher.withFinalPacketClose(queue, bridge,
            new StreamPacketEncoder(new BinaryPacketEncoderImpl()), ingress::finish,
            bridge::closeAsync);
        peer.getOutputStream().write(encode(input));
        peer.getOutputStream().flush();
        var request = (ZeroMap) take(associated ? admittedConnection.inbound : loginRequests);
        assertEquals("request", request.getString("name"));

        assertTrue(get(dispatcher.dispatchNext()));
        var last = dispatcher.dispatchNext();
        assertArrayEquals(expected, peer.getInputStream().readNBytes(expected.length));
        assertEquals(-1, peer.getInputStream().read(), "the final marker must drain then close");
        assertTrue(get(last));
        assertFalse(get(dispatcher.dispatchNext()), "no packet may follow the final marker");
        assertNull(get(ingress.termination()));
      }
    });

    assertEquals(1L, stats.getReadPackets());
    assertTrue(associated ? loginRequests.isEmpty() : admittedConnection.inbound.isEmpty(),
        "the message must not reach both routes");
    if (associated) {
      verify(events, never()).emit(eq(ServerEvent.CONNECTION_REQUESTED), same(admittedConnection),
          any(DataCollection.class));
    }
    assertArrayEquals(response1.toBinaries(), firstPacket.getData());
    assertArrayEquals(response2.toBinaries(), finalPacket.getData());
    assertTrue(queue.isSnapshotEmpty());
  }

  /**
   * Tests coalesced early message cannot compete with first login before association.
   */
  @Test
  void coalescedEarlyMessageCannotCompeteWithFirstLoginBeforeAssociation() {
    var events = routingEvents();
    var admittedConnection = new RoutingConnection(false);
    var loginRequests = new LinkedBlockingQueue<DataCollection>();
    doAnswer(call -> {
      loginRequests.add(call.getArgument(2));
      return null;
    }).when(events).emit(eq(ServerEvent.CONNECTION_REQUESTED), same(admittedConnection),
        any(DataCollection.class));

    var stats = NetworkReaderStatistic.newInstance();
    var handler = new StreamIngress(events);
    handler.setPacketDecoder(new BinaryPacketDecoderImpl());
    handler.setNetworkReaderStatistic(stats);

    // Keep association at NONE until the asynchronous admission consumer runs.
    var first = DataUtility.newZeroMap().putString("name", "login");
    var early = DataUtility.newZeroMap().putString("name", "premature snapshot");
    handler.connectionRead(admittedConnection, join(encode(first), encode(early)));

    assertEquals(2L, stats.getReadPackets());
    assertEquals(1, loginRequests.size(), "only the first decoded login may be dispatched");
    assertEquals("login", ((ZeroMap) loginRequests.remove()).getString("name"));
    assertTrue(admittedConnection.inbound.isEmpty(), "an unauthenticated command must not enter the queue");
  }

  /**
   * Test loopback exercise used by {@code TenioTcpCodecParityTest}, with {@code run} operations.
   */
  @FunctionalInterface
  private interface LoopbackExercise {
    void run(Socket peer, ReliableStream stream) throws Exception;
  }

  private static void withLoopbackStream(LoopbackExercise exercise) throws Exception {
    var accepted = new CompletableFuture<TransportConnection>();
    var server = new NioTcpStreamTransportProvider()
        .createServer(new TransportServerConfig("127.0.0.1", 0, Map.of()));
    server.setListener(new TransportListener() {
      @Override public void onConnection(TransportConnection next) {
        if (!accepted.complete(next)) {
          next.closeAsync();
        }
      }

      @Override public void onFailure(Throwable failure) {
        accepted.completeExceptionally(failure);
      }
    });
    try (var peer = new Socket()) {
      get(server.start());
      peer.connect(server.localAddress().orElseThrow(), TIMEOUT_SECONDS * 1000);
      peer.setSoTimeout(TIMEOUT_SECONDS * 1000);
      var connection = get(accepted);
      var stream = get(connection.streams().orElseThrow().openBidirectionalStream());
      exercise.run(peer, stream);
    } finally {
      try {
        get(server.stop());
      } finally {
        if (accepted.isDone() && !accepted.isCompletedExceptionally()) {
          get(accepted.join().closeAsync());
        }
      }
    }
  }

  private static DataCollection take(LinkedBlockingQueue<DataCollection> queue)
      throws InterruptedException {
    DataCollection next = queue.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    assertNotNull(next, "timed out waiting for a real decoded packet");
    return next;
  }

  private static <T> T get(CompletionStage<T> operation) throws Exception {
    return operation.toCompletableFuture().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
  }

  private static byte[] encode(DataCollection data) {
    return encode(data, new BinaryPacketEncoderImpl());
  }

  private static byte[] encode(DataCollection data, BinaryPacketEncoder encoder) {
    var packet = packet(data);
    packet.hasLengthPrefixed(true);
    return encoder.encode(packet).getData();
  }

  private static Packet packet(DataCollection data) {
    var packet = PacketImpl.newInstance();
    packet.setDataType(data.getType());
    packet.setData(data.toBinaries());
    return packet;
  }

  private static byte[] join(byte[] first, byte[] second) {
    return ByteBuffer.allocate(first.length + second.length).put(first).put(second).array();
  }

  private static BinaryPacketFramer frameDecoder(Consumer<DataCollection> packets) {
    var framer = new BinaryPacketFramer();
    framer.setBinaryPacketDecoder(new BinaryPacketDecoderImpl());
    framer.setPacketFramingResult((admittedConnection, packet) -> packets.accept(packet));
    return framer;
  }

  /**
   * Fixture framing admittedConnection type used by {@code TenioTcpCodecParityTest}.
   */
  private static final class FramingConnection extends ConnectionImpl {
    FramingConnection() {
      createPacketSocketHandler();
    }
  }

  private static EventManager routingEvents() {
    var events = mock(EventManager.class);
    doAnswer(call -> {
      RoutingConnection admittedConnection = call.getArgument(1);
      admittedConnection.inbound.add(call.getArgument(2));
      return true;
    }).when(events).emit(eq(ServerEvent.CONNECTION_READ_MESSAGE), any(RoutingConnection.class),
        any(DataCollection.class));
    return events;
  }

  /**
   * Test routing admittedConnection used by {@code TenioTcpCodecParityTest}, with {@code isAssociatedToPlayer}, {@code
   * observed request delivery} operations.
   */
  private static final class RoutingConnection extends ConnectionImpl {
    private final AssociatedState state;
    private final LinkedBlockingQueue<DataCollection> inbound = new LinkedBlockingQueue<>();

    RoutingConnection(boolean associated) {
      state = associated ? AssociatedState.DONE : AssociatedState.NONE;
      createPacketSocketHandler();
    }

    @Override public boolean isAssociatedToPlayer(AssociatedState expected) {
      return state == expected;
    }


  }

  // A test-selected compressor exercises the existing extension point, not a production default.
  /**
   * Test test gzip compressor used by {@code TenioTcpCodecParityTest}, with {@code compress}, {@code uncompress}
   * operations.
   */
  private static final class TestGzipCompressor implements BinaryPacketCompressor {
    @Override
    public byte[] compress(byte[] bytes) {
      var buffer = new ByteArrayOutputStream();
      try (var gzip = new GZIPOutputStream(buffer)) {
        gzip.write(bytes);
      } catch (IOException failure) {
        throw new UncheckedIOException(failure);
      }
      return buffer.toByteArray();
    }

    @Override
    public byte[] uncompress(byte[] bytes) {
      try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
        return gzip.readAllBytes();
      } catch (IOException failure) {
        throw new UncheckedIOException(failure);
      }
    }
  }

  /**
   * Test chunk source used by {@code TenioTcpCodecParityTest}, with {@code id}, {@code setListener}, {@code write}
   * operations.
   */
  private static final class ChunkSource implements ReliableStream {
    private StreamListener listener;

    @Override public StreamId id() { return new StreamId(1); }
    @Override public void setListener(StreamListener listener) { this.listener = listener; }

    @Override
    public CompletionStage<Void> write(ByteBuffer data) {
      return CompletableFuture.failedStage(new UnsupportedOperationException("inbound only"));
    }

    @Override
    public CompletionStage<Void> closeAsync() {
      return CompletableFuture.completedStage(null);
    }

    void deliver(byte[] data, int offset, int length) {
      listener.onData(ByteBuffer.wrap(data, offset, length).asReadOnlyBuffer());
    }
  }
}

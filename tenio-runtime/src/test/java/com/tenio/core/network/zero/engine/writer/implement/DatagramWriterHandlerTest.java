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

package com.tenio.core.network.zero.engine.writer.implement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataUtility;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoderImpl;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoderImpl;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.OutboundQueueImpl;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy.Decision;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.zero.engine.manager.ConnectionTicketsQueueManager;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.nio.NioDatagramSender;
import com.tenio.core.transport.nio.NioTcpStreamTransportProvider;
import com.tenio.core.transport.staging.LocalStagingPilot;
import com.tenio.core.transport.staging.StagedPlayerEndpoint;
import com.tenio.core.transport.staging.StreamPacketEndpoint;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;
import java.util.Arrays;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises datagram writer handler behavior through {@code
 * legacyWriterSendsRealLoopbackDatagramsBeforeDuringAndAfterTcpPilot}, {@code sendAndReadDatagram}, {@code
 * testNewInstanceNotNull} and related scenarios.
 */
@DisplayName("Unit Test Cases For DatagramWriterHandler")
class DatagramWriterHandlerTest {

    /**
     * Creates a test instance for JUnit.
     */
    DatagramWriterHandlerTest() {
    }

  private DatagramWriterHandler handler;
  private NetworkWriterStatistic writerStatistic;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    handler = DatagramWriterHandler.newInstance();
    writerStatistic = mock(NetworkWriterStatistic.class);
    handler.setNetworkWriterStatistic(writerStatistic);
    handler.setConnectionTicketsQueueManager(mock(ConnectionTicketsQueueManager.class));
    handler.allocateBuffer(512);
  }

  /**
   * Tests legacy writer sends real loopback datagrams before during and after tcp pilot.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void legacyWriterSendsRealLoopbackDatagramsBeforeDuringAndAfterTcpPilot() throws Exception {
    var loopback = new InetSocketAddress("127.0.0.1", 0);
    try (var source = DatagramChannel.open();
         var receiver = new DatagramSocket(loopback);
         var application = Executors.newSingleThreadExecutor()) {
      source.bind(loopback);
      source.configureBlocking(false);
      receiver.setSoTimeout(5000);
      Connection admittedConnection = mock(ConnectionContext.class);
      when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(new NioDatagramSender(source));
      when(admittedConnection.getDatagramRemoteAddress()).thenReturn(receiver.getLocalSocketAddress());
      handler.setPacketEncoder(new BinaryPacketEncoderImpl());
      var stats = NetworkWriterStatistic.newInstance();
      handler.setNetworkWriterStatistic(stats);
      var plan = new LocalStagingPilot.Plan(new StagedPlayerEndpoint.Settings(
          true, 0, 1, 16, 64 * 1024), StreamPacketEndpoint.DrainPolicy.defaults());
      var pilot = new LocalStagingPilot(new NioTcpStreamTransportProvider(), plan, application,
          (connection, player) -> bytes -> { }, ignored -> { });

      try {
        sendAndReadDatagram(admittedConnection, source, receiver, "before");
        pilot.start().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(LocalStagingPilot.State.READY, pilot.snapshot().state());
        sendAndReadDatagram(admittedConnection, source, receiver, "during");
      } finally {
        pilot.stop().toCompletableFuture().get(5, TimeUnit.SECONDS);
      }
      sendAndReadDatagram(admittedConnection, source, receiver, "after");
      assertEquals(3L, stats.getWrittenPackets());
    }
  }

  private void sendAndReadDatagram(Connection admittedConnection, DatagramChannel source,
      DatagramSocket receiver, String payload) throws Exception {
    var data = DataUtility.newZeroMap().putString("name", payload);
    var packet = PacketImpl.newInstance();
    packet.setDataType(data.getType());
    packet.setData(data.toBinaries());
    packet.hasLengthPrefixed(false);
    var queue = OutboundQueueImpl.newInstance();
    queue.configureMaxSize(4);
    queue.configureOutboundQueuePolicy((ignored, queued, full) ->
        Decision.ACCEPT);
    assertEquals(OutboundQueue.Admission.ENQUEUED, queue.put(packet));
    handler.send(queue, admittedConnection, packet);
    var received = new DatagramPacket(new byte[512], 512);
    receiver.receive(received);
    assertEquals(source.getLocalAddress(), received.getSocketAddress());
    byte[] wire = Arrays.copyOf(received.getData(), received.getLength());
    var decoded = new BinaryPacketDecoderImpl().decode(wire);
    assertEquals(data.getType(), decoded.getType());
    assertArrayEquals(data.toBinaries(), decoded.toBinaries());
    assertTrue(queue.isSnapshotEmpty());
  }

  /**
   * Tests newInstance creates a non-null DatagramWriterHandler.
   */
  @Test
  @DisplayName("newInstance creates a non-null DatagramWriterHandler")
  void testNewInstanceNotNull() {
    assertNotNull(handler);
  }

  /**
   * Tests newInstance returns an AbstractWriterHandler.
   */
  @Test
  @DisplayName("newInstance returns an AbstractWriterHandler")
  void testNewInstanceIsAbstractWriterHandler() {
    assertInstanceOf(AbstractWriterHandler.class, handler);
  }

  /**
   * Tests send with null datagram channel returns early without throwing.
   */
  @Test
  @DisplayName("send with null datagram channel returns early without throwing")
  void testSendWithNullDatagramChannelReturnsEarly() {
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(null);

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    // Queue must not be modified when channel is absent
    verify(outboundQueue, never()).take();
  }

  /**
   * Tests send with null remote address returns early without throwing.
   */
  @Test
  @DisplayName("send with null remote address returns early without throwing")
  void testSendWithNullRemoteAddressReturnsEarly() {
    var datagramChannel = mock(DatagramSender.class);
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(datagramChannel);
    when(admittedConnection.getDatagramRemoteAddress()).thenReturn(null);

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    verify(outboundQueue, never()).take();
  }

  /**
   * Tests send with empty packet data removes packet from queue.
   */
  @Test
  @DisplayName("send with empty packet data removes packet from queue")
  void testSendWithEmptyDataRemovesPacketFromQueue() {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    InetSocketAddress remoteAddress = new InetSocketAddress("127.0.0.1", 8080);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(datagramChannel);
    when(admittedConnection.getDatagramRemoteAddress()).thenReturn(remoteAddress);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.getData()).thenReturn(new byte[0]);

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    verify(outboundQueue).take();
  }

  /**
   * Tests send successfully writes data, updates statistics and removes packet from queue.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send successfully writes data, updates statistics and removes packet from queue")
  void testSendSuccessfullyWritesData() throws Exception {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    InetSocketAddress remoteAddress = new InetSocketAddress("127.0.0.1", 8080);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(datagramChannel);
    when(admittedConnection.getDatagramRemoteAddress()).thenReturn(remoteAddress);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(datagramChannel.send(any(), any())).thenReturn(3);
    when(admittedConnection.isActivated()).thenReturn(false);
    when(outboundQueue.isSnapshotEmpty()).thenReturn(true);

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    verify(outboundQueue).take();
    verify(writerStatistic).updateWrittenBytes(3);
    verify(writerStatistic).updateWrittenPackets(1);
  }

  /**
   * Tests send with large data allocates bigger buffer and writes.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with large data allocates bigger buffer and writes")
  void testSendWithLargeDataAllocatesBiggerBuffer() throws Exception {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    InetSocketAddress remoteAddress = new InetSocketAddress("127.0.0.1", 8080);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    handler.allocateBuffer(2);
    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(datagramChannel);
    when(admittedConnection.getDatagramRemoteAddress()).thenReturn(remoteAddress);
    when(encoder.encode(packet)).thenReturn(packet);
    byte[] largeData = new byte[]{1, 2, 3, 4, 5};
    when(packet.getData()).thenReturn(largeData);
    when(datagramChannel.send(any(), any())).thenReturn(5);
    when(admittedConnection.isActivated()).thenReturn(false);

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    verify(outboundQueue).take();
  }

  /**
   * Tests send re-queues admittedConnection when activated and outbound queue is not empty.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send re-queues admittedConnection when activated and outbound queue is not empty")
  void testSendReQueuesConnectionWhenActivatedAndQueueNotEmpty() throws Exception {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    InetSocketAddress remoteAddress = new InetSocketAddress("127.0.0.1", 8080);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);
    ConnectionTicketsQueueManager queueManager = mock(ConnectionTicketsQueueManager.class);
    BlockingQueue<Connection> ticketsQueue = new LinkedBlockingQueue<>();

    handler.setPacketEncoder(encoder);
    handler.setConnectionTicketsQueueManager(queueManager);
    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(datagramChannel);
    when(admittedConnection.getDatagramRemoteAddress()).thenReturn(remoteAddress);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    when(datagramChannel.send(any(), any())).thenReturn(3);
    when(admittedConnection.isActivated()).thenReturn(true);
    when(admittedConnection.getId()).thenReturn(42L);
    when(outboundQueue.isSnapshotEmpty()).thenReturn(false);
    when(queueManager.getQueueByElementId(42L)).thenReturn(ticketsQueue);

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    verify(outboundQueue).take();
    assertNotNull(ticketsQueue.peek());
  }

  /**
   * Tests send with IOException from datagramChannel.send does not propagate and skips take.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  @DisplayName("send with IOException from datagramChannel.send does not propagate and skips take")
  void testSendWithIOExceptionFromChannelDoesNotPropagate() throws Exception {
    DatagramSender datagramChannel = mock(DatagramSender.class);
    InetSocketAddress remoteAddress = new InetSocketAddress("127.0.0.1", 8080);
    BinaryPacketEncoder encoder = mock(BinaryPacketEncoder.class);
    Connection admittedConnection = mock(ConnectionContext.class);
    OutboundQueue outboundQueue = mock(OutboundQueue.class);
    Packet packet = mock(Packet.class);

    handler.setPacketEncoder(encoder);
    when(ConnectionContext.require(admittedConnection).fetchDatagramChannel()).thenReturn(datagramChannel);
    when(admittedConnection.getDatagramRemoteAddress()).thenReturn(remoteAddress);
    when(encoder.encode(packet)).thenReturn(packet);
    when(packet.getData()).thenReturn(new byte[]{1, 2, 3});
    doThrow(new IOException("send failed")).when(datagramChannel).send(any(), any());

    assertDoesNotThrow(() -> handler.send(outboundQueue, admittedConnection, packet));
    verify(outboundQueue, never()).take();
  }
}

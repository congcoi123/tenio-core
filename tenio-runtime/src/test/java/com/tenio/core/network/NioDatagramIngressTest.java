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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.implement.ManagedConnection;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.ingress.DatagramIoHandler;
import com.tenio.core.transport.nio.LocalDatagramDelivery;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.Map;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.TimeUnit;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy.DecodedDatagram;
import org.junit.jupiter.api.Test;
import com.tenio.core.network.entity.connection.DatagramConnection;
import java.util.Optional;

/**
 * Verifies bounded NIO receive dispatch reaches the runtime decoder only for complete datagrams.
 *
 * @since 2.0.0
 */
class NioDatagramIngressTest {

    /**
     * Retry pause milliseconds for this fixture.
     */
    private static final int RETRY_PAUSE_MILLISECONDS = 5;

  /**
   * Creates a test instance for JUnit.
   */
  NioDatagramIngressTest() {
  }

  /**
   * Tests oversized datagram is dropped before decode and next packet is delivered.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void oversizedDatagramIsDroppedBeforeDecodeAndNextPacketIsDelivered() throws Exception {
    var io = mock(DatagramIoHandler.class);
    var policy = mock(DatagramPacketPolicy.class);
    var connections = mock(ConnectionManager.class);
    var decoder = mock(BinaryPacketDecoder.class);
    var statistics = new NetworkReaderStatistic();
    var data = mock(DataCollection.class);
    when(decoder.decodeWithSize(any(byte[].class))).thenReturn(new BinaryPacketDecoder.DecodedPacket(data, 0));
    when(policy.applyPolicy(data)).thenReturn(new DecodedDatagram(null, data));
    int port;
    try (var reserve = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
      port = reserve.getLocalPort();
    }
    var scope = new DatagramAssociationScope("game", port);
    scope.activate();
    var ingress = new DatagramIngress(connections, decoder, policy, statistics, io, scope);
    var endpoint = new InetSocketAddress("127.0.0.1", port);
    var provider = TransportProviders.discoverDatagrams(getClass().getClassLoader()).get("nio-udp");
    var config = new TransportServerConfig("127.0.0.1", port,
        Map.of("reader-workers", "1", "cache-size", "1", "max-payload-bytes", "65507"));
    try (var server = provider.bind(config, 8, ingress);
         var sender = DatagramChannel.open()) {
      server.activate();
      assertThrows(IllegalStateException.class, server::activate);
      sender.send(ByteBuffer.wrap(new byte[16]), endpoint);
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (statistics.getReadDroppedPackets() == 0 && System.nanoTime() - deadline < 0) {
        Thread.sleep(RETRY_PAUSE_MILLISECONDS);
      }
      assertEquals(1L, statistics.getReadDroppedPackets());
      verify(decoder, never()).decodeWithSize(any(byte[].class));
      sender.send(ByteBuffer.wrap(new byte[] {1, 2, 3}), endpoint);
      verify(io, timeout(3000)).channelRead(any(), any(), eq(data));
      assertEquals(1L, statistics.getReadDroppedPackets());
    }
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      assertEquals(endpoint, rebound.getLocalAddress());
    }
  }

  /**
   * A known routing ID and remote address do not authorize a different named listener incarnation.
   * The same listener may deliver through several real provider return routes.
   * Only the accepted peer forwards the decoder's logical byte charge.
   */
  @Test
  void scopedDatagramIngressRejectsWrongListenerAndRetiredScope() {
    var io = mock(DatagramIoHandler.class);
    var policy = mock(DatagramPacketPolicy.class);
    var manager = mock(ConnectionManager.class);
    var decoder = mock(BinaryPacketDecoder.class);
    var statistics = new NetworkReaderStatistic();
    var packet = mock(DataCollection.class);
    var connection = mock(ManagedConnection.class);
    var sender = mock(DatagramSender.class);
    var remote = new InetSocketAddress("127.0.0.1", 19005);
    var correct = new DatagramAssociationScope("game", 19002);
    var stale = new DatagramAssociationScope("game", 19002);
    correct.activate();
    stale.activate();
    when(sender.isAvailable()).thenReturn(true);
    when(policy.applyPolicy(packet)).thenReturn(new DecodedDatagram(17, packet));
    when(manager.getConnectionByDatagram(17)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    when(connection.hasManagedStream()).thenReturn(true);
    when(connection.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    var datagram = mock(DatagramConnection.class);
    when(datagram.isActivated()).thenReturn(true);
    when(datagram.getRoutingId()).thenReturn(17);
    when(datagram.getRemoteAddress()).thenReturn(remote);
    when(connection.getDatagramConnection()).thenReturn(Optional.of(datagram));
    when(connection.namedReliableScope()).thenReturn(correct);

    var wrong = new DatagramIngress(manager, decoder, policy, statistics, io, stale);
    var ingress = new DatagramIngress(manager, decoder, policy, statistics, io, correct);
    byte[] bytes = {1, 2, 3};
    int logicalCharge = 127;
    when(decoder.decodeWithSize(any(byte[].class)))
        .thenReturn(new BinaryPacketDecoder.DecodedPacket(packet, logicalCharge));
    wrong.packet(sender, remote, bytes);
    verifyNoInteractions(io);
    assertEquals(1L, statistics.getReadDroppedPackets());
    assertFalse(DatagramAssociationScope.matches(correct, stale.sender(sender)));
    assertTrue(DatagramAssociationScope.matches(correct, correct.sender(sender)));

    ingress.packet(sender, remote, bytes);
    verify(io).connectionRead(connection, packet, logicalCharge);
    correct.deactivate();
    ingress.packet(sender, remote, bytes);
    verify(io, times(1)).connectionRead(connection, packet, logicalCharge);
    verifyNoMoreInteractions(io);
    verify(decoder, times(2)).decodeWithSize(any(byte[].class));
    assertEquals(2L, statistics.getReadDroppedPackets());
    assertTrue(correct.availablePort().isEmpty());
    assertFalse(correct.sender(sender).isAvailable());
    assertThrows(IllegalStateException.class, correct::activate);
  }

}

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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.common.data.DataCollection;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.zero.engine.reader.policy.DatagramPacketPolicy;
import com.tenio.core.network.zero.handler.DatagramIoHandler;
import com.tenio.core.transport.nio.LocalDatagramDelivery;
import com.tenio.core.transport.api.DatagramListenerProviders;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.Map;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.TimeUnit;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.Test;

/**
 * Verifies bounded NIO receive dispatch reaches the runtime decoder only for complete datagrams.
 *
 * @since 2.0.0
 */
class NioDatagramIngressTest {
  @Test
  void oversizedDatagramIsDroppedBeforeDecodeAndNextPacketIsDelivered() throws Exception {
    var io = mock(DatagramIoHandler.class);
    var policy = mock(DatagramPacketPolicy.class);
    var sessions = mock(ConnectionManager.class);
    var decoder = mock(BinaryPacketDecoder.class);
    var statistics = NetworkReaderStatistic.newInstance();
    var data = mock(DataCollection.class);
    when(decoder.decode(any(byte[].class))).thenReturn(data);
    when(policy.applyPolicy(data)).thenReturn(Pair.of(-1, data));
    var ingress = new DatagramIngress(sessions, decoder, policy, statistics, io);
    int port;
    try (var reserve = new DatagramSocket(0, InetAddress.getByName("127.0.0.1"))) {
      port = reserve.getLocalPort();
    }
    var endpoint = new InetSocketAddress("127.0.0.1", port);
    var provider = DatagramListenerProviders.discover(getClass().getClassLoader()).get("nio-udp");
    var config = new TransportServerConfig("127.0.0.1", port,
        Map.of("reader-workers", "1", "cache-size", "1"));
    try (var server = provider.bind(config, 8, ingress);
         var sender = DatagramChannel.open()) {
      server.activate();
      assertThrows(IllegalStateException.class, server::activate);
      sender.send(ByteBuffer.wrap(new byte[16]), endpoint);
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
      while (statistics.getReadDroppedPackets() == 0 && System.nanoTime() - deadline < 0) {
        Thread.sleep(5);
      }
      assertEquals(1L, statistics.getReadDroppedPackets());
      verify(decoder, never()).decode(any(byte[].class));
      sender.send(ByteBuffer.wrap(new byte[] {1, 2, 3}), endpoint);
      verify(io, timeout(3000)).channelRead(any(), any(), eq(data));
      assertEquals(1L, statistics.getReadDroppedPackets());
    }
    try (var rebound = LocalDatagramDelivery.bindExclusive(port)) {
      assertEquals(endpoint, rebound.getLocalAddress());
    }
  }
}

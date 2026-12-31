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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.connection.internal.DatagramAssociationScope;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.binding.ConnectionBinding;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import com.tenio.core.network.entity.connection.internal.DatagramConnectionContext;

/**
 * Exercises provider-neutral message admission, rejection, outbound ownership, and close ordering.
 *
 * @since 2.0.0
 */
class MessageEndpointTest {

    /**
     * Creates a test instance for JUnit.
     */
    MessageEndpointTest() {
    }

  /**
   * A physical facade is admitted once and its peer-close event retires the same connection.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void samePeerUsesOneConnection() throws Exception {
    var scope = new DatagramAssociationScope("web", 0);
    var manager = mock(ConnectionManager.class);
    var ingress = mock(MessageIngress.class);
    var peer = mock(ClientConnection.class);
    var connection = mock(ConnectionContext.class);
    when(peer.state()).thenReturn(ClientConnection.State.OPEN);
    when(manager.createMessageConnection(peer, scope)).thenReturn(connection);
    when(connection.isActivated()).thenReturn(true);
    var endpoint = new MessageEndpoint(manager, ingress,
        mock(BinaryPacketEncoder.class), mock(NetworkWriterStatistic.class), () -> true, scope);

    byte[] bytes = {1, 2};
    endpoint.received(peer, bytes);
    endpoint.received(peer, bytes);
    endpoint.closed(peer, true, null);

    verify(manager).createMessageConnection(peer, scope);
    verify(ingress, times(2)).receive(connection, bytes);
    verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
  }

  /** A previously reported address-filter rejection closes the exact peer without dispatch. */
  @Test
  void rejectedPeerDoesNotDispatch() {
    var scope = new DatagramAssociationScope("web", 0);
    var manager = mock(ConnectionManager.class);
    var ingress = mock(MessageIngress.class);
    var peer = mock(ClientConnection.class);
    when(peer.state()).thenReturn(ClientConnection.State.OPEN);
    when(manager.createMessageConnection(peer, scope)).thenReturn(null);
    var endpoint = new MessageEndpoint(manager, ingress, mock(BinaryPacketEncoder.class),
        mock(NetworkWriterStatistic.class), () -> true, scope);

    endpoint.received(peer, new byte[] {1});

    verify(peer).closeAsync();
    verify(ingress, never()).receive(any(), any());
  }

  /**
   * A final response waits for its own physical message write, not a later connection owner.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void finalMessageWaitsForLocalCompletion() throws Exception {
    var scope = new DatagramAssociationScope("web", 0);
    var manager = mock(ConnectionManager.class);
    var ingress = mock(MessageIngress.class);
    var encoder = mock(BinaryPacketEncoder.class);
    var statistics = mock(NetworkWriterStatistic.class);
    var connection = mock(ConnectionContext.class);
    var peer = mock(ClientConnection.class);
    var transport = mock(TransportConnection.class);
    var channel = mock(ReliableMessageChannel.class);
    var packet = mock(Packet.class);
    var copy = mock(Packet.class);
    var write = new CompletableFuture<Void>();
    var binding = new ConnectionBinding();
    binding.bind(peer);
    when(connection.isActivated()).thenReturn(true);
    when(peer.state()).thenReturn(ClientConnection.State.OPEN);
    when(peer.transportConnection()).thenReturn(transport);
    when(transport.messages()).thenReturn(Optional.of(channel));
    when(channel.isWritable()).thenReturn(true);
    when(manager.createMessageConnection(peer, scope)).thenReturn(connection);
    when(connection.getId()).thenReturn(1L);
    when(manager.getConnectionBinding(1L)).thenReturn(Optional.of(binding));
    when(packet.getRecipients()).thenReturn(List.of(connection));
    when(packet.getOriginalSize()).thenReturn(2);
    when(packet.isMarkedAsLast()).thenReturn(true);
    when(packet.deepCopy()).thenReturn(copy);
    when(encoder.encode(copy)).thenReturn(copy);
    byte[] bytes = {1, 2};
    when(copy.getData()).thenReturn(bytes);
    when(channel.send(ByteBuffer.wrap(bytes).asReadOnlyBuffer())).thenReturn(write);
    var endpoint = new MessageEndpoint(manager, ingress, encoder, statistics, () -> true, scope);
    endpoint.received(peer, bytes);
    endpoint.write(packet);

    verify(channel).send(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
    verify(connection, never()).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    write.complete(null);
    verify(connection).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
    verify(statistics).updateWrittenPackets(1);
  }

  /**
   * An authenticated Message owner sends via its exact Datagram peer and never retries a failed
   * send over the reliable Message route. Retiring the scope also prevents subsequent offers.
   * @throws Exception if mock Datagram delivery fails
   */
  @Test
  void datagramWritesUseExactMessageOwnerAndDropFailures() throws Exception {
    var scope = new DatagramAssociationScope("web", 20004);
    scope.activate();
    var manager = mock(ConnectionManager.class);
    var encoder = mock(BinaryPacketEncoder.class);
    var statistics = mock(NetworkWriterStatistic.class);
    var physical = mock(ConnectionContext.class);
    var peer = mock(ClientConnection.class);
    var sender = mock(DatagramSender.class);
    var packet = mock(Packet.class);
    var copy = mock(Packet.class);
    var remote = new InetSocketAddress("127.0.0.1", 20005);
    var binding = new ConnectionBinding();
    binding.bind(peer);
    when(peer.state()).thenReturn(ClientConnection.State.OPEN);
    when(manager.createMessageConnection(peer, scope)).thenReturn(physical);
    when(manager.getConnectionBinding(1L)).thenReturn(Optional.of(binding));
    when(physical.getId()).thenReturn(1L);
    when(physical.isActivated()).thenReturn(true);
    when(physical.isAssociatedToPlayer(ReliableConnection.AssociatedState.DONE)).thenReturn(true);
    var datagram = mock(DatagramConnectionContext.class);
    when(datagram.isAvailable()).thenReturn(true);
    when(physical.getDatagramConnection()).thenReturn(Optional.of(datagram));
    when(physical.namedReliableScope()).thenReturn(scope);
    when(physical.getRemoteAddress()).thenReturn(remote);
    when(datagram.getRemoteAddress()).thenReturn(remote);
    when(sender.isAvailable()).thenReturn(true);
    var scoped = scope.sender(sender);
    when(datagram.sender()).thenReturn(scoped);
    when(packet.getRecipients()).thenReturn(List.of(physical));
    when(packet.deepCopy()).thenReturn(copy);
    when(encoder.encode(copy)).thenReturn(copy);
    when(copy.getData()).thenReturn(new byte[]{1, 2});
    when(sender.send(any(ByteBuffer.class), eq(remote))).thenReturn(2, 0);
    var endpoint = new MessageEndpoint(manager, mock(MessageIngress.class),
        encoder, statistics, () -> true, scope);
    endpoint.received(peer, new byte[]{1});
    endpoint.writeDatagrams(packet);
    endpoint.writeDatagrams(packet);
    scope.deactivate();
    endpoint.writeDatagrams(packet);
    verify(sender, times(2)).send(any(ByteBuffer.class), eq(remote));
    verify(statistics).updateWrittenPackets(1);
    verify(physical, times(2)).addDroppedPackets(1);
    verify(peer, never()).transportConnection();
    verify(peer, never()).closeAsync();
  }
}

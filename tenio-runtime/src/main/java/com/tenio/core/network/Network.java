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

import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.zero.engine.reader.policy.DatagramPacketPolicy;
import com.tenio.core.service.Service;
import com.tenio.core.transport.configuration.LocalStagedTcpSettings;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.channel.ReliableStream;
import jakarta.servlet.http.HttpServlet;
import java.nio.ByteBuffer;
import java.util.Map;

/**
 * Coordinates the network lifecycle, admission, packet dispatch, response delivery,
 * connection ownership and traffic accounting for the runtime.
 *
 * <h2>Transport delivery semantics</h2>
 *
 * <p>Stream, message and datagram describe how data is delivered, not protocol names.
 * Select a delivery path from the capabilities and channels exposed by the provider,
 * not by inspecting the provider's implementation class.
 *
 * <h3>Stream</h3>
 * <p>A reliable ordered sequence of bytes without application packet boundaries.
 * For example, TCP provides a byte stream; a future QUIC connection may provide
 * multiple independent streams. A read may contain a partial packet, several
 * packets, or a mixture of both. The runtime therefore applies packet framing,
 * incrementally decodes complete packets, bounds unfinished ingress, and serializes
 * writes that share a stream. The stream provider owns the physical I/O and
 * its ordered delivery; a completed local write does not prove that the remote
 * application processed the packet. Ordering is per stream, not across independent
 * streams or other delivery paths.
 *
 * <h3>Message</h3>
 * <p>A discrete payload whose boundaries are preserved by the transport.
 * For example, WebSocket delivers messages rather than arbitrary socket reads:
 * fragmentation of a message is reassembled before delivery to the application
 * boundary. For a reliable ordered message channel, messages arrive in send order
 * while the channel remains usable. The provider delivers a complete message and
 * the runtime validates its size, decodes its contents and dispatches the request.
 * Do not apply a byte-stream length prefix merely to recover boundaries that the
 * message provider already supplies. Preserve message order, bound pending
 * delivery, and treat local write completion separately from remote processing.
 *
 * <h3>Datagram</h3>
 * <p>A discrete, unreliable packet that preserves its boundary but may be lost,
 * duplicated or reordered. Examples include UDP and future QUIC datagrams.
 * The provider reports a complete datagram or a drop; the runtime must never
 * decode a truncated payload as a complete packet. Validate size, peer and current
 * connection ownership before dispatch. A datagram send is a bounded local
 * attempt, not an acknowledgement, reliability guarantee or promise of delivery.
 * Datagrams are useful for time-sensitive state updates that tolerate loss and
 * reordering. Commands requiring reliable delivery should use a suitable reliable
 * channel, unless the application explicitly implements its own recovery policy.
 * Do not silently retry or reroute datagrams through a reliable transport.
 *
 * <h2>Ownership and routing</h2>
 * <p>A connection owns the available physical channels; a session owns the
 * authenticated application state. Neither a stream nor a message nor a datagram
 * creates a new session merely by existing. A transport may support multiple
 * delivery semantics on one connection. Cross-channel order is not guaranteed,
 * and application acknowledgement, authentication, session recovery and queue
 * policy remain runtime responsibilities. HTTP servlet services have a separate
 * request/response lifecycle and are not an ordinary player delivery channel.
 *
 * <p>Providers own bind addresses, protocol negotiation, physical reads and writes,
 * encryption and transport cleanup. The runtime owns configuration selection,
 * admission, connection association, application packet handling, bounded queues,
 * delivery policy, statistics, and orderly shutdown coordination. The current
 * runtime supports a primary reliable stream, a named reliable message provider,
 * and an authenticated connectionless datagram companion.
 * Multiplexed channels and native datagrams on a single future connection must
 * be selected and verified explicitly; they are not implied by these definitions.
 *
 * @see NetworkImpl
 * @see ConnectionManager
 * @see ReliableStream
 * @see ReliableMessageChannel
 * @see DatagramChannel
 * @see com.tenio.core.transport.channel.DatagramSender
 * @see OutboundQueue
 * @since 0.3.0
 */
public interface Network extends Service {

  /**
   * Opens a separate, explicit loopback staging TCP listener using the active Core sessions.
   *
   * @param port staging port (zero requests a free loopback port)
   * @return the bound pilot, owned by this network lifecycle
   */
  default LocalStagedTcp openLocalStagedTcp(int port) {
    throw new UnsupportedOperationException("Staged TCP is not available");
  }

  /**
   * Opens the explicitly selected bounded localhost-only TCP pilot. Only one may run;
   * a distinct pilot may be opened after the previous successful retirement.
   *
   * @param settings validated staging settings; ordinary routes and filters are unchanged
   * @return the bound pilot owned by the active lifecycle
   */
  default LocalStagedTcp openLocalStagedTcp(LocalStagedTcpSettings settings) {
    throw new UnsupportedOperationException("Configurable staged TCP is not available");
  }

  /**
   * Selects independent configured UDP reading without the original TCP acceptor/writer.
   * @param configured true when the normal TCP endpoint is provided by NIO
   */
  default void configurePrimaryNio(boolean configured) { }

  /**
   * Selects the validated connectionless listener before initialization.
   * @param settings resolved provider and endpoint settings
   * @since 2.0.0
   */
  default void configureDatagramListener(ConfiguredDatagramListener settings) { }

  /**
   * Selects the validated reliable message listener before initialization.
   * @param settings resolved provider and endpoint settings
   * @since 2.0.0
   */
  default void configureMessageListener(ConfiguredMessageListener settings) { }

  /**
   * Opens the exact configured primary stream endpoint using the active session pipeline.
   * @param settings validated primary TCP configuration
   * @return the provider-managed listener, owned by this network lifecycle
   */
  default LocalStagedTcp openConfiguredStream(ConfiguredStreamListener settings) {
    throw new UnsupportedOperationException("Configured stream is not available");
  }

  /**
   * Declares a collection of path configurations for the HTTP service.
   *
   * @param threadPoolSize the number of workers in HTTP service
   * @param port           the port number for the HTTP service
   * @param servletMap     a collection of {@link HttpServlet}
   * @see Map
   */
  void setHttpConfiguration(int threadPoolSize, int port, Map<String, HttpServlet> servletMap);

  /**
   * Configures standalone HTTP for explicit local TCP replacement. The implementation
   * must bind only IPv4 loopback and report startup failure before server readiness.
   *
   * @param threadPoolSize number of workers
   * @param port distinct fixed HTTP port
   * @param servletMap application servlet configuration
   */
  default void setLocalReplacementHttpConfiguration(int threadPoolSize, int port,
      Map<String, HttpServlet> servletMap) {
    throw new UnsupportedOperationException("Private replacement HTTP is not available");
  }

  /**
   * Sets a connection filter.
   *
   * @param connectionFilter    instance of {@link ConnectionFilter}
   * @param maxConnectionsPerIp maximum number of connections per ip address
   * @see DefaultConnectionFilter
   */
  void setConnectionFilterClass(ConnectionFilter connectionFilter, int maxConnectionsPerIp);

  /**
   * Sets the number of consumer workers for the WebSocket.
   *
   * @param workerSize the number ({@code integer} value) of consumer workers for the WebSocket
   */
  void setWebSocketConsumerWorkers(int workerSize);

  /**
   * Sets the number of producer workers for the WebSocket.
   *
   * @param workerSize the number ({@code integer} value) of producer workers for the WebSocket
   */
  void setWebSocketProducerWorkers(int workerSize);

  /**
   * Sets size of {@link ByteBuffer} using for the WebSocket to write binaries data down.
   *
   * @param bufferSize the size of {@link ByteBuffer} ({@code integer} value) for writing
   *                   binaries data
   */
  void setWebSocketSenderBufferSize(int bufferSize);

  /**
   * Sets size of {@link ByteBuffer} using for the WebSocket to read binaries data from.
   *
   * @param bufferSize the size of {@link ByteBuffer} ({@code integer} value) for reading
   *                   binaries data
   */
  void setWebSocketReceiverBufferSize(int bufferSize);

  /**
   * Determines whether the WebSocket is able to use the SSL.
   *
   * @param usingSsl sets to {@code true} in case of using SSL, otherwise returns {@code false}
   */
  void setWebSocketUsingSsl(boolean usingSsl);

  /**
   * Declares the server IP address.
   *
   * @param serverAddress the {@link String} value of server IP address
   */
  void setSocketAcceptorServerAddress(String serverAddress);

  /**
   * Sets the number of independent UDP reader and dispatch lanes.
   *
   * @param workerSize the number of reader workers for the socket ({@code integer} value)
   */
  void setSocketReaderWorkers(int workerSize);

  /**
   * Sets the maximum accepted UDP payload in bytes.
   *
   * @param bufferSize the size of {@link ByteBuffer} ({@code integer} value) for
   *                   reading/writing binaries data
   */
  void setSocketReaderBufferSize(int bufferSize);

  /**
   * Declares socket configurations for the network.
   *
   * @param tcpSocketConfiguration  must be null; TCP is opened via the NIO provider
   * @param udpChannelConfiguration a {@link SocketConfiguration} instance for UDP
   * @param webSocketConfiguration  a {@link SocketConfiguration} instance for WebSocket
   */
  void setSocketConfigurations(SocketConfiguration tcpSocketConfiguration,
                               SocketConfiguration udpChannelConfiguration,
                               SocketConfiguration webSocketConfiguration);

  /**
   * Sets the maximum time in seconds which allows the session to get in IDLE state (Do not
   * perform any action, such as reading or writing data).
   *
   * @param seconds the maximum time in seconds ({@code integer} value) which allows the
   *                session to get in IDLE state
   */
  void setSessionMaxIdleTimeInSeconds(int seconds);


  /**
   * Sets the threshold for warning of slow consuming {@link Connection} inbound queue.
   *
   * @param threshold the {@code integer} value of threshold
   * @since 0.7.0
   */
  void setSessionSlowConsumingInboundQueueWarningThreshold(int threshold);

  /**
   * Sets the threshold for warning of slow consuming {@link Connection} outbound queue.
   *
   * @param threshold the {@code integer} value of threshold
   * @since 0.7.0
   */
  void setSessionSlowConsumingOutboundQueueWarningThreshold(int threshold);

  /**
   * Sets an instance of outbound queue policy the network.
   *
   * @param outboundQueuePolicy instance of {@link OutboundQueuePolicy}
   * @see OutboundQueue
   * @see DefaultOutboundQueuePolicy
   */
  void setSessionOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy);

  /**
   * Sets the {@link Connection} inbound queue size.
   *
   * @param queueSize the {@code integer} value of new size for the inbound queue
   * @since 0.7.0
   */
  void setSessionInboundQueueSize(int queueSize);

  /**
   * Sets the {@link Connection} outbound queue size.
   *
   * @param queueSize the new size ({@code integer} value) for the outbound queue
   * @see OutboundQueue
   * @see OutboundQueuePolicy
   */
  void setSessionOutboundQueueSize(int queueSize);

  /**
   * Sets an instance of packet encoder to encode packets for sending to clients.
   *
   * @param packetEncoder an instance of {@link BinaryPacketEncoder}
   */
  void setPacketEncoder(BinaryPacketEncoder packetEncoder);

  /**
   * Sets an instance of packet decoder to decode packets sent from clients.
   *
   * @param packetDecoder an instance of {@link BinaryPacketDecoder}
   */
  void setPacketDecoder(BinaryPacketDecoder packetDecoder);

  /**
   * Sets a datagram packet policy.
   *
   * @param datagramPacketPolicy instance of {@link DatagramPacketPolicy}
   * @since 0.6.7
   */
  void setDatagramPacketPolicy(DatagramPacketPolicy datagramPacketPolicy);

  /**
   * Retrieves the session manager instance.
   *
   * @return an instance of {@link ConnectionManager}
   */
  ConnectionManager getConnectionManager();

  /**
   * Retrieves a network reader statistic instance which takes responsibility recording the
   * receiving data from clients.
   *
   * @return a {@link NetworkReaderStatistic} instance
   */
  NetworkReaderStatistic getNetworkReaderStatistic();

  /**
   * Retrieves a network writer statistic instance which takes responsibility recording the
   * sending data from the network.
   *
   * @return a {@link NetworkWriterStatistic} instance
   */
  NetworkWriterStatistic getNetworkWriterStatistic();

  /**
   * Encodes and dispatches a resolved outbound view into its physical recipient groups.
   * The runtime must prepare logical routing before invoking this internal network operation.
   *
   * @param response the resolved {@link OutboundDispatch} view
   * @param markedAsLast whether this is the final reliable write
   * @since 2.0.0
   */
  void write(OutboundDispatch response, boolean markedAsLast);
}

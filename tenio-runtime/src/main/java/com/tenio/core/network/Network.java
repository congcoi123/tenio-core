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

import com.tenio.core.configuration.NamedDatagramPlan;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.codec.encoder.BinaryPacketEncoder;
import com.tenio.core.network.datagram.policy.DatagramPacketPolicy;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.DefaultOutboundQueuePolicy;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import com.tenio.core.network.security.filter.ConnectionFilter;
import com.tenio.core.network.security.filter.DefaultConnectionFilter;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.service.Service;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.DatagramSender;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import com.tenio.core.transport.channel.ReliableStream;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import jakarta.servlet.http.HttpServlet;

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
 * Providers may expose independent streams. A read may contain a partial packet, several
 * packets, or a mixture of both. The runtime therefore applies packet framing,
 * incrementally decodes complete packets, bounds unfinished ingress, and serializes
 * writes that share a stream. The stream provider owns the physical I/O and
 * its ordered delivery; a completed local write does not prove that the remote
 * application processed the packet. Ordering is per stream, not across independent
 * streams or other delivery paths.
 *
 * <h3>Message</h3>
 * <p>A discrete payload whose boundaries are preserved by the transport.
 * Fragmentation of a message is reassembled before delivery to the application
 * boundary. For a reliable ordered message channel, messages arrive in send order
 * while the channel remains usable. The provider delivers a complete message and
 * the runtime validates its size, decodes its contents and dispatches the request.
 * Do not apply a byte-stream length prefix merely to recover boundaries that the
 * message provider already supplies. Preserve message order, bound pending
 * delivery, and treat local write completion separately from remote processing.
 *
 * <h3>Datagram</h3>
 * <p>A discrete, unreliable packet that preserves its boundary but may be lost,
 * duplicated or reordered.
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
 * <p>A ReliableConnection owns its available physical channels; a Player carries the
 * authenticated incarnation and application state. A Stream, Message or Datagram
 * does not by itself create a Player. A transport may support multiple
 * delivery semantics on one connection. Cross-channel order is not guaranteed,
 * and application acknowledgement, authentication, connection recovery and queue
 * policy remain runtime responsibilities. HTTP servlet services have a separate
 * request/response lifecycle and are not an ordinary player delivery channel.
 *
 * <p>Providers own bind addresses, protocol negotiation, physical reads and writes,
 * encryption and transport cleanup. The runtime owns configuration selection,
 * admission, connection association, application packet handling, bounded queues,
 * delivery policy, statistics, and orderly shutdown coordination. The current
 * runtime supports multiple named reliable Stream and Message listeners, and multiple
 * connectionless Datagram companions. Each Datagram listener may depend on one or
 * more eligible named Stream or Message listeners; a connection must use one of those reliable
 * listeners and authenticate the exact companion association. Configuration dependency, advertised
 * companion port, authenticated association and currently available send route
 * are separate states.
 * Multiplexed channels and native datagrams on a single connection must
 * be selected and verified explicitly; they are not implied by these definitions.
 *
 * @see NetworkImpl
 * @see ConnectionManager
 * @see ReliableStream
 * @see ReliableMessageChannel
 * @see DatagramChannel
 * @see DatagramSender
 * @see OutboundQueue
 * @since 0.3.0
 */
public interface Network extends Service {

    /**
     * Selects the validated named Datagram listener and exact reliable dependencies before initialization.
     *
     * @param settings resolved named companion and provider settings
     * @since 2.0.0
     */
    void configureDatagramListener(NamedDatagramPlan settings);

    /**
     * Registers an independent Message listener by its exact configuration name.
     *
     * @param name     unique listener name
     * @param settings validated listener settings
     * @since 2.0.0
     */
    void configureMessageListener(String name, ConfiguredMessageListener settings);

    /**
     * Binds each named Stream listener and enables application admission only when all bind.
     * Any failure is terminal for this startup attempt; the server must unwind its services.
     *
     * @param listeners the prepared provider plans indexed by unique listener name
     * @since 2.0.0
     */
    void openNamedStreams(Map<String, ConfiguredStreamListener> listeners);

    /**
     * Declares a collection of path configurations for the HTTP service.
     *
     * @param provider       selected HTTP service factory, or null when disabled
     * @param threadPoolSize the number of workers in HTTP service
     * @param bindAddress    server bind address
     * @param port           the port number for the HTTP service
     * @param servletMap     a collection of {@link HttpServlet}
     * @see Map
     * @since 2.0.0
     */
    void setHttpConfiguration(HttpServiceProvider provider, int threadPoolSize,
                              String bindAddress, int port, Map<String, HttpServlet> servletMap);

    /**
     * Sets a connection filter.
     *
     * @param connectionFilter    instance of {@link ConnectionFilter}
     * @param maxConnectionsPerIp maximum number of connections per ip address
     * @see DefaultConnectionFilter
     */
    void setConnectionFilterClass(ConnectionFilter connectionFilter, int maxConnectionsPerIp);

    /**
     * Sets the maximum time in seconds which allows the connection to get in IDLE state (Do not
     * perform any action, such as reading or writing data).
     *
     * @param seconds the maximum time in seconds ({@code integer} value) which allows the
     *                connection to get in IDLE state
     */
    void setConnectionIdleTimeoutSeconds(int seconds);

    /**
     * Sets the policy for connection-owned outbound queues before initialization.
     *
     * @param outboundQueuePolicy instance of {@link OutboundQueuePolicy}
     * @see OutboundQueue
     * @see DefaultOutboundQueuePolicy
     * @since 2.0.0
     */
    void setConnectionOutboundQueuePolicy(OutboundQueuePolicy outboundQueuePolicy);

    /**
     * Sets the {@link ReliableConnection} outbound queue size.
     *
     * @param queueSize the new size ({@code integer} value) for the outbound queue
     * @see OutboundQueue
     * @see OutboundQueuePolicy
     * @since 2.0.0
     */
    void setConnectionOutboundQueueSize(int queueSize);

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
     * Retrieves the connection manager instance.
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
     * @param response     the resolved {@link OutboundDispatch} view
     * @param markedAsLast whether this is the final reliable write
     * @since 2.0.0
     */
    void write(OutboundDispatch response, boolean markedAsLast);
}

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

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Bounded, nonblocking UDP delivery for provider-managed TCP connections.
 * A datagram is never retried, fragmented by this adapter, or sent through TCP.
 *
 * @since 2.0.0
 */
public final class LocalDatagramDelivery {

    /**
     * Highest valid destination port.
     */
    private static final int MAX_PORT = 65_535;

    /** Conservative IPv4 maximum UDP payload including the Core packet header. */
    public static final int MAX_PAYLOAD_BYTES = 65_507;

    /** Maximum independently configured UDP readers. */
    public static final int MAX_READERS = 16;
    /** Maximum number of configured channels across readers. */
    public static final int MAX_CHANNELS = 64;

    private LocalDatagramDelivery() { }

    /**
     * Validates the configured UDP topology and bounds total socket allocation.
     *
     * @param readers independent reader count
     * @param channelsPerReader channel count assigned to each reader
     * @return total channel count
     */
    public static int configuredChannelCount(int readers, int channelsPerReader) {
        if (readers < 1 || readers > MAX_READERS || channelsPerReader < 1
                || channelsPerReader > MAX_CHANNELS || (long) readers * channelsPerReader > MAX_CHANNELS) {
            throw new IllegalArgumentException("UDP requires 1..16 readers and 1..64 total channels");
        }
        return readers * channelsPerReader;
    }

    /**
     * Binds a configured group of datagram sockets to one exact endpoint.
     * The default single socket is exclusive. Multiple sockets deliberately
     * request address reuse and port reuse where supported by the OS.
     * A preflight rejects an existing bound endpoint; shared binding does
     * not promise exclusivity against concurrent external binders.
     *
     * @param address configured interface or host
     * @param port fixed configured UDP port
     * @param count validated total channel count
     * @return caller-owned channels; any incomplete group is closed on failure
     * @throws IOException if the group cannot bind
     */
    public static List<DatagramChannel> bindConfiguredGroup(String address, int port, int count) throws IOException {
        configuredChannelCount(1, count);
        if (count == 1) {
            return List.of(bindExclusive(address, port));
        }
        var endpoint = new InetSocketAddress(address, port);
        if (endpoint.isUnresolved() || port < 1 || port > MAX_PORT) {
            throw new IllegalArgumentException("Invalid configured UDP endpoint");
        }
        // Check before requesting reuse. A competing binder may still race this
        // preflight; use a single exclusive channel when exclusivity is required.
        try (var preflight = bindExclusive(address, port)) {
            if (!endpoint.equals(preflight.getLocalAddress())) {
                throw new IOException("Unexpected UDP preflight address");
            }
        }
        var family = endpoint.getAddress() instanceof Inet6Address
                ? StandardProtocolFamily.INET6 : StandardProtocolFamily.INET;
        var channels = new ArrayList<DatagramChannel>(count);
        try {
            for (int index = 0; index < count; index++) {
                var channel = DatagramChannel.open(family);
                channels.add(channel);
                channel.configureBlocking(false);
                channel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
                if (channel.supportedOptions().contains(StandardSocketOptions.SO_REUSEPORT)) {
                    channel.setOption(StandardSocketOptions.SO_REUSEPORT, true);
                }
                channel.setOption(StandardSocketOptions.SO_BROADCAST, false);
                channel.bind(endpoint);
                if (!endpoint.equals(channel.getLocalAddress())) {
                    throw new IOException("Unexpected configured UDP group address");
                }
            }
            return List.copyOf(channels);
        } catch (IOException | RuntimeException | Error failure) {
            for (var channel : channels) {
                try {
                    channel.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    /**
     * Binds one exclusive local IPv4 UDP channel with no reuse or fallback.
     *
     * @param port the fixed configured UDP port
     * @return the caller-owned nonblocking bound channel
     * @throws IOException if the exact endpoint cannot be bound
     */
    public static DatagramChannel bindExclusive(int port) throws IOException {
        if (port < 1 || port > MAX_PORT) {
            throw new IllegalArgumentException("Expected a fixed local UDP port");
        }
        return bindExclusive("127.0.0.1", port);
    }

    /**
     * Binds a single exclusive configured datagram endpoint without reuse or fallback.
     * @param address configured resolved interface or host
     * @param port fixed configured UDP port
     * @return caller-owned nonblocking datagram channel
     * @throws IOException if the exact endpoint cannot be bound
     */
    public static DatagramChannel bindExclusive(String address, int port) throws IOException {
        var endpoint = new InetSocketAddress(address, port);
        if (endpoint.isUnresolved() || port < 1 || port > MAX_PORT) {
            throw new IllegalArgumentException("Invalid configured UDP endpoint");
        }
        var family = endpoint.getAddress() instanceof Inet6Address
                ? StandardProtocolFamily.INET6 : StandardProtocolFamily.INET;
        var channel = DatagramChannel.open(family);
        try {
            channel.configureBlocking(false);
            channel.setOption(StandardSocketOptions.SO_REUSEADDR, false);
            if (channel.supportedOptions().contains(StandardSocketOptions.SO_REUSEPORT)) {
                channel.setOption(StandardSocketOptions.SO_REUSEPORT, false);
            }
            channel.setOption(StandardSocketOptions.SO_BROADCAST, false);
            channel.bind(endpoint);
            return channel;
        } catch (IOException | RuntimeException | Error failure) {
            try {
                channel.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * Checks that an authenticated UDP association has the same local IP as its TCP peer.
     *
     * @param tcpPeer physical TCP remote address
     * @param udpPeer proposed UDP remote address
     * @return true only for the same resolved loopback IP and a nonzero UDP port
     */
    public static boolean matchesLoopbackPeer(SocketAddress tcpPeer, SocketAddress udpPeer) {
        return tcpPeer instanceof InetSocketAddress tcp && tcp.getAddress() != null
                && tcp.getAddress().isLoopbackAddress() && matchesPeer(tcpPeer, udpPeer);
    }

    /**
     * Checks the observed UDP address against the authenticated current TCP peer address.
     * @param tcpPeer current physical TCP peer
     * @param udpPeer proposed authenticated UDP endpoint
     * @return true for the same resolved address and a nonzero UDP port
     */
    public static boolean matchesPeer(SocketAddress tcpPeer, SocketAddress udpPeer) {
        return tcpPeer instanceof InetSocketAddress tcp && udpPeer instanceof InetSocketAddress udp
                && tcp.getAddress() != null && udp.getAddress() != null
                && tcp.getAddress().equals(udp.getAddress()) && udp.getPort() > 0;
    }

    /**
     * Sends one complete datagram on the existing shared nonblocking channel.
     *
     * @param channel the already bound UDP channel; not owned by this adapter
     * @param tcpPeer physical TCP peer
     * @param udpPeer the fixed authenticated UDP peer
     * @param bytes complete encoded datagram, with no stream length prefix
     * @return true only if the entire datagram was accepted locally
     * @throws IOException if the local send fails
     */
    public static boolean send(DatagramChannel channel, SocketAddress tcpPeer,
            SocketAddress udpPeer, ByteBuffer bytes) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        return matchesLoopbackPeer(tcpPeer, udpPeer) && sendAuthenticated(channel, tcpPeer, udpPeer, bytes);
    }

    /**
     * Sends one complete datagram on the configured provider's authenticated companion.
     * @param channel the already bound nonblocking shared channel
     * @param tcpPeer current physical TCP peer
     * @param udpPeer authenticated UDP endpoint
     * @param bytes complete encoded payload
     * @return true only if the full payload was locally accepted
     * @throws IOException if sending fails
     */
    public static boolean sendAuthenticated(DatagramChannel channel, SocketAddress tcpPeer,
            SocketAddress udpPeer, ByteBuffer bytes) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        int size = bytes.remaining();
        if (channel == null || !channel.isOpen() || channel.isBlocking()
                || channel.getLocalAddress() == null
                || !matchesPeer(tcpPeer, udpPeer) || size < 1 || size > MAX_PAYLOAD_BYTES) {
            return false;
        }
        return channel.send(bytes.asReadOnlyBuffer(), udpPeer) == size;
    }
}

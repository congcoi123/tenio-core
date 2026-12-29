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

import com.tenio.core.transport.api.BoundDatagramListener;
import com.tenio.core.transport.api.DatagramListenerProvider;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.io.IOException;
import java.net.SocketAddress;
import java.nio.channels.DatagramChannel;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Connects the bounded NIO UDP group to the provider-neutral listener contract.
 *
 * @since 2.0.0
 */
public final class NioDatagramListenerProvider implements DatagramListenerProvider {
    /** Creates the provider for service discovery. */
    public NioDatagramListenerProvider() {
    }

    @Override
    public String id() {
        return "nio-udp";
    }

    @Override
    public void validate(TransportServerConfig config, int maxPayloadBytes) {
        if (!Set.of("reader-workers", "cache-size", NioUdpConfigurationSchema.MAX_PAYLOAD_OPTION)
                .equals(config.options().keySet())) {
            throw new IllegalArgumentException("Expected normalized NIO UDP reader-workers, cache-size and max-payload-bytes");
        }
        LocalDatagramDelivery.configuredChannelCount(readers(config), channels(config));
        int configuredLimit = Integer.parseInt(config.options().get(NioUdpConfigurationSchema.MAX_PAYLOAD_OPTION));
        if (configuredLimit < 1 || configuredLimit > LocalDatagramDelivery.MAX_PAYLOAD_BYTES
                || maxPayloadBytes < 1 || maxPayloadBytes > configuredLimit) {
            throw new IllegalArgumentException("Invalid bounded UDP receive buffer");
        }
    }

    @Override
    public BoundDatagramListener bind(TransportServerConfig config, int maxPayloadBytes,
            BoundDatagramListener.Listener listener) throws IOException {
        validate(config, maxPayloadBytes);
        // The channel group bounds this cache; no per-datagram wrapper allocation.
        var senders = new ConcurrentHashMap<DatagramChannel, NioDatagramSender>();
        var server = NioDatagramServer.bind(config.bindAddress(), config.port(), readers(config),
                channels(config), maxPayloadBytes, new NioDatagramServer.Listener() {
                    @Override
                    public void received(int bytes) {
                        listener.received(bytes);
                    }

                    @Override
                    public void dropped() {
                        listener.dropped();
                    }

                    @Override
                    public void packet(DatagramChannel channel, SocketAddress peer, byte[] bytes) {
                        listener.packet(senders.computeIfAbsent(channel, NioDatagramSender::new), peer, bytes);
                    }

                    @Override
                    public void failed(Exception failure) {
                        listener.failed(failure);
                    }
                });
        return server;
    }

    private static int readers(TransportServerConfig config) {
        return Integer.parseInt(config.options().get("reader-workers"));
    }

    private static int channels(TransportServerConfig config) {
        return Integer.parseInt(config.options().get("cache-size"));
    }
}

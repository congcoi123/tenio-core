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

import com.tenio.core.transport.configuration.TransportConfigurationSchema;
import com.tenio.core.transport.configuration.TransportOption;
import java.util.Map;
import java.util.Optional;

/**
 * Declares the independent datagram endpoint options and authenticated TCP companion bounds.
 *
 * @since 2.0.0
 */
public final class NioUdpConfigurationSchema implements TransportConfigurationSchema {

    private static final Map<String, TransportOption> OPTIONS = Map.of(
            "reader-workers", TransportOption.integer(1, 1, LocalDatagramDelivery.MAX_READERS),
            "cache-size", TransportOption.integer(1, 1, LocalDatagramDelivery.MAX_CHANNELS));

    /** Creates the NIO UDP schema for service discovery. */
    public NioUdpConfigurationSchema() {
    }

    @Override
    public String id() {
        return "nio-udp";
    }

    @Override
    public Map<String, TransportOption> options() {
        return OPTIONS;
    }

    @Override
    public boolean datagramPort() {
        return true;
    }

    @Override
    public Optional<String> requiredPeerProvider() {
        return Optional.of("nio-tcp");
    }

    @Override
    public void validatePeer(Map<String, String> options, Map<String, String> peerOptions) {
        LocalDatagramDelivery.configuredChannelCount(
                Integer.parseInt(options.get("reader-workers")),
                Integer.parseInt(options.get("cache-size")));
        datagramReceiveLimit(options, peerOptions);
    }

    @Override
    public int datagramReceiveLimit(Map<String, String> options, Map<String, String> peerOptions) {
        int payloadBytes = Integer.parseInt(peerOptions.get("reader-buffer-size"));
        if (payloadBytes > LocalDatagramDelivery.MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("configured NIO UDP requires reader-buffer-size <= "
                    + LocalDatagramDelivery.MAX_PAYLOAD_BYTES);
        }
        return payloadBytes;
    }
}

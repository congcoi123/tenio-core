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

package com.tenio.core.network.ingress;

import com.tenio.common.data.DataCollection;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.transport.channel.DatagramSender;
import java.net.SocketAddress;
import java.util.Objects;

/**
 * Forwards complete validated Datagram payloads to framework admission or application dispatch.
 * A rejected application request is counted as a drop, without closing its reliable owner.
 *
 * @since 2.0.0
 */
public final class DatagramIoHandler {

    private final EventManager events;
    private final NetworkReaderStatistic statistics;

    /**
     * Creates the handler with its two shared dependencies.
     *
     * @param events framework event dispatcher
     * @param statistics shared network reader counters
     */
    public DatagramIoHandler(EventManager events, NetworkReaderStatistic statistics) {
        this.events = Objects.requireNonNull(events);
        this.statistics = Objects.requireNonNull(statistics);
    }

    /**
     * Requests authentication for an unassociated Datagram peer.
     *
     * @param channel observed provider sender
     * @param remote peer address
     * @param message decoded authentication payload
     */
    public void channelRead(DatagramSender channel, SocketAddress remote, DataCollection message) {
        events.emit(ServerEvent.DATAGRAM_CHANNEL_REQUEST_ACCESS, channel, remote, message);
    }

    /**
     * Delivers an authenticated Datagram through the exact reliable owner.
     *
     * @param connection authenticated reliable owner
     * @param message decoded application payload
     */
    public void connectionRead(ReliableConnection connection, DataCollection message) {
        connectionRead(connection, message, 0);
    }

    /**
     * Submits decoded Datagram work with its logical serialized byte charge.
     *
     * @param connection exact reliable owner
     * @param message decoded command
     * @param bytes logical serialized byte charge
     */
    public void connectionRead(ReliableConnection connection, DataCollection message, int bytes) {
        if (Boolean.FALSE.equals(events.emit(ServerEvent.CONNECTION_READ_MESSAGE, connection, message, bytes))) {
            statistics.updateReadDroppedPackets(1);
        }
    }
}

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

package com.tenio.core.network.zero.fixture;

import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.implement.ConnectionImpl;
import com.tenio.core.network.utility.SocketUtility;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;

/** Historical native test connection with the current runtime lifecycle and queue behavior. */
public final class HistoricalConnection extends ConnectionImpl implements HistoricalConnectionContext {

    private SocketChannel channel;
    private SelectionKey key;
    private ReliableStreamRegistration registration;

    private HistoricalConnection() {
        super();
    }

    /**
     * Supplies new instance for the fixture.
     *
     * @return unconfigured historical connection
     */
    public static Connection newInstance() {
        return new HistoricalConnection();
    }

    @Override
    public void configureSocketChannel(SocketChannel socket, SelectionKey selectionKey) {
        if (getTransportKind() != TransportKind.UNKNOWN) {
            throw new IllegalCallerException("A transport is already configured");
        }
        if (socket == null) {
            throw new IllegalArgumentException("A socket is required");
        }
        configureStreamTransport((InetSocketAddress) socket.socket().getRemoteSocketAddress());
        channel = socket;
        key = selectionKey;
    }

    /**
     * Supplies attach registration for the fixture.
     *
     * @param token exact native selector registration
     */
    public void attachRegistration(ReliableStreamRegistration token) {
        registration = token;
    }

    @Override
    public boolean hasReliableRoute() {
        return channel != null || super.hasReliableRoute();
    }

    @Override
    public SocketChannel fetchSocketChannel() {
        return channel;
    }

    @Override
    public SelectionKey fectchSocketSelectionKey() {
        return key;
    }

    @Override
    protected void closeStreamTransport() throws IOException {
        if (registration != null) {
            registration.retire();
        }
        SocketUtility.closeSocket(channel, key);
    }
}

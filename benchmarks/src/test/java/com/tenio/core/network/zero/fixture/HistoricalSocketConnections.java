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

import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.network.entity.connection.manager.AdmittedConnectionFixture;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.transport.api.DefaultClientConnection;
import com.tenio.core.transport.channel.ReliableStreamRegistration;
import com.tenio.core.transport.nio.NioTcpTransportConnection;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Test-only native lookup and admission adapter; the packaged manager owns only generic bindings. */
public interface HistoricalSocketConnections {

    /** A combined interface used by historical Mockito fixtures. */
    interface Manager extends ConnectionManager, HistoricalSocketConnections {
    }

    /**
     * Adapts the registered connection snapshot or uses an explicit mock adapter.
     * @param manager current runtime manager
     * @return historical native lookup and admission
     */
    static HistoricalSocketConnections forManager(ConnectionManager manager) {
        if (manager instanceof HistoricalSocketConnections historical) {
            return historical;
        }
        return new Adapter(manager, Index.forManager(manager));
    }

    /**
     * Publishes a socket without a separate retirement token.
     * @param channel accepted socket
     * @param key reader selection
     * @return active connection
     */
    default Connection createSocketConnection(SocketChannel channel, SelectionKey key) {
        return createSocketConnection(channel, key, null);
    }

    /**
     * Publishes a socket and its exact retirement token.
     * @param channel accepted socket
     * @param key reader selection
     * @param registration exact selector retirement token
     * @return active connection
     */
    Connection createSocketConnection(SocketChannel channel, SelectionKey key,
                                      ReliableStreamRegistration registration);

    /**
     * Finds the connection indexed by the historical native socket.
     * @param channel accepted socket
     * @return exact current connection or null
     */
    Connection getConnectionBySocket(SocketChannel channel);

    /**
     * Supplies remove connection by socket for the fixture.
     *
     * @param channel accepted socket whose exact registration is removed
     */
    void removeConnectionBySocket(SocketChannel channel);

    /** Historical native lookup indexes are kept outside the production manager.
     * Weak socket keys retain no closed channel after the engine releases it.
     */
    final class Index {
        private static final Map<ConnectionManager, Map<SocketChannel, Long>> BY_MANAGER =
            new WeakHashMap<>();

        private Index() {
        }

        /**
         * Gets the native socket index for this historical connection manager.
         *
         * @param manager historical runtime manager
         * @return its test-only native index
         */
        static synchronized Map<SocketChannel, Long> forManager(ConnectionManager manager) {
            return BY_MANAGER.computeIfAbsent(manager,
                ignored -> Collections.synchronizedMap(new WeakHashMap<>()));
        }
    }

    /**
     * Uses current manager registration and a test-only native index.
     * @param manager runtime manager
     * @param nativeIndex historical native socket-to-connection index
     */
    record Adapter(ConnectionManager manager, Map<SocketChannel, Long> nativeIndex) implements HistoricalSocketConnections {
        @Override
        public Connection createSocketConnection(SocketChannel channel, SelectionKey key,
                                                 ReliableStreamRegistration registration) {
            var connection = (HistoricalConnection) HistoricalConnection.newInstance();
            connection.configureSocketChannel(channel, key);
            connection.attachRegistration(registration);
            Connection registered = AdmittedConnectionFixture.publish(manager, connection,
                new DefaultClientConnection("historical-zero", new NioTcpTransportConnection(channel, key)));
            nativeIndex.put(channel, registered.getId());
            return registered;
        }

        @Override
        public Connection getConnectionBySocket(SocketChannel channel) {
            if (channel == null) {
                return null;
            }
            Long id = nativeIndex.get(channel);
            if (id == null) {
                return null;
            }
            Connection connection = manager.getConnectionById(id);
            if (connection == null) {
                nativeIndex.remove(channel, id);
            }
            return connection;
        }

        @Override
        public void removeConnectionBySocket(SocketChannel channel) {
            Connection connection = getConnectionBySocket(channel);
            if (connection != null) {
                nativeIndex.remove(channel, connection.getId());
                manager.removeConnection(connection);
            }
        }
    }
}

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
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;

/** Native selector state retained exclusively by the historical Zero tests. */
public interface HistoricalConnectionContext extends ConnectionContext {

    /**
     * Returns the native context of an explicitly historical connection.
     * @param connection historical connection
     * @return its native state
     */
    static HistoricalConnectionContext require(Connection connection) {
        return (HistoricalConnectionContext) connection;
    }

    /**
     * Reads the native channel where present, otherwise returns null.
     * @param connection candidate physical connection
     * @return historical channel or null
     */
    static SocketChannel socketOf(Connection connection) {
        return connection instanceof HistoricalConnectionContext historical
            ? historical.fetchSocketChannel() : null;
    }

    /**
     * Reads the native registration where present, otherwise returns null.
     * @param connection candidate physical connection
     * @return historical selection key or null
     */
    static SelectionKey keyOf(Connection connection) {
        return connection instanceof HistoricalConnectionContext historical
            ? historical.fectchSocketSelectionKey() : null;
    }

    /**
     * Attaches the accepted socket.
     * @param channel accepted socket
     * @param key exact reader key
     */
    void configureSocketChannel(SocketChannel channel, SelectionKey key);

    /**
     * Supplies fetch socket channel for the fixture.
     *
     * @return original native socket
     */
    SocketChannel fetchSocketChannel();

    /**
     * Supplies fectch socket selection key for the fixture.
     *
     * @return exact native reader selection key
     */
    SelectionKey fectchSocketSelectionKey();
}

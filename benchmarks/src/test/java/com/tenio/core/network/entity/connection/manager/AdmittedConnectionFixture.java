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

package com.tenio.core.network.entity.connection.manager;

import com.tenio.core.network.entity.connection.Connection;
import com.tenio.core.transport.api.ClientConnection;

/** Test-only access to the already-admitted publication step used by current providers. */
public final class AdmittedConnectionFixture {

    private AdmittedConnectionFixture() {
    }

    /**
     * Publishes a native historical connection whose address was already admitted by its acceptor.
     * @param manager current runtime manager
     * @param connection configured physical connection
     * @param provider exact provider facade
     * @return activated physical connection
     */
    public static Connection publish(ConnectionManager manager, Connection connection, ClientConnection provider) {
        return ((ConnectionManagerImpl) manager).registerAdmittedConnection(connection, provider);
    }
}

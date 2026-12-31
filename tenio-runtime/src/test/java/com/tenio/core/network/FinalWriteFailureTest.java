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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.entity.define.mode.ConnectionDisconnectMode;
import com.tenio.core.entity.define.mode.PlayerDisconnectMode;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.internal.ConnectionContext;
import com.tenio.core.network.entity.outbound.implement.ResponseImpl;
import com.tenio.core.server.Server;
import com.tenio.core.server.ServerImpl;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Verifies that a failed final response closes each recipient and retains the original error. */
class FinalWriteFailureTest {

    /**
     * Creates a test instance for JUnit.
     */
    FinalWriteFailureTest() {
    }

    private ReliableConnection connection() {
        ReliableConnection connection = mock(ConnectionContext.class);
        when(connection.isActivated()).thenReturn(true);
        return connection;
    }

    /**
     * Tests response failure closes all marked recipients and preserves the original failure.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void responseFailureClosesAllMarkedRecipientsAndPreservesTheOriginalFailure() throws Exception {
        var tcp = connection();
        var ws = connection();
        when(tcp.hasReliableRoute()).thenReturn(true);
        when(ws.hasReliableRoute()).thenReturn(true);
        var response = ResponseImpl.newInstance().setRecipientConnections(List.of(tcp, ws));
        var server = mock(Server.class);
        var failure = new IllegalArgumentException("serialization failure");
        var closeFailure = new IOException("close failure");
        doThrow(failure).when(server).write(response, true);
        doThrow(closeFailure).when(tcp).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        try (var access = mockStatic(ServerImpl.class)) {
            access.when(ServerImpl::getInstance).thenReturn(server);
            assertSame(failure, assertThrows(IllegalArgumentException.class, response::writeThenClose));
        }
        verify(ConnectionContext.require(tcp)).markCloseAfterPendingWrite();
        verify(ConnectionContext.require(ws)).markCloseAfterPendingWrite();
        verify(tcp).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        verify(ws).close(ConnectionDisconnectMode.CLIENT_REQUEST, PlayerDisconnectMode.CLIENT_REQUEST);
        assertEquals(List.of(closeFailure), List.of(failure.getSuppressed()));
    }

}

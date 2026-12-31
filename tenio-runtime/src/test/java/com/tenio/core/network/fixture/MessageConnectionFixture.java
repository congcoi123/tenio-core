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

package com.tenio.core.network.fixture;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tenio.core.transport.api.ClientConnection;
import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.ProviderClientConnection;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.channel.ReliableMessageChannel;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Independent reliable message provider facade for runtime ownership tests.
 * @since 2.0.0
 */
public final class MessageConnectionFixture {

    private MessageConnectionFixture() {
    }

    /**
     * Builds an open facade with a resolved peer and a complete-message channel.
     * @param port observed remote port
     * @return independent provider connection
     */
    public static ClientConnection newMessageConnection(int port) {
        var transport = mock(TransportConnection.class);
        when(transport.id()).thenReturn(new ConnectionId(UUID.randomUUID().toString()));
        when(transport.remoteAddress()).thenReturn(Optional.of(new InetSocketAddress("127.0.0.1", port)));
        var messages = mock(ReliableMessageChannel.class);
        when(transport.messages()).thenReturn(Optional.of(messages));
        when(transport.closeAsync()).thenReturn(CompletableFuture.completedFuture(null));
        return new ProviderClientConnection("test-message", transport);
    }
}

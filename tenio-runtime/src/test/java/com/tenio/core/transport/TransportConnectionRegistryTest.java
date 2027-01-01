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

package com.tenio.core.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.api.ConnectionId;
import com.tenio.core.transport.api.TransportConnection;
import com.tenio.core.transport.api.TransportConnectionRegistry;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.channel.DatagramChannel;
import com.tenio.core.transport.channel.StreamManager;
import java.net.SocketAddress;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Verifies registration, duplicate identifier rejection, stale retirement fencing,
 * and asynchronous closure of a physical connection snapshot.
 *
 * @since 2.0.0
 */
class TransportConnectionRegistryTest {

    /**
     * Creates a test instance for JUnit.
     */
    TransportConnectionRegistryTest() {
    }

    /**
     * Tests registers and finds connection.
     */
    @Test
    void registersAndFindsConnection() {
        var registry = new TransportConnectionRegistry();
        var connection = new FakeConnection("one");

        registry.register(connection);

        assertEquals(connection, registry.find(connection.id()).orElseThrow());
        assertEquals(1, registry.size());
    }

    /**
     * Tests rejects duplicate identifiers.
     */
    @Test
    void rejectsDuplicateIdentifiers() {
        var registry = new TransportConnectionRegistry();
        registry.register(new FakeConnection("same"));

        assertThrows(IllegalArgumentException.class,
                () -> registry.register(new FakeConnection("same")));
    }

    /**
     * Tests stale connection cannot unregister replacement.
     */
    @Test
    void staleConnectionCannotUnregisterReplacement() {
        var registry = new TransportConnectionRegistry();
        var original = new FakeConnection("same");
        var replacement = new FakeConnection("same");
        registry.register(original);
        assertTrue(registry.unregister(original));
        registry.register(replacement);

        assertFalse(registry.unregister(original));
        assertEquals(replacement, registry.find(replacement.id()).orElseThrow());
    }

    /**
     * Tests close all detaches and closes snapshot.
     */
    @Test
    void closeAllDetachesAndClosesSnapshot() {
        var registry = new TransportConnectionRegistry();
        var first = new FakeConnection("a");
        var second = new FakeConnection("b");
        registry.register(first);
        registry.register(second);

        registry.closeAll().toCompletableFuture().join();

        assertEquals(0, registry.size());
        assertTrue(first.closed.get());
        assertTrue(second.closed.get());
    }

    /**
     * In-memory physical connection with a stable identifier and observable close completion.
     */
    private static final class FakeConnection implements TransportConnection {
        private final ConnectionId id;
        private final AtomicBoolean closed;

        private FakeConnection(String id) {
            this.closed = new AtomicBoolean();
            this.id = new ConnectionId(id);
        }

        @Override
        public ConnectionId id() {
            return id;
        }
        @Override
        public TransportCapabilities capabilities() {
            return TransportCapabilities.reliableOrdered(true);
        }
        @Override
        public Optional<StreamManager> streams() {
            return Optional.empty();
        }
        @Override
        public Optional<DatagramChannel> datagrams() {
            return Optional.empty();
        }
        @Override
        public Optional<SocketAddress> remoteAddress() {
            return Optional.empty();
        }
        @Override
        public CompletionStage<Void> closeAsync() {
            closed.set(true);
            return CompletableFuture.completedFuture(null);
        }
    }
}

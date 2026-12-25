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

package com.tenio.core.transport.channel;

import java.nio.channels.CancelledKeyException;
import java.nio.channels.SelectionKey;
import java.nio.channels.SocketChannel;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Routes writable selector notifications to explicitly registered reliable streams.
 *
 * <p>Registration is opt-in. Keys not registered here remain on the legacy socket
 * I/O path. The exact SelectionKey instance is used as the registration identity,
 * preventing a stale key from dispatching work to a replacement connection.</p>
 *
 * @since 2.0.0
 */
public final class SelectorReliableStreamRegistry {

    /**
     * Creates an empty selector reliable stream registry with no active registrations.
     */
    public SelectorReliableStreamRegistry() {
    }

    private final ConcurrentMap<SelectionKey, SelectorSocketChannelReliableStream> streams =
            new ConcurrentHashMap<>();

    /**
     * Registers a stream for selector writable notifications.
     *
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @throws IllegalArgumentException if the stream and key refer to different channels
     * @throws IllegalStateException if the key already has a stream registration
     */
    public void register(SelectionKey key, SelectorSocketChannelReliableStream stream) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stream, "stream");
        if (!key.isValid()) {
            throw new IllegalArgumentException("Selection key must be valid");
        }
        if (key.channel() != streamChannel(stream)) {
            throw new IllegalArgumentException("Selection key belongs to a different channel");
        }
        if (streams.putIfAbsent(key, stream) != null) {
            throw new IllegalStateException("Selection key already has a reliable stream");
        }
    }

    /**
     * Dispatches a writable event if this exact key is registered.
     *
     * @param key exact selector registration key
     * @return true when a reliable stream registration handled the writable event
     */
    public boolean dispatchWritable(SelectionKey key) {
        Objects.requireNonNull(key, "key");
        SelectorSocketChannelReliableStream stream = streams.get(key);
        if (stream == null) {
            return false;
        }
        if (!key.isValid()) {
            streams.remove(key, stream);
            return false;
        }
        try {
            if (key.isWritable()) {
                stream.onWritable();
                return true;
            }
            return false;
        } catch (CancelledKeyException exception) {
            streams.remove(key, stream);
            return false;
        }
    }

    /**
     * Removes only the matching key/stream registration.
     *
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @return true if the exact key and stream registration was removed
     */
    public boolean unregister(SelectionKey key, SelectorSocketChannelReliableStream stream) {
        return streams.remove(Objects.requireNonNull(key, "key"),
                Objects.requireNonNull(stream, "stream"));
    }

    /**
     * Removes a registration by its exact selection key.
     *
     * @param key exact selector registration key
     * @return the removed stream, or null if none was registered
     */
    public SelectorSocketChannelReliableStream unregister(SelectionKey key) {
        return streams.remove(Objects.requireNonNull(key, "key"));
    }

    /**
     * Reports number of active registrations.
     *
     * @return number of active registrations
     */
    public int size() {
        return streams.size();
    }

    private static SocketChannel streamChannel(
            SelectorSocketChannelReliableStream stream) {
        return stream.channel();
    }
}

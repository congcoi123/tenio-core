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

import java.nio.channels.SelectionKey;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Owns generation-fenced registrations of selector-backed reliable streams.
 *
 * @since 2.0.0
 */
public final class ReliableStreamConnectionLifecycle {

    private final SelectorReliableStreamRegistry registry;
    private final AtomicLong generationSequence = new AtomicLong();
    private final Map<SelectionKey, Registration> registrations = new HashMap<>();

    /**
     * Creates a lifecycle owner for the supplied selector registry.
     *
     * @param registry selector registry that receives writable events
     */
    public ReliableStreamConnectionLifecycle(SelectorReliableStreamRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Registers a stream and returns its monotonically increasing connection generation.
     * A failed registry registration does not leave a lifecycle entry behind.
     *
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @return new positive generation assigned to the stream
     */
    public synchronized long register(SelectionKey key,
                                    SelectorSocketChannelReliableStream stream) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stream, "stream");
        if (registrations.containsKey(key)) {
            throw new IllegalStateException("Selection key already has a lifecycle registration");
        }
        long generation = generationSequence.incrementAndGet();
        registry.register(key, stream);
        registrations.put(key, new Registration(stream, generation));
        return generation;
    }

    /**
     * Retires only the registration matching the exact key, stream instance and generation.
     * Stale callbacks leave the current registration untouched.
     *
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @param generation positive generation fencing a registration or connection binding
     * @return true when the requested registration was unregistered
     */
    public synchronized boolean retire(SelectionKey key,
                                    SelectorSocketChannelReliableStream stream,
                                    long generation) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stream, "stream");
        Registration current = registrations.get(key);
        if (current == null || current.stream() != stream || current.generation() != generation) {
            return false;
        }
        boolean unregistered = registry.unregister(key, stream);
        registrations.remove(key);
        return unregistered;
    }

    /**
     * Retires the current registration for an exact selector key, if one exists.
     *
     * @param key exact selector registration key
     * @return true when the requested registration was unregistered
     */
    public synchronized boolean retire(SelectionKey key) {
        Objects.requireNonNull(key, "key");
        Registration current = registrations.remove(key);
        return current != null && registry.unregister(key, current.stream());
    }

    /**
     * Unregisters a stream by exact key and instance, preserving lifecycle bookkeeping.
     * Direct registry registrations that are not lifecycle-owned remain supported.
     *
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @return true if the exact stream registration was removed
     */
    public synchronized boolean unregister(SelectionKey key,
                                        SelectorSocketChannelReliableStream stream) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stream, "stream");
        Registration current = registrations.get(key);
        if (current != null) {
            if (current.stream() != stream || !registry.unregister(key, stream)) {
                return false;
            }
            registrations.remove(key);
            return true;
        }
        return registry.unregister(key, stream);
    }

    /**
     * Checks whether the exact key, stream instance and generation are still owned.
     * This also lets registration handles observe cleanup initiated by selector shutdown.
     *
     * @param key exact selector registration key
     * @param stream exact reliable stream instance
     * @param generation positive generation fencing a registration or connection binding
     * @return true if the exact registration remains current
     */
    public synchronized boolean isRegistered(SelectionKey key,
                                          SelectorSocketChannelReliableStream stream,
                                          long generation) {
        Registration current = registrations.get(Objects.requireNonNull(key, "key"));
        return current != null && current.stream() == Objects.requireNonNull(stream, "stream")
                && current.generation() == generation;
    }

    /**
     * Returns the number of lifecycle-owned registrations.
     *
     * @return number of lifecycle-owned stream registrations
     */
    public synchronized int size() {
        return registrations.size();
    }

    /**
     * Associates a reliable stream with the generation used for lifecycle fencing.
     */
    private record Registration(SelectorSocketChannelReliableStream stream, long generation) {
    }
}

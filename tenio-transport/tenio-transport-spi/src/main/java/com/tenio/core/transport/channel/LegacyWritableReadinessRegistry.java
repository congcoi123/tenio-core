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
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
*/

package com.tenio.core.transport.channel;

import java.nio.channels.CancelledKeyException;
import java.nio.channels.SelectionKey;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BooleanSupplier;

/**
 * Generation-fenced callback registry for legacy TCP writable readiness.
 * The selector owner is the only component that dispatches callbacks. A callback
 * must be short and non-blocking; it should hand work to the writer's bounded
 * scheduling mechanism rather than perform an unbounded write loop.
 *
 * @since 2.0.0
 */
public final class LegacyWritableReadinessRegistry {

    /**
     * Creates an empty legacy writable readiness registry with no active registrations.
     */
    public LegacyWritableReadinessRegistry() {
    }

    private final ConcurrentMap<SelectionKey, Registration> registrations = new ConcurrentHashMap<>();

    /**
     * Registers a callback for an exact key and positive connection generation.
     *
     * @param key exact selector registration key
     * @param generation positive generation fencing a registration or connection binding
     * @param callback short nonblocking callback for writable readiness
     */
    public void register(SelectionKey key, long generation, Runnable callback) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(callback, "callback");
        if (!key.isValid()) {
            throw new IllegalArgumentException("Selection key must be valid");
        }
        if (generation <= 0) {
            throw new IllegalArgumentException("Connection generation must be positive");
        }
        Registration registration = new Registration(generation, callback);
        Registration previous = registrations.putIfAbsent(key, registration);
        if (previous != null) {
            throw new IllegalStateException("Writable callback already registered for selection key");
        }
    }

    /**
     * Dispatches only when the exact registered key is writable and still valid.
     *
     * @param key exact selector registration key
     * @return true if the callback was invoked for the current writable key
     */
    public boolean dispatchWritable(SelectionKey key) {
        Objects.requireNonNull(key, "key");
        Registration registration = registrations.get(key);
        if (registration == null) {
            return false;
        }
        try {
            if (!key.isValid()) {
                registrations.remove(key, registration);
                return false;
            }
            if (!key.isWritable()) {
                return false;
            }
            // Re-read the map immediately before dispatch: retirement/replacement that
            // won the race prevents a stale callback from being invoked.
            return registration.dispatch(() -> registrations.get(key) == registration);
        } catch (CancelledKeyException exception) {
            registrations.remove(key, registration);
            return false;
        }
    }

    /**
     * Retires only the exact key/generation pair.
     *
     * @param key exact selector registration key
     * @param generation positive generation fencing a registration or connection binding
     * @return true if a matching callback registration was retired
     */
    public boolean retire(SelectionKey key, long generation) {
        Objects.requireNonNull(key, "key");
        Registration registration = registrations.get(key);
        if (registration == null || registration.generation() != generation
                || !registrations.remove(key, registration)) {
            return false;
        }
        registration.deactivate();
        return true;
    }

    /**
     * Retires all callbacks owned by the exact key.
     *
     * @param key exact selector registration key
     * @return true if a matching callback registration was retired
     */
    public boolean retire(SelectionKey key) {
        Registration registration = registrations.remove(Objects.requireNonNull(key, "key"));
        if (registration == null) {
            return false;
        }
        registration.deactivate();
        return true;
    }

    /**
     * Reports current callback registration count.
     *
     * @return current callback registration count
     */
    public int size() {
        return registrations.size();
    }

    /**
     * Fences readiness dispatch and retirement by the registered generation.
     */
    private static final class Registration {
        private final long generation;
        private final Runnable callback;
        private boolean active = true;

        private Registration(long generation, Runnable callback) {
            this.generation = generation;
            this.callback = callback;
        }

        private long generation() {
            return generation;
        }

        private synchronized boolean dispatch(BooleanSupplier stillCurrent) {
            if (!active || !stillCurrent.getAsBoolean()) {
                return false;
            }
            callback.run();
            return true;
        }

        private synchronized void deactivate() {
            active = false;
        }
    }
}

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

package com.tenio.core.entity.internal;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Serializes framework lifecycle mutations by stable player identity, not application-owned objects.
 * A scope retains its lock while waiting or executing. The final scope releases the registry entry,
 * so disconnected identities do not accumulate. Distinct identities have independent locks.
 *
 * <p>Acquire before connection association or player registry locks; never wait for transport
 * closure while holding a scope. Nested operations on the same thread are reentrant.
 *
 * @since 2.0.0
 */
public final class PlayerLifecycleGuard {

    /**
     * Key for an absent identity, which must not be stored as a null map key.
     */
    private static final Object ABSENT_IDENTITY = new Object();

    /**
     * Contains only identities with a holder or waiter.
     */
    private static final ConcurrentMap<Object, Entry> ENTRIES = new ConcurrentHashMap<>();

    private PlayerLifecycleGuard() {
    }

    /**
     * Acquires the shared lifecycle lock for an identity.
     *
     * @param identity the immutable player identity
     * @return a scope that must be closed on the acquiring thread
     * @since 2.0.0
     */
    public static Scope acquire(String identity) {
        Object key = identity == null ? ABSENT_IDENTITY : identity;
        Entry entry = ENTRIES.compute(key, (ignored, current) -> {
            Entry retained = current == null ? new Entry() : current;
            retained.references++;
            return retained;
        });
        entry.lock.lock();
        return new Scope(key, entry);
    }

    /**
     * Retained lock and reference count; count changes only inside the map's atomic computation.
     */
    private static final class Entry {

        private final ReentrantLock lock;
        private int references;

        /**
         * Creates the identity lifecycle lock for this registry entry.
         */
        private Entry() {
            this.lock = new ReentrantLock();
        }
    }

    /**
     * A reentrant, thread-owned acquisition. Use try-with-resources to release it.
     *
     * @since 2.0.0
     */
    public static final class Scope implements AutoCloseable {

        private final Object key;
        private final Entry entry;
        private boolean closed;

        private Scope(Object key, Entry entry) {
            this.key = key;
            this.entry = entry;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            entry.lock.unlock();
            closed = true;
            ENTRIES.computeIfPresent(key, (ignored, current) -> --current.references == 0 ? null : current);
        }
    }
}

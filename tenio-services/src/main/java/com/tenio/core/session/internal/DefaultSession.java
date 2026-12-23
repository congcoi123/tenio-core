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

package com.tenio.core.session.internal;

import com.tenio.core.api.session.Session;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe default logical session implementation.
 *
 * <p>Individual lifecycle, association and activity operations are atomic. Metadata is concurrent
 * and returned by value. Composite ownership operations belong to the coordinating registry.
 *
 * @since 2.0.0
 */
final class DefaultSession implements Session {

    private final String id;
    private final AtomicReference<State> state = new AtomicReference<>(State.CREATED);
    private final AtomicReference<String> playerId = new AtomicReference<>();
    private final ConcurrentHashMap<String, String> attributes = new ConcurrentHashMap<>();
    private final AtomicReference<Instant> lastActivity = new AtomicReference<>(Instant.now());

    /**
     * Creates an unassociated logical session in the CREATED state.
     *
     * @param id the nonblank logical identifier
     * @throws IllegalArgumentException if the identifier is blank
     * @throws NullPointerException if the identifier is null
     */
    DefaultSession(String id) {
        this.id = requireText(id, "id");
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public State state() {
        return state.get();
    }

    boolean transition(State expected, State next) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(next, "next");
        if (!allowed(expected, next)) {
            throw new IllegalArgumentException("Illegal logical session transition: " + expected + " -> " + next);
        }
        return state.compareAndSet(expected, next);
    }

    @Override
    public Optional<String> playerId() {
        return Optional.ofNullable(playerId.get());
    }

    boolean associate(String value) {
        return playerId.compareAndSet(null, requireText(value, "playerId"));
    }

    @Override
    public Map<String, String> attributes() {
        return Map.copyOf(attributes);
    }

    @Override
    public void putAttribute(String key, String value) {
        attributes.put(requireText(key, "key"), Objects.requireNonNull(value, "value"));
    }

    @Override
    public void removeAttribute(String key) {
        attributes.remove(requireText(key, "key"));
    }

    @Override
    public Instant lastActivity() {
        return lastActivity.get();
    }

    void touch() {
        lastActivity.set(Instant.now());
    }

    private static boolean allowed(State from, State to) {
        return switch (from) {
            case CREATED -> to == State.ACTIVE || to == State.CLOSING;
            case ACTIVE -> to == State.RECOVERING || to == State.CLOSING;
            case RECOVERING -> to == State.ACTIVE || to == State.CLOSING;
            case CLOSING -> to == State.CLOSED;
            case CLOSED -> false;
        };
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " cannot be blank");
        }
        return normalized;
    }
}

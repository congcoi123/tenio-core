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

package com.tenio.core.command.client;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Per-manager token buckets. Call configure during command registration.
 */
public final class CommandLimits {

    /**
     * Initial capacity of the access-ordered rate limit bucket map.
     */
    private static final int BUCKET_INITIAL_CAPACITY = 16;

    /**
     * Load factor for the rate-limit bucket map.
     */
    private static final float BUCKET_LOAD_FACTOR = 0.75f;

    /**
     * Nanoseconds per second for rate limit token replenishment.
     */
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /**
     * Maximum expired bucket entries examined per request.
     */
    private static final int EXPIRATION_SCAN_LIMIT = 8;

    private final Map<Short, Rule> rules;
    private final LongSupplier clock;
    private volatile boolean enabled;
    /**
     * Creates a rate-limit registry using the monotonic system clock.
     */
    public CommandLimits() {
        this(System::nanoTime);
    }

    CommandLimits(LongSupplier clock) {
        this.rules = new ConcurrentHashMap<>();
        this.clock = clock;
    }

    boolean enabled() {
        return enabled;
    }

    /**
     * Registers an independent command rate limit.
     *
     * @param code      command code
     * @param perSecond sustained requests per second
     * @param burst     maximum token bucket capacity
     */
    public void configure(short code, int perSecond, int burst) {
        if (perSecond <= 0 || burst <= 0) {
            throw new IllegalArgumentException("Rate and burst must both be positive");
        }
        if (rules.putIfAbsent(code, new Rule(perSecond, burst)) != null) {
            throw new IllegalArgumentException("Duplicate command limit for " + code);
        }
        enabled = true;
    }

    /**
     * Checks admission for an authenticated player.
     *
     * @param code     command code
     * @param identity authenticated player identity
     * @return whether the request is allowed
     */
    public boolean allow(short code, String identity) {
        var rule = rules.get(code);
        return rule == null || rule.allow(identity, clock);
    }

    /**
     * Optional pre-login allowance shared only by requests on this physical connection.
     *
     * @param code         the command code
     * @param connectionId the physical connection identifier
     * @return whether the request is within the configured rate limit
     * @since 2.0.0
     */
    public boolean allowConnection(short code, long connectionId) {
        var rule = rules.get(code);
        return rule == null || rule.allow(connectionId, clock);
    }

    /**
     * Removes the rate bucket for a retired physical connection.
     *
     * @param connectionId the exact retired connection identifier
     * @since 2.0.0
     */
    public void releaseConnection(long connectionId) {
        rules.values().forEach(rule -> rule.release(connectionId));
    }

    /**
     * Captures rate-limit counters by command.
     *
     * @return immutable counter snapshot
     */
    public Map<Short, Counts> counts() {
        var result = new HashMap<Short, Counts>();
        rules.forEach((code, rule) -> result.put(code, rule.counts()));
        return Map.copyOf(result);
    }

    /**
     * Removes configured rules and their counters.
     */
    public void clear() {
        rules.clear();
        enabled = false;
    }

    /**
     * Records accepted and rejected requests for a single command rate-limit rule.
     *
     * @param accepted accepted requests
     * @param rejected rejected requests
     */
    public record Counts(long accepted, long rejected) {
    }

    /**
     * Per-identity token-bucket state, including the last refill time and available tokens.
     */
    private record Bucket(long time, double tokens) {
    }

    /**
     * Owns rate, burst and bounded identity buckets for a command, as well as acceptance counters.
     */
    private static final class Rule {

        /**
         * Maximum tracked identities in the command rate limiter.
         */
        private static final int MAX_IDENTITIES = 65536;

        private final LinkedHashMap<Object, Bucket> buckets;
        private final int rate;
        private final int burst;
        private final long refillNanos;
        private long accepted;
        private long rejected;

        Rule(int rate, int burst) {
            this.buckets = new LinkedHashMap<>(BUCKET_INITIAL_CAPACITY, BUCKET_LOAD_FACTOR, true);
            this.rate = rate;
            this.burst = burst;
            refillNanos = (long) Math.ceil(burst * (double) NANOS_PER_SECOND / rate);
        }

        synchronized boolean allow(Object identity, LongSupplier clock) {
            long now = clock.getAsLong();
            // Once full, a bucket is equivalent to a new identity.
            // Bound cleanup work per request after a quiet period.
            for (int i = 0; i < EXPIRATION_SCAN_LIMIT && !buckets.isEmpty(); i++) {
                if (now - buckets.firstEntry().getValue().time() < refillNanos) {
                    break;
                }
                buckets.pollFirstEntry();
            }
            var previous = buckets.get(identity);
            if (identity == null || (previous == null && buckets.size() >= MAX_IDENTITIES)) {
                rejected++;
                return false;
            }
            double tokens = previous == null ? burst : Math.min(burst,
                previous.tokens() + (now - previous.time()) * (double) rate / NANOS_PER_SECOND);
            if (tokens < 1) {
                buckets.put(identity, new Bucket(now, tokens));
                rejected++;
                return false;
            }
            buckets.put(identity, new Bucket(now, tokens - 1));
            accepted++;
            return true;
        }

        synchronized void release(long connectionId) {
            buckets.remove(connectionId);
        }

        synchronized Counts counts() {
            return new Counts(accepted, rejected);
        }
    }
}

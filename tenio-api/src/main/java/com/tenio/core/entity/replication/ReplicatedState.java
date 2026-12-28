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

package com.tenio.core.entity.replication;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An explicitly registered entity's revisioned, audience-filtered state.
 *
 * @since 2.0.0
 */
public interface ReplicatedState extends AutoCloseable {

    /**
     * Applies an atomic server-authoritative batch.
     *
     * @param updates          validated field changes, null values delete fields
     * @param expectedRevision optimistic revision, or -1 for unconditional update
     * @return committed revision
     */
    long updateServer(Map<String, Object> updates, long expectedRevision);

    /**
     * Applies an owner-authorized client batch.
     *
     * @param actor            authenticated identity and current server-computed membership
     * @param updates          field changes, null values delete fields
     * @param expectedRevision required current client revision
     * @return committed revision
     */
    long updateClient(Audience actor, Map<String, Object> updates, long expectedRevision);

    /**
     * Returns the current state visible to an audience.
     *
     * @param audience current server-computed audience
     * @return visible state and exact revision
     */
    Snapshot snapshot(Audience audience);

    /**
     * Opens a bounded revision stream for an authenticated identity.
     *
     * @param identity authenticated subscriber identity
     * @return new subscription
     */
    Subscription subscribe(String identity);

    /**
     * Releases subscriptions owned by an identity.
     *
     * @param identity authenticated subscriber identity
     */
    void release(String identity);

    /**
     * Closes the state and releases its subscriptions.
     */
    @Override
    void close();

    /**
     * Visibility is independent of write permissions.
     */
    enum Visibility {

        /**
         * Server-only; never present in a client snapshot/delta.
         */
        SERVER,
        /**
         * Only the entity/variable owner. A server-owned entity with no owner exposes this field
         * to no client. Use ROOM or LOBBY for client-visible fields; SERVER is also client-invisible.
         */
        OWNER,
        /**
         * Members of the associated room.
         */
        ROOM,
        /**
         * Authorized lobby subscribers and room members.
         */
        LOBBY
    }

    /**
     * Supported scalar values have deterministic validation and bounded serialization cost.
     */
    enum Type {

        /**
         * Boolean values.
         */
        BOOLEAN,
        /**
         * Signed 32-bit values.
         */
        INTEGER,
        /**
         * Signed 64-bit values.
         */
        LONG,
        /**
         * Finite floating-point values.
         */
        DOUBLE,
        /**
         * UTF-8 strings bounded by the definition's byte limit.
         */
        STRING
    }

    /**
     * Bounded cursor stream. Membership is checked from a fresh audience on every delivery.
     */
    interface Subscription extends AutoCloseable {

        /**
         * Replaces queued deltas with a consistent snapshot.
         *
         * @param audience current authorized audience
         * @return visible snapshot
         */
        Snapshot snapshot(Audience audience);

        /**
         * Polls the next filtered delta.
         *
         * @param audience current authorized audience
         * @return next delta, a resync marker, or null if caught up
         */
        Change poll(Audience audience);

        /**
         * Closes the subscription and discards queued changes.
         */
        @Override
        void close();
    }

    /**
     * Immutable schema entry. Client writes are owner-only and still require room membership.
     *
     * @param type           required Java scalar type
     * @param visibility     client read scope
     * @param clientWritable whether the authenticated owner may update the value
     * @param maximumBytes   positive UTF-8/value bound
     */
    record Definition(Type type, Visibility visibility, boolean clientWritable, int maximumBytes) {

        /**
         * Maximum encoded bytes allowed for one field definition.
         */
        private static final int MAX_FIELD_BYTES = 65536;

        /**
         * Validates the declared schema field.
         */
        public Definition {
            Objects.requireNonNull(type);
            Objects.requireNonNull(visibility);
            if (maximumBytes < 1
                || maximumBytes > MAX_FIELD_BYTES
                || (visibility == Visibility.SERVER && clientWritable)) {
                throw new IllegalArgumentException("Invalid state field bounds/permissions");
            }
        }
    }

    /**
     * Trusted server-computed context, evaluated again when delivering a queued change.
     *
     * @param identity        authenticated identity
     * @param roomMember      current room membership
     * @param lobbySubscriber current lobby subscription
     */
    record Audience(String identity, boolean roomMember, boolean lobbySubscriber) {
        /**
         * Validates the authenticated audience identity.
         */
        public Audience {
            Objects.requireNonNull(identity);
        }
    }

    /**
     * Immutable initial state visible to one audience at an exact revision.
     *
     * @param revision exact state revision
     * @param values   visible values
     */
    record Snapshot(long revision, Map<String, Object> values) {
        /**
         * Copies the visible state values.
         */
        public Snapshot {
            values = Map.copyOf(values);
        }
    }

    /**
     * Atomic batch delta. A resync marker requires a fresh snapshot; it contains no values. Empty
     * filtered deltas still advance the public cursor without revealing hidden values.
     *
     * @param revision committed revision
     * @param values   changed visible values
     * @param removed  removed visible fields
     * @param resync   whether a fresh snapshot is required
     */
    record Change(long revision, Map<String, Object> values, Set<String> removed, boolean resync) {
        /**
         * Copies the atomic delta values and removed fields.
         */
        public Change {
            values = Map.copyOf(values);
            removed = Set.copyOf(removed);
        }
    }
}

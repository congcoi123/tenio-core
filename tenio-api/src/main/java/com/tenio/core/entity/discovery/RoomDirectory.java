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

package com.tenio.core.entity.discovery;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Explicitly published, bounded public room summaries and subscription deltas.
 *
 * @since 2.0.0
 */
public interface RoomDirectory extends AutoCloseable {

    /**
     * Publishes selected room data and safe scalar attributes.
     *
     * @param room       source of public room fields
     * @param group      discovery group
     * @param gameType   application game type
     * @param state      application discovery state
     * @param attributes allowlisted public attributes
     */
    void publish(RoomSummarySource room, String group, String gameType, String state,
                 Map<String, Object> attributes);

    /**
     * Refreshes an already published summary.
     *
     * @param room source of public room fields
     */
    void refresh(RoomSummarySource room);

    /**
     * Withdraws a public room summary.
     *
     * @param roomId room identifier
     */
    void remove(long roomId);

    /**
     * Queries a bounded page in one group.
     *
     * @param query requested filters and page
     * @return matching summaries and revision
     */
    Page query(Query query);

    /**
     * Opens a bounded revision stream for an authenticated identity.
     *
     * @param identity authenticated subscriber
     * @param group    subscribed group
     * @return subscription
     */
    Subscription subscribe(String identity, String group);

    /**
     * Releases subscribers associated with an identity.
     *
     * @param identity authenticated subscriber
     */
    void release(String identity);

    /**
     * Closes the directory and releases all subscriptions.
     */
    @Override
    void close();

    /**
     * Public directory event types.
     */
    enum Kind {

        /**
         * Newly visible room.
         */
        ADD,
        /**
         * Changed room summary.
         */
        UPDATE,
        /**
         * Room no longer visible in this group.
         */
        REMOVE,
        /**
         * Bounded delta queue overflowed; obtain a fresh page.
         */
        RESET
    }

    /**
     * Bounded, pull-based stream of room updates.
     */
    interface Subscription extends AutoCloseable {

        /**
         * Polls the next group update.
         *
         * @return ordered delta, RESET marker or null if caught up
         */
        Change poll();

        /**
         * Acknowledges a refreshed snapshot cursor.
         *
         * @param cursor revision returned by query
         */
        void acknowledgeSnapshot(long cursor);

        /**
         * Closes the subscription and discards queued updates.
         */
        @Override
        void close();
    }

    /**
     * Public room data, detached from mutable Room objects.
     *
     * @param id             room identifier
     * @param name           public room name
     * @param group          discovery group
     * @param gameType       game type
     * @param state          discovery state
     * @param availableSlots free participant slots
     * @param active         whether room is active
     * @param attributes     explicit public attributes
     */
    record Summary(
        long id,
        String name,
        String group,
        String gameType,
        String state,
        int availableSlots,
        boolean active,
        Map<String, Object> attributes) {

        /**
         * Validates and copies immutable public data.
         */
        public Summary {
            attributes = Map.copyOf(attributes);
        }
    }

    /**
     * Bounded equality query; all custom attributes must have been allowlisted at construction.
     *
     * @param group        discovery group
     * @param gameType     optional game type
     * @param state        optional discovery state
     * @param minimumSlots minimum free participant slots
     * @param attributes   required public attribute values
     * @param offset       page offset
     * @param limit        bounded page size
     */
    record Query(
        String group,
        String gameType,
        String state,
        int minimumSlots,
        Map<String, Object> attributes,
        int offset,
        int limit) {

        /**
         * Maximum accepted room-directory page size.
         */
        private static final int MAX_PAGE_SIZE = 100;

        /**
         * Page size used by an unrestricted group query.
         */
        private static final int DEFAULT_PAGE_SIZE = 50;

        /**
         * Validates and copies immutable public data.
         */
        public Query {
            Objects.requireNonNull(group);
            attributes = Map.copyOf(attributes);
            if (group.isBlank() || minimumSlots < 0 || offset < 0 || limit < 1 || limit > MAX_PAGE_SIZE) {
                throw new IllegalArgumentException("Invalid room query; page limit is 1–100");
            }
        }

        /**
         * Creates an unfiltered first page for one group.
         *
         * @param group requested group
         * @return first-page query
         */
        public static Query group(String group) {
            return new Query(group, null, null, 0, Map.of(), 0, DEFAULT_PAGE_SIZE);
        }
    }

    /**
     * Versioned query result. A changed revision between pages requires restarting pagination.
     *
     * @param revision exact directory revision
     * @param total    number of matching rooms
     * @param rooms    immutable page contents
     */
    record Page(long revision, int total, List<Summary> rooms) {
        /**
         * Validates and copies immutable public data.
         */
        public Page {
            rooms = List.copyOf(rooms);
        }
    }

    /**
     * Subscription delta; RESET requires querying a new snapshot and discarding older deltas.
     *
     * @param revision directory revision
     * @param kind     event type
     * @param roomId   room identifier
     * @param summary  public room summary, if present
     */
    record Change(long revision, Kind kind, long roomId, Summary summary) {
    }
}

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

package com.tenio.core.cluster;

import java.time.Duration;
import java.util.concurrent.Flow;

/**
 * Peer client offering demand-driven snapshots and per-peer request diagnostics.
 *
 * @since 2.0.0
 */
public interface ClusterClient extends ClusterMessaging {

    /**
     * Creates a cold publisher of complete application snapshots. Each unit of demand
     * permits one request. A subscription holds at most one outstanding request and
     * terminates on failure. Resubscription starts with a fresh snapshot.
     *
     * @param peerId   configured peer
     * @param snapshot read-only operation that returns a complete current view
     * @param timeout  per-request deadline
     * @return the publisher for this peer and operation
     */
    Flow.Publisher<ClusterPayload> snapshots(String peerId, ClusterRequest snapshot, Duration timeout);

    /**
     * Samples outbound counters for a configured peer.
     *
     * @param peerId exact peer identifier
     * @return aggregate counters
     * @throws IllegalArgumentException if the peer is unknown
     */
    PeerStatistics statistics(String peerId);
}

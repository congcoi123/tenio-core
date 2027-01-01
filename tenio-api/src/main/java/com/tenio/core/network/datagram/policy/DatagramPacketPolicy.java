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

package com.tenio.core.network.datagram.policy;

import com.tenio.common.data.DataCollection;
import com.tenio.core.handler.event.EventAccessDatagramChannelRequestValidationResult;

/**
 * Extracts the datagram routing ID and application payload from an incoming packet.
 * Multiple authenticated connections may share the same configured Datagram listener;
 * the routing ID identifies the candidate connection, while runtime ingress validates
 * its current physical association before dispatch. An implementation may be called
 * concurrently by Datagram listeners and must not retain mutable per-packet state. A decoded
 * routing ID is only a candidate, never proof of authentication.
 *
 * @see EventAccessDatagramChannelRequestValidationResult
 * @since 0.6.7
 */
public interface DatagramPacketPolicy {

    /**
     * Extract data from the incoming packets of clients.
     *
     * @param dataCollection the incoming {@link DataCollection}
     * @return a {@link DecodedDatagram} containing the routing identifier (null when absent) and decoded application payload
     */
    DecodedDatagram applyPolicy(DataCollection dataCollection);

    /**
     * Parsed Datagram envelope. Runtime still validates the current physical association.
     *
     * @param routingId candidate routing identifier, or null for an unassociated request
     * @param payload   decoded application data, or null when absent
     */
    record DecodedDatagram(Integer routingId, DataCollection payload) {
    }
}

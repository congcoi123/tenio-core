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
import com.tenio.common.data.msgpack.element.MsgPackMap;
import com.tenio.common.data.zero.ZeroArray;
import com.tenio.common.data.zero.ZeroMap;

/**
 * The default implementation of DatagramPacketPolicy.
 *
 * @see DatagramPacketPolicy
 * @since 0.6.7
 */
public final class DefaultDatagramPacketPolicy implements DatagramPacketPolicy {

    /**
     * Default key for Datagram routing ID in packet data.
     * Used for Datagram packet identification and routing.
     */
    public static final String DEFAULT_KEY_DATAGRAM_ROUTING_ID = "u";

    /**
     * Default key for Datagram message data in packet data.
     * Used for Datagram packet payload identification.
     */
    public static final String DEFAULT_KEY_DATAGRAM_MESSAGE_DATA = "d";


    /**
     * Creates the default Datagram packet policy.
     */
    public DefaultDatagramPacketPolicy() {
    }

    @Override
    public DecodedDatagram applyPolicy(DataCollection dataCollection) {
        Integer datagramRoutingId = null;
        DataCollection content = null;
        if (dataCollection instanceof ZeroMap zeroMap) {
            if (zeroMap.containsKey(DEFAULT_KEY_DATAGRAM_ROUTING_ID)) {
                datagramRoutingId = zeroMap.getInteger(DEFAULT_KEY_DATAGRAM_ROUTING_ID);
            }
            if (zeroMap.containsKey(DEFAULT_KEY_DATAGRAM_MESSAGE_DATA)) {
                content = zeroMap.getDataCollection(DEFAULT_KEY_DATAGRAM_MESSAGE_DATA);
            }
        } else if (dataCollection instanceof ZeroArray zeroArray) {
            int length = zeroArray.size();
            if (length > 0) {
                datagramRoutingId = zeroArray.getInteger(length - 1);
                zeroArray.removeElementAt(length - 1);
                content = zeroArray;
            }
        } else if (dataCollection instanceof MsgPackMap msgPackMap) {
            if (msgPackMap.contains(DEFAULT_KEY_DATAGRAM_ROUTING_ID)) {
                datagramRoutingId = msgPackMap.getInteger(DEFAULT_KEY_DATAGRAM_ROUTING_ID);
            }
            if (msgPackMap.containsKey(DEFAULT_KEY_DATAGRAM_MESSAGE_DATA)) {
                content = msgPackMap.getMsgPackMap(DEFAULT_KEY_DATAGRAM_MESSAGE_DATA);
            }
        }
        return new DecodedDatagram(datagramRoutingId, content);
    }
}

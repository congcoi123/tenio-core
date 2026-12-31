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

package com.tenio.core.network;

import com.tenio.core.network.define.TransportKind;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.Packet;
import com.tenio.core.network.entity.outbound.packet.implement.PacketImpl;
import java.util.Collection;

/**
 * Creates endpoint-local packets without exposing transport metadata to response routing.
 * @since 2.0.0
 */
final class OutboundPackets {

  private OutboundPackets() {
  }

  /**
   * Constructs the packet for its selected owner and framing.
   * @param response source response
   * @param recipients exact recipients, or null for a dedicated queue
   * @param type internal packet framing metadata
   * @param markedAsLast whether this reliable packet ends the connection
   * @return the packet to offer to the owner
   */
  static Packet create(OutboundDispatch response, Collection<ReliableConnection> recipients,
                       TransportKind type, boolean markedAsLast) {
    var packet = PacketImpl.newInstance();
    packet.setDataType(response.getDataType());
    if (response.getDeliveryOptions() != null) {
      packet.setDeliveryOptions(response.getDeliveryOptions());
    }
    packet.setData(response.getContent().toBinaries());
    packet.needsEncrypted(response.needsEncrypted());
    packet.setRecipients(recipients);
    packet.setTransportKind(type);
    packet.setMarkedAsLast(markedAsLast);
    return packet;
  }
}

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

import com.tenio.core.event.implement.EventManager;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.outbound.internal.OutboundDispatch;
import com.tenio.core.network.entity.outbound.packet.DeliveryRoute;
import java.util.List;

/**
 * Runtime-owned outbound path. The endpoint that admitted a physical connection owns
 * its packet framing, scheduling and accounting. Dispatch never selects a provider by name.
 * @since 2.0.0
 */
interface OutboundEndpoint {

  /**
   * Determines whether this endpoint owns the exact physical connection and selected path.
   * @param connection physical recipient
   * @param path resolved reliable or datagram-only path (never a preference)
   * @return true only for the endpoint that owns this path
   */
  boolean owns(ReliableConnection connection, DeliveryRoute path);

  /**
   * Offers an already-resolved group to its owner. The owner rechecks physical identity;
   * an uncertain or rejected offer is never redirected to another endpoint.
   * @param response source response
   * @param recipients exact connections owned by this endpoint
   * @param path resolved reliable or datagram-only path
   * @param markedAsLast whether this reliable write ends the connection
   * @param events runtime event dispatcher
   */
  void dispatch(OutboundDispatch response, List<ReliableConnection> recipients, DeliveryRoute path,
                boolean markedAsLast, EventManager events);
}

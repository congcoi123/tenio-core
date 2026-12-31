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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Groups resolved physical recipients by their exact outbound owner. Missing owners are skipped;
 * ambiguous owners fail before any group is offered. No protocol-name switches or fallback.
 * @since 2.0.0
 */
final class OutboundRouter {

  private OutboundRouter() {
  }

  /**
   * Offers each resolved path at most once to its owning endpoint.
   * @param response source response
   * @param connections resolved physical recipients
   * @param path reliable or datagram-only route
   * @param markedAsLast whether this reliable write ends the connection
   * @param endpoints snapshot of active outbound endpoints
   * @param eventManager runtime event dispatcher
   */
  static void dispatch(OutboundDispatch response, Collection<ReliableConnection> connections,
                        DeliveryRoute path, boolean markedAsLast, List<OutboundEndpoint> endpoints,
                        EventManager eventManager) {
    if (path == DeliveryRoute.PREFER_DATAGRAM || (markedAsLast && path != DeliveryRoute.RELIABLE)) {
      throw new IllegalArgumentException("Expected a resolved outbound path");
    }
    if (connections == null || connections.isEmpty()) {
      return;
    }
    Map<OutboundEndpoint, List<ReliableConnection>> routes = new IdentityHashMap<>();
    var seen = Collections.newSetFromMap(new IdentityHashMap<ReliableConnection, Boolean>());
    for (ReliableConnection connection : connections) {
      if (!seen.add(connection)) {
        continue;
      }
      OutboundEndpoint owner = null;
      for (OutboundEndpoint endpoint : endpoints) {
        if (endpoint.owns(connection, path)) {
          if (owner != null) {
            throw new IllegalStateException("Multiple outbound owners for the same physical path");
          }
          owner = endpoint;
        }
      }
      if (owner != null) {
        routes.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(connection);
      }
    }
    for (OutboundEndpoint endpoint : endpoints) {
      var recipients = routes.get(endpoint);
      if (recipients != null) {
        endpoint.dispatch(response, recipients, path, markedAsLast, eventManager);
      }
    }
  }
}

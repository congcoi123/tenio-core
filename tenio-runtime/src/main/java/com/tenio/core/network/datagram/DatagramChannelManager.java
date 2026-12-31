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

package com.tenio.core.network.datagram;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Issues routing identifiers for authenticated Datagram companion associations.
 */
public class DatagramChannelManager {

  /** Indicates that all nonnegative wire routing IDs have been issued. */
  public static final int ROUTING_ID_EXHAUSTED = -1;

  private final AtomicInteger datagramRoutingIdGenerator;

  /**
   * Initializes an allocator at a given routing ID.
   *
   * @param firstRoutingId first nonnegative ID to issue
   */
  DatagramChannelManager(int firstRoutingId) {
    datagramRoutingIdGenerator = new AtomicInteger(firstRoutingId);
  }

  /**
   * Creates a new Datagram channel manager instance.
   *
   * @return a new instance of {@link DatagramChannelManager}
   */
  public static DatagramChannelManager newInstance() {
    return new DatagramChannelManager(0);
  }

  /**
   * Issues the next Datagram routing identifier.
   *
   * @return the next routing identifier, or {@link #ROUTING_ID_EXHAUSTED} permanently after exhaustion
   * @since 2.0.0
   */
  public int nextDatagramRoutingId() {
    return datagramRoutingIdGenerator.getAndUpdate(
        current -> current == Integer.MAX_VALUE || current == ROUTING_ID_EXHAUSTED
            ? ROUTING_ID_EXHAUSTED : current + 1);
  }

}

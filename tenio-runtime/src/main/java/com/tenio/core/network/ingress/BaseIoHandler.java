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

package com.tenio.core.network.ingress;

import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.connection.manager.ConnectionManager;
import com.tenio.core.network.statistic.NetworkReaderStatistic;

/**
 * Base interface for I/O handlers that manage network communication.
 * This interface defines the core functionality for handling network events,
 * connection management, and network statistics tracking.
 *
 * <p>Key features:
 * <ul>
 *   <li>ReliableConnection exception handling</li>
 *   <li>ReliableConnection manager integration</li>
 *   <li>Network statistics tracking</li>
 *   <li>Event-based communication</li>
 * </ul>
 *
 * <p>Note: This interface is typically implemented by specific I/O handlers
 * for the Stream, Message and Datagram ingress paths.
 *
 * @see ReliableConnection
 * @see ConnectionManager
 * @see NetworkReaderStatistic
 * @since 0.3.0
 */
public interface BaseIoHandler {

  /**
   * When any exception occurred on a connection then this method is invoked.
   *
   * @param connection   the {@link ReliableConnection} using to communicate to client side
   * @param exception an {@link Exception} emerging
   */
  void connectionException(ReliableConnection connection, Exception exception);

  /**
   * Set a connection manager.
   *
   * @param connectionManager the {@link ConnectionManager}
   */
  void setConnectionManager(ConnectionManager connectionManager);

  /**
   * Sets a network reader statistic instance which takes responsibility recording the
   * receiving data from clients.
   *
   * @param networkReaderStatistic a {@link NetworkReaderStatistic} instance
   */
  void setNetworkReaderStatistic(NetworkReaderStatistic networkReaderStatistic);
}

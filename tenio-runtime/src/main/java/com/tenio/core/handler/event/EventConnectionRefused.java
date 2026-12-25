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

package com.tenio.core.handler.event;

import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.exception.RefusedConnectionAddressException;
import com.tenio.core.transport.api.ClientConnection;

/**
 * Reports an address-policy rejection of a physical client connection before authentication.
 * Applies to all reliable connection providers, independently of framing or transport.
 * No application connection or player session is admitted.
 *
 * @since 2.0.0
 */
@FunctionalInterface
public interface EventConnectionRefused {

  /**
   * Observes a refused connection before its provider retires it. Do not retain the
   * facade as a session or wait for its own close operation from this callback.
   *
   * @param connection the refused physical provider connection
   * @param exception an {@link RefusedConnectionAddressException} occurred with detailed
   *                  reasons
   * @see ServerEvent#CONNECTION_REFUSED
   * @since 2.0.0
   */
  void onConnectionRefused(ClientConnection connection, RefusedConnectionAddressException exception);
}

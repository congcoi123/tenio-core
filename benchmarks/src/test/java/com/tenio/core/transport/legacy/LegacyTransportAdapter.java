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

package com.tenio.core.transport.legacy;

import com.tenio.core.service.Service;

/**
 * Transitional lifecycle boundary for an existing TenIO transport service.
 *
 * <p>This adapter intentionally does not implement {@code TransportServer}:
 * legacy transports still deliver accepted connections directly to the
 * existing ConnectionManager pipeline. It centralizes lifecycle delegation
 * without pretending that transport-neutral connection callbacks have
 * already been migrated.</p>
 */
public interface LegacyTransportAdapter {

  /**
   * Supplies id for the fixture.
   *
   * @return stable transport identifier
   */
  String id();

  /** Initializes the underlying legacy service. */
  void initialize();

  /** Starts the underlying legacy service. */
  void start();

  /** Activates the underlying legacy service. */
  void activate();

  /** Stops the underlying legacy service. */
  void stop();

  /**
   * Supplies maximum starting time in milliseconds for the fixture.
   *
   * @return maximum startup time reported by the underlying service
   */
  int maximumStartingTimeInMilliseconds();

  /**
   * Supplies legacy service for the fixture.
   *
   * @return wrapped legacy service, for existing configuration only
   */
  Service legacyService();
}

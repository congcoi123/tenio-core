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
import java.util.Objects;

/** Lifecycle adapter used while legacy transport internals are migrated to the public SPI. */
public final class ServiceLegacyTransportAdapter implements LegacyTransportAdapter {

  private final String id;
  private final Service service;

  /**
   * Creates the service legacy transport adapter fixture.
   *
   * @param id fixture id
   * @param service fixture service
   */
  public ServiceLegacyTransportAdapter(String id, Service service) {
    this.id = Objects.requireNonNull(id, "id").trim();
    if (this.id.isEmpty()) {
      throw new IllegalArgumentException("Transport identifier cannot be blank");
    }
    this.service = Objects.requireNonNull(service, "service");
  }

  @Override
  public String id() {
    return id;
  }

  @Override
  public void initialize() {
    service.initialize();
  }

  @Override
  public void start() {
    service.start();
  }

  @Override
  public void activate() {
    service.activate();
  }

  @Override
  public void stop() {
    service.shutdown();
  }

  @Override
  public int maximumStartingTimeInMilliseconds() {
    return service.getMaximumStartingTimeInMilliseconds();
  }

  @Override
  public Service legacyService() {
    return service;
  }
}

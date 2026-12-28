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

package com.tenio.core.configuration;

import com.tenio.core.http.HttpService;
import com.tenio.core.http.HttpServiceProvider;

/**
 * Test-only HTTP factory that proves named configuration discovers providers
 * without constructing a service or binding an endpoint.
 *
 * @since 2.0.0
 */
public final class ExternalHttpProviderProbe implements HttpServiceProvider {

  /** Creates the external provider fixture. */
  public ExternalHttpProviderProbe() {
  }

  @Override
  public String id() {
    return "external-http";
  }

  @Override
  public HttpService create() {
    throw new AssertionError("Configuration must not instantiate the HTTP service");
  }

  /**
   * Test-only competing factory with the same stable provider identifier.
   *
   * @since 2.0.0
   */
  public static final class Duplicate implements HttpServiceProvider {

    /** Creates the duplicate provider fixture. */
    public Duplicate() {
    }

    @Override
    public String id() {
      return "external-http";
    }

    @Override
    public HttpService create() {
      throw new AssertionError("Duplicate provider must never start");
    }
  }
}

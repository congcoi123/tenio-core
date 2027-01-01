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

package com.tenio.core.fixture.injector.scheduled;

import com.tenio.core.bootstrap.annotation.Autowired;
import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.bootstrap.annotation.Scheduled;
import java.util.concurrent.CountDownLatch;

/**
 * Test fixture for scheduled fixture, exposing {@code report} to the verification suite.
 */
@Component
public class ScheduledFixture {

    /**
     * Creates the scheduled fixture fixture.
     */
    public ScheduledFixture() {
    }

  /**
   * Test dependency carrying {@code invoked} for {@code ScheduledFixture}.
   */
  @Component
  public static class Dependency {

    /**
     * Creates the dependency fixture.
     */
    public Dependency() {
      this.invoked = new CountDownLatch(1);
    }
    /**
     * Fixture invoked.
     */
    public final CountDownLatch invoked;
  }

  @Autowired
  private Dependency dependency;

  /**
   * Report.
   */
  @Scheduled(intervalSeconds = 60, profile = "world")
  public void report() {
    dependency.invoked.countDown();
  }
}

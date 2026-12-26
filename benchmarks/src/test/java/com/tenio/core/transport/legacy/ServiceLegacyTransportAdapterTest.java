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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tenio.core.service.Service;
import org.junit.jupiter.api.Test;

/**
 * Exercises service legacy transport adapter behavior through {@code delegatesLifecycleAndStartupMetadata}, {@code
 * rejectsInvalidArguments}.
 */
class ServiceLegacyTransportAdapterTest {

    /**
     * Creates a test instance for JUnit.
     */
    ServiceLegacyTransportAdapterTest() {
    }

  /**
   * Tests delegates lifecycle and startup metadata.
   */
  @Test
  void delegatesLifecycleAndStartupMetadata() {
    var service = mock(Service.class);
    when(service.getMaximumStartingTimeInMilliseconds()).thenReturn(250);
    var adapter = new ServiceLegacyTransportAdapter("legacy-nio", service);

    adapter.initialize();
    adapter.start();
    adapter.activate();
    adapter.stop();

    assertEquals("legacy-nio", adapter.id());
    assertEquals(250, adapter.maximumStartingTimeInMilliseconds());
    assertSame(service, adapter.legacyService());
    verify(service).initialize();
    verify(service).start();
    verify(service).activate();
    verify(service).shutdown();
  }

  /**
   * Tests rejects invalid arguments.
   */
  @Test
  void rejectsInvalidArguments() {
    assertThrows(NullPointerException.class,
        () -> new ServiceLegacyTransportAdapter("id", null));
    assertThrows(IllegalArgumentException.class,
        () -> new ServiceLegacyTransportAdapter("  ", mock(Service.class)));
  }
}

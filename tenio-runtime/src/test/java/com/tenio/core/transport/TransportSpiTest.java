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

package com.tenio.core.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.transport.api.TransportProviderRegistry;
import com.tenio.core.transport.api.TransportProvider;
import com.tenio.core.transport.api.TransportServer;
import com.tenio.core.transport.capability.TransportCapabilities;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Exercises transport spi behavior through {@code registryFindsRegisteredProvider}, {@code
 * registryRejectsDuplicateProviderIds}, {@code registryReturnsProvidersInIdentifierOrder} and related scenarios.
 */
class TransportSpiTest {

    /**
     * Creates a test instance for JUnit.
     */
    TransportSpiTest() {
    }

  /**
   * Tests registry finds registered provider.
   */
  @Test
  void registryFindsRegisteredProvider() {
    var registry = new TransportProviderRegistry();
    TransportProvider provider = provider("test");

    registry.register(provider);

    assertTrue(registry.find("test").isPresent());
    assertEquals(provider, registry.find("test").orElseThrow());
  }

  /**
   * Tests registry rejects duplicate provider ids.
   */
  @Test
  void registryRejectsDuplicateProviderIds() {
    var registry = new TransportProviderRegistry();
    registry.register(provider("test"));

    assertThrows(IllegalArgumentException.class, () -> registry.register(provider("test")));
  }

  /**
   * Tests registry returns providers in identifier order.
   */
  @Test
  void registryReturnsProvidersInIdentifierOrder() {
    var registry = new TransportProviderRegistry();
    registry.register(provider("zeta"));
    registry.register(provider("alpha"));

    assertEquals("alpha", registry.providers().iterator().next().id());
  }

  /**
   * Tests registry returns empty for unknown or null id.
   */
  @Test
  void registryReturnsEmptyForUnknownOrNullId() {
    var registry = new TransportProviderRegistry();

    assertFalse(registry.find("missing").isPresent());
    assertFalse(registry.find(null).isPresent());
  }

  /**
   * Registry lookup normalizes a manually registered identifier consistently.
   */
  @Test
  void registryLookupUsesTheSameProviderIdNormalizationAsRegistration() {
    var registry = new TransportProviderRegistry();
    var fixture = provider("fixture");
    registry.register(fixture);
    assertSame(fixture, registry.find(" fixture ").orElseThrow());
    assertTrue(registry.find(" ").isEmpty());
  }

  /**
   * Tests server configuration is defensively copied.
   */
  @Test
  void serverConfigurationIsDefensivelyCopied() {
    var options = new HashMap<String, String>();
    options.put("backlog", "128");
    var config = new TransportServerConfig("127.0.0.1", 9000, options);
    options.put("backlog", "256");

    assertEquals("128", config.options().get("backlog"));
    assertThrows(UnsupportedOperationException.class,
        () -> config.options().put("other", "value"));
  }

  /**
   * Tests server configuration rejects invalid port.
   */
  @Test
  void serverConfigurationRejectsInvalidPort() {
    assertThrows(IllegalArgumentException.class,
        () -> new TransportServerConfig("127.0.0.1", 65536, Map.of()));
  }

  /**
   * Tests capabilities reject datagram payload without datagram support.
   */
  @Test
  void capabilitiesRejectDatagramPayloadWithoutDatagramSupport() {
    assertThrows(IllegalArgumentException.class, () -> new TransportCapabilities(
        true, false, false, false, false, true, false, 1200, 0, 0));
  }

  private TransportProvider provider(String id) {
    return new TransportProvider() {
      @Override
      public String id() {
        return id;
      }

      @Override
      public TransportCapabilities capabilities() {
        return TransportCapabilities.reliableOrdered(true);
      }

      @Override
      public TransportServer createServer(
          TransportServerConfig config) {
        throw new UnsupportedOperationException("Test provider does not create servers");
      }
    };
  }
}

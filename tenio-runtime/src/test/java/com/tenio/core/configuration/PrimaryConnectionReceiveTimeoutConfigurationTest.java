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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.configuration.define.CoreConfigurationType;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises primary receive timeout configuration behavior through {@code
 * embeddedDefaultsDisablePrimaryReceiveExpiryAndScheduling}, {@code
 * customXmlLoadsBothPrimaryReceiveTimeoutSettings}, {@code
 * omittedOptionalSettingsResolveToDisabledDefaults}.
 */
class PrimaryConnectionReceiveTimeoutConfigurationTest {

    /**
     * Creates a test instance for JUnit.
     */
    PrimaryConnectionReceiveTimeoutConfigurationTest() {
    }

  /**
   * Temporary directory supplied by JUnit.
   */
  @TempDir
  Path temporaryDirectory;

  /**
   * Tests embedded defaults disable primary receive expiry and scheduling.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void embeddedDefaultsDisablePrimaryReceiveExpiryAndScheduling() throws Exception {
    DefaultCoreConfiguration configuration = new DefaultCoreConfiguration();

    configuration.load(null);

    assertTrue(configuration.isDefined(
        CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS));
    assertTrue(configuration.isDefined(
        CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN));
    assertEquals(0, configuration.getInt(
        CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS));
    assertEquals(0, configuration.getInt(
        CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN));
  }

  /**
   * Tests custom xml loads both primary receive timeout settings.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void customXmlLoadsBothPrimaryReceiveTimeoutSettings() throws Exception {
    Path file = temporaryDirectory.resolve("keepalive.xml");
    Files.writeString(file, """
        <Server>
          <Network><Transports><Transport name="game" provider="nio-tcp" port="8032"/></Transports></Network>

          <Properties><Property name="profile">test</Property></Properties>
          <Configuration>
            <Properties>
              <Property name="primary-connection-receive-scan-interval-seconds">7</Property>
              <Property name="primary-connection-receive-timeout-seconds">45</Property>
            </Properties>
          </Configuration>
        </Server>
        """);
    DefaultCoreConfiguration configuration = new DefaultCoreConfiguration();

    configuration.load(file.toString());

    assertEquals(45, configuration.getInt(
        CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS));
    assertEquals(7, configuration.getInt(
        CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN));
  }

  /**
   * Tests omitted optional settings are absent for server to apply disabled defaults.
   *
   * @throws Exception if the fixture operation fails
   */
  @Test
  void omittedOptionalSettingsAreAbsentForServerToApplyDisabledDefaults() throws Exception {
    Path file = temporaryDirectory.resolve("existing.xml");
    Files.writeString(file, """
        <Server>
          <Network><Transports><Transport name="game" provider="nio-tcp" port="8032"/></Transports></Network>
          <Properties><Property name="profile">test</Property></Properties></Server>
        """);
    DefaultCoreConfiguration configuration = new DefaultCoreConfiguration();

    configuration.load(file.toString());

    assertEquals(0, configuration.getInt(
        CoreConfigurationType.PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS));
    assertEquals(0, configuration.getInt(
        CoreConfigurationType.INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN));
  }
}

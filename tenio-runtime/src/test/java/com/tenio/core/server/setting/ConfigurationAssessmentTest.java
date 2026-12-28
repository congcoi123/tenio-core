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

package com.tenio.core.server.setting;

import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.configuration.NamedDatagramPlan;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.configuration.define.ServerEvent;
import com.tenio.core.event.implement.EventManager;
import com.tenio.core.exception.ConfigurationException;
import com.tenio.core.exception.NotDefinedSubscribersException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Exercises configuration assessment behavior through {@code testNewInstanceCreatesNonNull}, {@code
 * testAssessPassesWhenKeepPlayerOffAndNoNetworkConfigs}, {@code testAssessThrowsWhenReconnectionSubscribersMissing}
 * and related scenarios.
 */
@DisplayName("Unit Test Cases For ConfigurationAssessment")
class ConfigurationAssessmentTest {

    /**
     * Creates a test instance for JUnit.
     */
    ConfigurationAssessmentTest() {
    }

  private EventManager eventManager;
  private CoreConfiguration configuration;

  /**
   * Prepares the fixtures used by each test.
   */
  @BeforeEach
  void setUp() {
    eventManager = mock(EventManager.class);
    configuration = mock(CoreConfiguration.class);
    when(configuration.hasNamedTransportPlan()).thenReturn(true);
  }

  /**
   * Tests newInstance creates a non-null assessment.
   */
  @Test
  @DisplayName("newInstance creates a non-null assessment")
  void testNewInstanceCreatesNonNull() {
    assertNotNull(ConfigurationAssessment.newInstance(eventManager, configuration));
  }

  /**
   * Tests assess passes when keep-player-on-disconnection is false and no network configs.
   */
  @Test
  @DisplayName("assess passes when keep-player-on-disconnection is false and no network configs")
  void testAssessPassesWhenKeepPlayerOffAndNoNetworkConfigs() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(false);
    when(configuration.configuredStreams()).thenReturn(Map.of());
    when(configuration.configuredDatagrams()).thenReturn(Map.of());

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertDoesNotThrow(assessment::assess);
  }

  /**
   * Tests assess throws NotDefinedSubscribersException when reconnection enabled but subscribers missing.
   */
  @Test
  @DisplayName("assess throws NotDefinedSubscribersException when reconnection enabled but subscribers missing")
  void testAssessThrowsWhenReconnectionSubscribersMissing() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(true);
    when(eventManager.hasSubscriber(ServerEvent.PLAYER_CONNECTION_RETRY))
        .thenReturn(false);
    when(eventManager.hasSubscriber(ServerEvent.PLAYER_CONNECTION_RESUMED)).thenReturn(false);

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertThrows(NotDefinedSubscribersException.class, assessment::assess);
  }

  /**
   * Tests assess passes when reconnection enabled and both subscribers defined.
   */
  @Test
  @DisplayName("assess passes when reconnection enabled and both subscribers defined")
  void testAssessPassesWhenReconnectionSubscribersDefined() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(true);
    when(eventManager.hasSubscriber(ServerEvent.PLAYER_CONNECTION_RETRY))
        .thenReturn(true);
    when(eventManager.hasSubscriber(ServerEvent.PLAYER_CONNECTION_RESUMED)).thenReturn(true);
    when(configuration.configuredStreams()).thenReturn(Map.of());
    when(configuration.configuredDatagrams()).thenReturn(Map.of());

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertDoesNotThrow(assessment::assess);
  }

  /**
   * Tests assess throws NotDefinedSubscribersException when Stream and Datagram configured but datagram subscribers missing.
   */
  @Test
  @DisplayName("assess throws NotDefinedSubscribersException when Stream and Datagram configured but datagram subscribers missing")
  void testAssessThrowsWhenStreamDatagramWithoutDatagramSubscribers() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(false);
    when(configuration.configuredStreams()).thenReturn(Map.of("test", mock(ConfiguredStreamListener.class)));
    when(configuration.configuredDatagrams()).thenReturn(Map.of("test", mock(NamedDatagramPlan.class)));
    when(eventManager.hasSubscriber(
        ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION)).thenReturn(false);
    when(eventManager.hasSubscriber(
        ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT)).thenReturn(false);

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertThrows(NotDefinedSubscribersException.class, assessment::assess);
  }

  /**
   * Tests assess passes when Stream and Datagram configured and datagram subscribers defined.
   */
  @Test
  @DisplayName("assess passes when Stream and Datagram configured and datagram subscribers defined")
  void testAssessPassesWhenStreamDatagramWithDatagramSubscribersDefined() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(false);
    when(configuration.configuredStreams()).thenReturn(Map.of("test", mock(ConfiguredStreamListener.class)));
    when(configuration.configuredDatagrams()).thenReturn(Map.of("test", mock(NamedDatagramPlan.class)));
    when(eventManager.hasSubscriber(
        ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION)).thenReturn(true);
    when(eventManager.hasSubscriber(
        ServerEvent.ACCESS_DATAGRAM_CHANNEL_REQUEST_VALIDATION_RESULT)).thenReturn(true);

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertDoesNotThrow(assessment::assess);
  }

  /**
   * Tests assess throws ConfigurationException when Datagram configured without Stream.
   */
  @Test
  @DisplayName("assess throws ConfigurationException when Datagram configured without Stream")
  void testAssessThrowsWhenDatagramWithoutStream() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(false);
    when(configuration.configuredStreams()).thenReturn(Map.of());
    when(configuration.configuredDatagrams()).thenReturn(Map.of("test", mock(NamedDatagramPlan.class)));

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertThrows(ConfigurationException.class, assessment::assess);
  }

  /**
   * Tests assess passes when only Stream is configured.
   */
  @Test
  @DisplayName("assess passes when only Stream is configured")
  void testAssessPassesWhenOnlyStreamConfigured() {
    when(configuration.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION))
        .thenReturn(false);
    when(configuration.configuredStreams()).thenReturn(Map.of("test", mock(ConfiguredStreamListener.class)));
    when(configuration.configuredDatagrams()).thenReturn(Map.of());

    var assessment = ConfigurationAssessment.newInstance(eventManager, configuration);
    assertDoesNotThrow(assessment::assess);
  }
}

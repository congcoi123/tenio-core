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

import com.tenio.common.configuration.CommonConfiguration;
import com.tenio.common.utility.XmlUtility;
import com.tenio.core.bootstrap.injector.ProfileSelection;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import java.util.HashMap;
import java.util.Map;
import org.w3c.dom.Node;
import org.w3c.dom.Element;

/**
 * Manages core configuration settings for the game server. This class handles loading and parsing
 * of configuration from XML files, providing access to various server settings and parameters.
 *
 * <p>Key features:
 *
 * <ul>
 *   <li>XML-based configuration loading
 *   <li>Support for custom configuration values
 *   <li>Integration with common configuration
 *   <li>Named listener and HTTP service configuration
 *   <li>Transport type configuration
 * </ul>
 *
 * @see CommonConfiguration
 * @see CoreConfigurationType
 */
public class CoreConfiguration extends CommonConfiguration {

  /**
   * Creates configuration storage for a Core configuration implementation.
   */
  public CoreConfiguration() {
    this.configuredStreams = Map.of();
    this.configuredDatagrams = Map.of();
    this.configuredMessages = Map.of();
  }

  /**
   * Allows application configurations to add their own properties.
   * The built-in configuration has no additional properties.
   *
   * @param extProperties application-defined properties
   */
  @Override
  protected void extend(Map<String, String> extProperties) {
    // No application-specific configuration in the built-in instance.
  }

  /** Clears shared settings and the published provider plans. */
  @Override
  public void clear() {
    super.clear();
    cluster = null;
    configuredStreams = Map.of();
    configuredDatagrams = Map.of();
    configuredMessages = Map.of();
    namedTransportPlan = false;
  }

  private ConfigurationSource startupSource;
  private Element cluster;

  /**
   * Returns a detached copy of the explicitly enabled peer configuration.
   * @return the enabled Cluster element or null for standalone startup
   * @since 2.0.0
   */
  public final Element clusterConfiguration() {
    return cluster == null ? null : (Element) cluster.cloneNode(true);
  }
  private Map<String, ConfiguredStreamListener> configuredStreams;
  private Map<String, NamedDatagramPlan> configuredDatagrams;
  private Map<String, ConfiguredMessageListener> configuredMessages;
  private boolean namedTransportPlan;

  /**
   * Returns the immutable validated Stream listener plans in XML declaration order.
   *
   * @return plans indexed by the exact configured listener names
   * @since 2.0.0
   */
  public final Map<String, ConfiguredStreamListener> configuredStreams() {
    return configuredStreams;
  }

  /**
   * Returns validated named Datagram endpoints and their Stream dependencies.
   * @return configured endpoints by name
   * @since 2.0.0
   */
  public final Map<String, NamedDatagramPlan> configuredDatagrams() {
    return configuredDatagrams;
  }

  /**
   * Returns the named reliable Message endpoints.
   * @return Message plans by name
   */
  public final Map<String, ConfiguredMessageListener> configuredMessages() {
    return configuredMessages;
  }

  /**
   * Reports whether the named plan has been loaded.
   *
   * @return true for a named provider plan
   * @since 2.0.0
   */
  public final boolean hasNamedTransportPlan() {
    return namedTransportPlan;
  }

  /**
   * Applies the prepared XML through the application's normal load override.
   *
   * @param file path to the configuration file
   * @param source configuration source and overrides
   * @throws Exception if the configuration cannot be loaded or startup fails
   */
  public final void loadPrepared(String file, ConfigurationSource source) throws Exception {
    startupSource = source;
    try {
      load(file);
    } finally {
      startupSource = null;
    }
  }

  /**
   * Reads file content and converts it to configuration values.
   *
   * @param file The {@link String} name of the configuration file and this file needs to be put in
   *     same folder with the application
   * @throws Exception some exceptions, which can be occurred when reading or parsing the file
   */
  @Override
  public void load(String file) throws Exception {
    var source = startupSource;
    if (source == null) {
      source = ConfigurationSource.read(file, getClass().getClassLoader());
    }
    if (isInfoEnabled()) {
      info("CONFIGURATION", source.description());
    }
    if (get(CoreConfigurationType.PROFILE) != null) {
      throw new IllegalArgumentException("Clear the existing configuration before loading a new named provider plan. "
          + "See docs/configuration-overrides.md.");
    }
    Node root = source.document().getDocumentElement();


    // Server Properties
    String configuredProfiles = null;
    var attrServerProperties = XmlUtility.getNodeList(root, "//Server/Properties/Property");
    for (int j = 0; j < attrServerProperties.getLength(); j++) {
      var dataNode = attrServerProperties.item(j);
      var paramName = dataNode.getAttributes().getNamedItem("name").getTextContent();
      if (CoreConfigurationType.PROFILE.getValue().equals(paramName)) {
        configuredProfiles = dataNode.getTextContent();
      }
      push(CoreConfigurationType.getByValue(paramName), dataNode.getTextContent());
    }

    // Validate the actual XML value; a reused configuration cannot retain a previous selection.
    if (configuredProfiles == null || !configuredProfiles.isBlank()) {
      ProfileSelection.parseRequired(configuredProfiles);
    }

    // Network Properties
    var attrNetworkProperties = XmlUtility.getNodeList(root, "//Server/Network/Properties/Property");
    for (int j = 0; j < attrNetworkProperties.getLength(); j++) {
      var dataNode = attrNetworkProperties.item(j);
      var paramName = dataNode.getAttributes().getNamedItem("name").getTextContent();
      push(CoreConfigurationType.getByValue(paramName), dataNode.getTextContent());
    }
    if (source.httpService() != null) {
      push(CoreConfigurationType.NETWORK_HTTP, source.httpService());
    }

    // Configured Properties
    var attrConfigurationProperties =
        XmlUtility.getNodeList(root, "//Server/Configuration/Properties/Property");
    for (int j = 0; j < attrConfigurationProperties.getLength(); j++) {
      var dataNode = attrConfigurationProperties.item(j);
      var paramName = dataNode.getAttributes().getNamedItem("name").getTextContent();
      push(CoreConfigurationType.getByValue(paramName), dataNode.getTextContent());
    }

    // Extension Properties
    var attrExtensionProperties =
        XmlUtility.getNodeList(root, "//Server/Extension/Properties/Property");
    var extProperties = new HashMap<String, String>();
    for (int j = 0; j < attrExtensionProperties.getLength(); j++) {
      var dataNode = attrExtensionProperties.item(j);
      var key = dataNode.getAttributes().getNamedItem("name").getTextContent();
      var value = dataNode.getTextContent();
      extProperties.put(key, value);
    }

    extend(extProperties);
    cluster = source.cluster();
    configuredStreams = source.streamListeners();
    configuredDatagrams = source.datagramListeners();
    configuredMessages = source.messageListeners();
    namedTransportPlan = source.hasNamedProviders();
  }

}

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

import com.tenio.common.configuration.Configuration;
import com.tenio.common.utility.XmlUtility;
import com.tenio.core.bootstrap.injector.ProfileSelection;
import com.tenio.core.configuration.constant.CoreConstant;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.xpath.XPathExpressionException;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * XML read once for bootstrap profile selection and runtime configuration.
 */
public final class ConfigurationSource {

    /**
     * Length of the command-line option prefix.
     */
    private static final int OPTION_PREFIX_LENGTH = 2;

    private final Document document;
    private final String description;
    private final String path;
    private final HttpServiceConfiguration httpService;
    private final Map<String, String> overrideFieldPaths;
    private final boolean namedProviders;
    private final Map<String, ConfiguredStreamListener> streamListeners;
    private final Map<String, NamedDatagramPlan> datagramListeners;
    private final Map<String, ConfiguredMessageListener> messageListeners;

    private ConfigurationSource(Document document, String description, String path,
                                Map<String, String> overrides, ClassLoader loader) throws XPathExpressionException {
        this.document = document;
        this.path = path;
        var remaining = new LinkedHashMap<>(overrides);
        var providers = NamedTransportConfiguration.prepare(document.getDocumentElement(), remaining, loader);
        namedProviders = !providers.summary().isEmpty();
        httpService = providers.httpService();
        streamListeners = providers.streamListeners();
        datagramListeners = providers.datagramListeners();
        messageListeners = providers.messageListeners();
        this.description = !namedProviders ? description
                : description + "\n" + providers.summary();
        var fieldPaths = new LinkedHashMap<>(providers.paths());
        if (!remaining.isEmpty()) {
            fieldPaths.putAll(ConfigurationOverrides.apply(document.getDocumentElement(), remaining));
        }
        overrideFieldPaths = Map.copyOf(fieldPaths);
    }

    /**
     * Reads XML without configuration overrides.
     *
     * @param path   optional XML file path
     * @param loader class loader for the bundled XML
     * @return the selected XML configuration
     * @throws Exception if the XML cannot be loaded
     */
    public static ConfigurationSource read(String path, ClassLoader loader) throws Exception {
        return read(path, loader, Map.of());
    }

    /**
     * Prepares XML with override keys supplied by an embedding application.
     *
     * @param path      optional XML file path
     * @param loader    class loader for the bundled XML
     * @param overrides keys and values without the command-line prefix
     * @return the effective configuration
     * @throws Exception if the XML or overrides are invalid
     */
    public static ConfigurationSource read(String path, ClassLoader loader,
                                           Map<String, String> overrides) throws Exception {
        if (path != null && new File(path).exists()) {
            return new ConfigurationSource(XmlUtility.parseFile(new File(path)),
                    "The external configuration file: " + path, path, overrides, loader);
        }
        try (var stream = loader.getResourceAsStream(CoreConstant.DEFAULT_CONFIGURATION_FILE)) {
            return new ConfigurationSource(XmlUtility.parseStream(stream),
                    "The external configuration file is not found, use the default: "
                            + CoreConstant.DEFAULT_CONFIGURATION_FILE, path, overrides, loader);
        }
    }

    /**
     * Reads the selected XML and applies overrides before TenIO selects startup profiles.
     *
     * @param arguments optional leading XML path and options in the form {@code --key=value}
     * @param loader    class loader for the bundled XML
     * @return the effective configuration
     * @throws Exception if the arguments or XML are invalid
     */
    public static ConfigurationSource readArguments(String[] arguments, ClassLoader loader)
            throws Exception {
        String path = null;
        var overrides = new LinkedHashMap<String, String>();
        if (arguments != null) {
            for (int i = 0; i < arguments.length; i++) {
                String argument = arguments[i];
                if (i == 0 && !argument.startsWith("-")) {
                    path = argument;
                    continue;
                }
                int separator = argument.indexOf('=');
                if (!argument.startsWith("--") || separator <= OPTION_PREFIX_LENGTH) {
                    throw new IllegalArgumentException(
                            "Expected TenIO argument " + (i + 1) + " in the form --key=value");
                }
                String key = argument.substring(OPTION_PREFIX_LENGTH, separator);
                String value = argument.substring(separator + 1);
                if ("config".equals(key)) {
                    if (path != null) {
                        throw new IllegalArgumentException("Specify the TenIO configuration file only once");
                    }
                    if (value.isBlank() || !Files.isRegularFile(Path.of(value))) {
                        throw new IllegalArgumentException(
                                "TenIO configuration file does not exist: " + value);
                    }
                    path = value;
                } else {
                    overrides.put(key, value);
                }
            }
        }
        return read(path, loader, overrides);
    }

    /**
     * Returns the profile selection from the effective XML.
     *
     * @return the selected profile names
     * @throws XPathExpressionException if the XML query fails
     */
    public Set<String> profiles() throws XPathExpressionException {
        var profiles = XmlUtility.getNodeList(document, "//Server/Properties/Property[@name='"
                + CoreConfigurationType.PROFILE.getValue() + "']");
        int count = profiles.getLength();
        String value = count == 0 ? null : profiles.item(count - 1).getTextContent();
        return value != null && value.isBlank() ? Set.of() : ProfileSelection.parseRequired(value);
    }

    /**
     * Returns the original file argument.
     *
     * @return the supplied path, or null when no path was supplied
     */
    public String path() {
        return path;
    }

    /**
     * Indicates whether startup supplied configuration overrides.
     *
     * @return true when overrides were supplied
     */
    public boolean hasOverrides() {
        return !overrideFieldPaths.isEmpty();
    }

    /**
     * Labels overridden fields in the human-readable startup log.
     *
     * @param configuration the rendered configuration
     * @return the startup log text
     */
    public String formatStartupLog(String configuration) {
        return hasOverrides() ? ConfigurationLog.format(configuration, overrideFieldPaths) : configuration;
    }

    /**
     * Returns the immutable Stream listener plans resolved before bootstrap, in declaration order.
     *
     * @return plans indexed by unique configured listener name
     * @since 2.0.0
     */
    public Map<String, ConfiguredStreamListener> streamListeners() {
        return streamListeners;
    }

    /**
     * Retrieves the validated Datagram listener plan and exact named reliable dependencies.
     * @return configured listener, or empty
     * @since 2.0.0
     */
    public Map<String, NamedDatagramPlan> datagramListeners() {
        return datagramListeners;
    }

    /**
     * Returns validated reliable Message endpoint plans.
     * @return Message plans by name
     */
    public Map<String, ConfiguredMessageListener> messageListeners() {
        return messageListeners;
    }

    /**
     * Indicates whether XML declared the named provider schema.
     * @return true for named configuration, even when every listener is disabled
     * @since 2.0.0
     */
    public boolean hasNamedProviders() {
        return namedProviders;
    }

    HttpServiceConfiguration httpService() {
        return httpService;
    }

    Element cluster() {
        var elements = document.getElementsByTagName("Cluster");
        if (elements.getLength() == 0) {
            return null;
        }
        var element = (Element) elements.item(0);
        if (elements.getLength() != 1 || element.getParentNode() != document.getDocumentElement()) {
            throw new IllegalArgumentException("Expected a single Server/Cluster. See docs/cluster.md.");
        }
        return switch (element.getAttribute("enabled")) {
            case "false" -> null;
            case "true" -> element;
            default -> throw new IllegalArgumentException("Cluster enabled must be true or false. See docs/cluster.md.");
        };
    }

    /**
     * Renders the known startup settings without serializing application configuration.
     *
     * @param configuration loaded configuration
     * @param source prepared source with override labels, or null
     * @return startup diagnostic text
     * @since 2.0.0
     */
    public static String startupLog(Configuration configuration, ConfigurationSource source) {
        String projected = ConfigurationLog.project(configuration);
        return source == null ? projected : source.formatStartupLog(projected);
    }

    Document document() {
        return document;
    }

    String description() {
        return description;
    }
}

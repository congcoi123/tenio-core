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

import com.tenio.common.utility.XmlUtility;
import com.tenio.core.configuration.define.CoreConfigurationType;
import java.util.HashMap;
import java.util.Map;
import javax.xml.xpath.XPathExpressionException;
import org.w3c.dom.Element;

/**
 * Applies launcher overrides to the same XML used by bootstrap and runtime configuration.
 */
final class ConfigurationOverrides {

    /**
     * XML container for named settings.
     */
    private static final String PROPERTIES_ELEMENT = "Properties";

    /**
     * XML element for an individual stored property.
     */
    private static final String PROPERTY_ELEMENT = "Property";

    /**
     * XML attribute holding the setting name.
     */
    private static final String NAME_ATTRIBUTE = "name";

    /**
     * Prefix identifying application extension configuration overrides.
     */
    private static final String EXTENSION_PREFIX = "extension.";
    /**
     * XPath expression selecting named scalar settings eligible for overrides.
     */
    private static final String SCALAR_NODES = "Properties/Property | Network/Properties/Property"
            + " | Configuration/Properties/Property";

    private ConfigurationOverrides() {
    }

    static Map<String, String> apply(Element server, Map<String, String> overrides)
            throws XPathExpressionException {
        if (!"Server".equals(server.getTagName())) {
            throw new IllegalArgumentException("Expected a <Server> configuration root");
        }
        var fieldPaths = new HashMap<String, String>();
        overrides.keySet().forEach(key -> fieldPaths.put(key, ""));
        for (var entry : overrides.entrySet()) {
            var key = entry.getKey();
            var value = entry.getValue();
            if (key.startsWith(EXTENSION_PREFIX)) {
                var name = key.substring(EXTENSION_PREFIX.length());
                if (name.isBlank()) {
                    throw invalid(key, "an extension property name is required");
                }
                if (!replaceNamedValues(server, "Extension/Properties/Property", name, value)) {
                    addNamedValue(section(server, "Extension", PROPERTIES_ELEMENT), PROPERTY_ELEMENT, name, value);
                }
            } else {
                var type = applyScalar(server, key, value);
                if (type != null) {
                    fieldPaths.put(key, "/" + type.name());
                }
            }
        }
        return fieldPaths;
    }

    private static Enum<?> applyScalar(Element server, String key, String value)
            throws XPathExpressionException {
        var type = CoreConfigurationType.getByValue(key);
        if (replaceNamedValues(server, SCALAR_NODES, key, value)) {
            return type;
        }
        if (type == null) {
            throw invalid(key, "unknown setting. Use extension.<name> for application properties");
        }
        switch (type) {
            case PROFILE, SERVER_NAME, SERVER_ID, SERVER_ADDRESS,
                 SERVER_VERSION_CODE, SERVER_VERSION_NAME ->
                    addNamedValue(section(server, PROPERTIES_ELEMENT), PROPERTY_ELEMENT, key, value);
            case NETWORK_PROP_PACKET_COMPRESSION_THRESHOLD_BYTES, NETWORK_PROP_MAX_CONNECTIONS_PER_IP,
                    NETWORK_PROP_MAX_STREAM_FRAME_BYTES, NETWORK_PROP_MAX_DECODED_PACKET_BYTES,
                    NETWORK_PROP_REQUIRE_BOUNDED_TRANSFORMS ->
                    addNamedValue(section(server, "Network", PROPERTIES_ELEMENT), PROPERTY_ELEMENT, key, value);
            default -> addNamedValue(section(server, "Configuration", PROPERTIES_ELEMENT), PROPERTY_ELEMENT, key, value);
        }
        return type;
    }

    private static boolean replaceNamedValues(Element root, String xpath, String key, String value)
            throws XPathExpressionException {
        var nodes = XmlUtility.getNodeList(root, xpath);
        boolean found = false;
        for (int i = 0; i < nodes.getLength(); i++) {
            var entry = (Element) nodes.item(i);
            if (entry.getAttribute(NAME_ATTRIBUTE).equals(key)) {
                entry.setTextContent(value);
                found = true;
            }
        }
        return found;
    }

    private static void addNamedValue(Element root, String tag, String key, String value) {
        var entry = append(root, tag);
        entry.setAttribute(NAME_ATTRIBUTE, key);
        entry.setTextContent(value);
    }

    private static Element section(Element root, String... names) throws XPathExpressionException {
        for (var name : names) {
            var nodes = XmlUtility.getNodeList(root, name);
            root = nodes.getLength() == 0 ? append(root, name) : (Element) nodes.item(0);
        }
        return root;
    }

    private static Element append(Element parent, String tag) {
        var element = parent.getOwnerDocument().createElement(tag);
        parent.appendChild(element);
        return element;
    }

    private static IllegalArgumentException invalid(String key, String reason) {
        return new IllegalArgumentException("Invalid TenIO option --" + key + ": " + reason);
    }
}

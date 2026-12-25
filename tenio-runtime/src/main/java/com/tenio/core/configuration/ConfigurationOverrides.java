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
import com.tenio.core.configuration.legacy.LegacyProviderConfigurationType;
import com.tenio.core.network.configuration.SocketConfigurationType;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.xpath.XPathExpressionException;
import org.w3c.dom.Element;

/**
 * Applies launcher overrides to the same XML used by bootstrap and runtime configuration.
 */
final class ConfigurationOverrides {

    private static final String EXTENSION_PREFIX = "extension.";
    private static final String SOCKET_PREFIX = "socket.";
    private static final Set<String> SOCKET_FIELDS =
            Set.of("port", "name", "type", "cache-size", "enabled");
    private static final String SCALAR_NODES = "Properties/Property | Network/Properties/Property"
            + " | Configuration/Properties/Property | Configuration/Workers/Worker";

    private ConfigurationOverrides() {
    }

    static Map<String, String> apply(Element server, Map<String, String> overrides)
            throws XPathExpressionException {
        if (!"Server".equals(server.getTagName())) {
            throw new IllegalArgumentException("Expected a <Server> configuration root");
        }
        var fieldPaths = new HashMap<String, String>();
        overrides.keySet().forEach(key -> fieldPaths.put(key, ""));
        var sockets = new EnumMap<SocketConfigurationType, Map<String, String>>(SocketConfigurationType.class);
        for (var entry : overrides.entrySet()) {
            var key = entry.getKey();
            var value = entry.getValue();
            if (key.startsWith(SOCKET_PREFIX)) {
                collectSocketOverride(sockets, key, value);
            } else if (key.startsWith(EXTENSION_PREFIX)) {
                var name = key.substring(EXTENSION_PREFIX.length());
                if (name.isBlank()) {
                    throw invalid(key, "an extension property name is required");
                }
                if (!replaceNamedValues(server, "Extension/Properties/Property", name, value)) {
                    addNamedValue(section(server, "Extension", "Properties"), "Property", name, value);
                }
            } else {
                var type = applyScalar(server, key, value);
                if (type != null) {
                    fieldPaths.put(key, "/" + type.name());
                }
            }
        }
        if (!sockets.isEmpty()) {
            applySockets(server, sockets, fieldPaths);
        }
        return fieldPaths;
    }

    private static Enum<?> applyScalar(Element server, String key, String value)
            throws XPathExpressionException {
        var legacy = LegacyProviderConfigurationType.getByValue(key);
        if (legacy != null) {
            if (!replaceNamedValues(server, SCALAR_NODES, key, value)) {
                switch (legacy) {
                    case WORKER_SOCKET_READER, WORKER_SOCKET_WRITER,
                         WORKER_WEBSOCKET_PRODUCER, WORKER_WEBSOCKET_CONSUMER ->
                            addNamedValue(section(server, "Configuration", "Workers"), "Worker", key, value);
                    default -> addNamedValue(section(server, "Network", "Properties"), "Property", key, value);
                }
            }
            return legacy;
        }
        var type = CoreConfigurationType.getByValue(key);
        if (type == CoreConfigurationType.NETWORK_TCP || type == CoreConfigurationType.NETWORK_UDP
                || type == CoreConfigurationType.NETWORK_WEBSOCKET
                || type == CoreConfigurationType.NETWORK_HTTP) {
            throw invalid(key, "use socket.<transport>.<field> for socket configuration");
        }
        if (replaceNamedValues(server, SCALAR_NODES, key, value)) {
            return type;
        }
        if (type == null) {
            throw invalid(key, "unknown setting. Use extension.<name> for application properties");
        }
        switch (type) {
            case PROFILE, SERVER_NAME, SERVER_ID, SERVER_ADDRESS,
                 SERVER_VERSION_CODE, SERVER_VERSION_NAME ->
                    addNamedValue(section(server, "Properties"), "Property", key, value);
            case WORKER_PROCESSOR ->
                    addNamedValue(section(server, "Configuration", "Workers"), "Worker", key, value);
            case NETWORK_PROP_PACKET_COMPRESSION_THRESHOLD_BYTES, NETWORK_PROP_MAX_CONNECTIONS_PER_IP ->
                    addNamedValue(section(server, "Network", "Properties"), "Property", key, value);
            default -> addNamedValue(section(server, "Configuration", "Properties"), "Property", key, value);
        }
        return type;
    }

    private static boolean replaceNamedValues(Element root, String xpath, String key, String value)
            throws XPathExpressionException {
        var nodes = XmlUtility.getNodeList(root, xpath);
        boolean found = false;
        for (int i = 0; i < nodes.getLength(); i++) {
            var entry = (Element) nodes.item(i);
            if (entry.getAttribute("name").equals(key)) {
                entry.setTextContent(value);
                found = true;
            }
        }
        return found;
    }

    private static void addNamedValue(Element root, String tag, String key, String value) {
        var entry = append(root, tag);
        entry.setAttribute("name", key);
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

    private static void collectSocketOverride(Map<SocketConfigurationType, Map<String, String>> sockets,
                                              String key, String value) {
        var parts = key.split("[.]", -1);
        if (parts.length != 3 || !SOCKET_FIELDS.contains(parts[2])) {
            throw invalid(key, "expected socket.<transport>.<port|name|type|cache-size|enabled>");
        }
        var transport = transport(parts[1], key);
        sockets.computeIfAbsent(transport, ignored -> new HashMap<>()).put(parts[2], value);
    }

    private static void applySockets(Element server, Map<SocketConfigurationType, Map<String, String>> overrides, Map<String, String> fieldPaths)
            throws XPathExpressionException {
        var existing = new EnumMap<SocketConfigurationType, List<Element>>(SocketConfigurationType.class);
        var nodes = XmlUtility.getNodeList(server, "Network/Sockets/Port");
        for (int i = 0; i < nodes.getLength(); i++) {
            var port = (Element) nodes.item(i);
            var type = SocketConfigurationType.getByValue(port.getAttribute("type"));
            if (type != null && type != SocketConfigurationType.UNKNOWN) {
                existing.computeIfAbsent(type, ignored -> new ArrayList<>()).add(port);
            }
        }

        var types = EnumSet.noneOf(SocketConfigurationType.class);
        types.addAll(existing.keySet());
        types.addAll(overrides.keySet());
        var targets = EnumSet.noneOf(SocketConfigurationType.class);
        for (var type : types) {
            var fields = overrides.getOrDefault(type, Map.of());
            if (socketEnabled(type, fields) && !targets.add(socketType(type, fields))) {
                throw invalid("socket." + type.getValue() + ".type",
                        "multiple sockets select the same transport");
            }
        }
        for (var edit : overrides.entrySet()) {
            var type = edit.getKey();
            var fields = edit.getValue();
            var ports = existing.getOrDefault(type, List.of());
            if (!socketEnabled(type, fields)) {
                ports.forEach(port -> port.getParentNode().removeChild(port));
                continue;
            }

            var targetType = socketType(type, fields);
            var prefix = "socket." + type.getValue() + ".";
            Element port;
            if (ports.isEmpty()) {
                if (!fields.containsKey("port")) {
                    throw invalid(prefix + "port", "a port is required to add an XML socket");
                }
                port = append(section(server, "Network", "Sockets"), "Port");
                port.setAttribute("name", type.getValue());
            } else {
                port = ports.getFirst();
                if (type != targetType) {
                    for (int i = 1; i < ports.size(); i++) {
                        ports.get(i).getParentNode().removeChild(ports.get(i));
                    }
                }
            }
            port.setAttribute("type", targetType.getValue());
            if (fields.containsKey("name")) {
                port.setAttribute("name", fields.get("name"));
            }
            if (fields.containsKey("port")) {
                port.setTextContent(integer(fields.get("port"), prefix + "port", 0, 65_535));
            }
            if (fields.containsKey("cache-size")) {
                port.setAttribute("cacheSize", integer(fields.get("cache-size"), prefix + "cache-size",
                        1, Integer.MAX_VALUE));
            }
            var socketKey = switch (targetType) {
                case TCP -> CoreConfigurationType.NETWORK_TCP;
                case UDP -> CoreConfigurationType.NETWORK_UDP;
                case WEB_SOCKET -> CoreConfigurationType.NETWORK_WEBSOCKET;
                case HTTP -> CoreConfigurationType.NETWORK_HTTP;
                case UNKNOWN -> throw new IllegalStateException("Unknown socket transport");
            };
            for (var field : fields.keySet()) {
                if (!"enabled".equals(field)) {
                    var fieldName = "cache-size".equals(field) ? "cacheSize" : field;
                    fieldPaths.put(prefix + field, "/" + socketKey.name() + "/" + fieldName);
                }
            }
        }
    }

    private static boolean socketEnabled(SocketConfigurationType type, Map<String, String> fields) {
        return switch (fields.getOrDefault("enabled", "true")) {
            case "true" -> true;
            case "false" -> false;
            default -> throw invalid("socket." + type.getValue() + ".enabled", "expected true or false");
        };
    }

    private static SocketConfigurationType socketType(SocketConfigurationType type, Map<String, String> fields) {
        return transport(fields.getOrDefault("type", type.getValue()),
                "socket." + type.getValue() + ".type");
    }

    private static SocketConfigurationType transport(String value, String key) {
        var type = SocketConfigurationType.getByValue(value);
        if (type == null || type == SocketConfigurationType.UNKNOWN) {
            throw invalid(key, "expected tcp, udp, websocket or http");
        }
        return type;
    }

    private static String integer(String value, String key, int min, int max) {
        try {
            int number = Integer.parseInt(value);
            if (number >= min && number <= max) {
                return Integer.toString(number);
            }
        } catch (NumberFormatException ignored) {
            // Report the option and its accepted range without exposing the supplied value.
        }
        throw invalid(key, "expected an integer between " + min + " and " + max);
    }

    private static IllegalArgumentException invalid(String key, String reason) {
        return new IllegalArgumentException("Invalid TenIO option --" + key + ": " + reason);
    }
}

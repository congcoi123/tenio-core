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

import com.tenio.core.transport.api.DatagramListenerProvider;
import com.tenio.core.transport.api.DatagramListenerProviders;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.api.TransportRegistry;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.api.MessageListenerProvider;
import com.tenio.core.transport.api.MessageListenerProviders;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TcpTransportSelection;
import com.tenio.core.transport.configuration.TransportConfigurationSchema;
import com.tenio.core.transport.configuration.TransportConfigurationSchemas;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.Set;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Resolves named provider declarations into the existing, verified runtime startup plan.
 * This boundary deliberately rejects combinations the current engines cannot start safely.
 *
 * @since 2.0.0
 */
final class NamedTransportConfiguration {

  private static final String MANUAL = " See configuration.example.xml and "
      + "docs/configuration-overrides.md. Example: "
      + "<Transport name=\"tcp\" provider=\"nio-tcp\" port=\"8032\"/>.";
  private static final Set<String> RETIRED_WORKER_OPTIONS = Set.of("socket-reader", "socket-writer");
  // Temporary lowering into the existing startup bindings. These are not provider schemas;
  // the discoverable provider owns its accepted options, defaults and validation.
  private static final Map<String, String> STARTUP_TYPES = Map.of(
      "jetty-http", "http");
  private static final Map<String, String> NIO_OPTIONS = Map.of(
      "acceptor-buffer-size", "socket-acceptor-buffer-size",
      "reader-buffer-size", "socket-reader-buffer-size",
      "writer-buffer-size", "socket-writer-buffer-size");
  private static final Map<String, String> WS_OPTIONS = Map.of(
      "producer-workers", "websocket-producer", "consumer-workers", "websocket-consumer",
      "sender-buffer-size", "websocket-sender-buffer-size",
      "receiver-buffer-size", "websocket-receiver-buffer-size", "ssl", "websocket-using-ssl");
  private static final Set<String> SHARED_KEYS = Set.of(
      "packet-compression-threshold-bytes", "max-connections-per-ip");
  private static final Map<String, String> SERVER_DEFAULTS = Map.of(
      "profile", "default,metrics", "server-name", "Game Server", "server-id", "game-server",
      "server-address", "127.0.0.1", "version-code", "1", "version-name", "1.0");
  private static final Map<String, String> NETWORK_DEFAULTS = Map.of(
      "packet-compression-threshold-bytes", "10240", "max-connections-per-ip", "10");
  private static final Map<String, String> QUEUE_RUNTIME_KEYS = Map.of(
      "max-connection-request-queue-size", "max-session-request-queue-size",
      "max-connection-response-queue-size", "max-session-response-queue-size",
      "slow-consuming-warning-connection-request-threshold", "slow-consuming-warning-session-request-threshold",
      "slow-consuming-warning-connection-response-threshold", "slow-consuming-warning-session-response-threshold");
  private static final Map<String, String> GENERAL_DEFAULTS = Map.ofEntries(
      Map.entry("max-connection-request-queue-size", "100"),
      Map.entry("max-connection-response-queue-size", "100"),
      Map.entry("slow-consuming-warning-connection-request-threshold", "10"),
      Map.entry("slow-consuming-warning-connection-response-threshold", "10"),
      Map.entry("keep-player-on-disconnection", "false"),
      Map.entry("max-number-players", "1000"), Map.entry("max-number-rooms", "1000"),
      Map.entry("max-player-idle-time", "180"),
      Map.entry("main-connection-keepalive-scan-interval", "0"),
      Map.entry("main-connection-keepalive-timeout-seconds", "0"));

  private NamedTransportConfiguration() {
  }

  /**
   * Contains safe diagnostic information, not arbitrary application properties.
   *
   * @param paths named override keys and their existing runtime log paths
   * @param summary effective provider settings and all defaults applied
   * @param primaryStream validated named reliable stream listener, if declared
   * @param datagramListener validated connectionless endpoint, if declared
   * @param messageListener validated reliable message endpoint, if declared
   * @since 2.0.0
   */
  record Result(Map<String, String> paths, String summary, Optional<ConfiguredStreamListener> primaryStream,
      Optional<ConfiguredDatagramListener> datagramListener, Optional<ConfiguredMessageListener> messageListener) {
  }

  /**
   * Validates and lowers the named schema before runtime initialization.
   * Older fixture files still use the existing path during the migration.
   *
   * @param server XML root
   * @param overrides mutable remaining program arguments
   * @param loader application class loader for transport schema discovery
   * @return applied override paths and safe startup diagnostics
   */
  static Result prepare(Element server, Map<String, String> overrides, ClassLoader loader) {
    var network = section(server, "Network", false);
    var transports = network == null ? null : section(network, "Transports", false);
    var services = section(server, "Services", false);
    boolean versioned = server.hasAttribute("schemaVersion");
    if (versioned && !"2".equals(server.getAttribute("schemaVersion"))) {
      throw invalid("Server.schemaVersion", "expected 2");
    }
    if (!versioned && transports == null && services == null) {
      if (network != null) {
        requireChildren(network, Set.of("Sockets", "Properties"));
      }
      for (String key : overrides.keySet()) {
        if (key.startsWith("transport.") || key.startsWith("service.")) {
          throw invalid(key, "declare the named provider in XML first");
        }
      }
      return new Result(Map.of(), "", Optional.empty(), Optional.empty(), Optional.empty());
    }
    if (!"Server".equals(server.getTagName()) || network == null || transports == null
        || section(network, "Sockets", false) != null) {
      throw invalid("Network/Transports", "use named transports, not mixed Sockets and Transports");
    }

    requireChildren(server, Set.of("Properties", "Network", "Services", "Configuration", "Extension"));
    requireChildren(network, Set.of("Transports", "Properties"));
    for (String key : overrides.keySet()) {
      if (key.startsWith("socket.") || NIO_OPTIONS.containsValue(key) || RETIRED_WORKER_OPTIONS.contains(key)
          || WS_OPTIONS.containsValue(key) || "tcp-transport-selection".equals(key)) {
        throw invalid(key, "use transport.<name>.property.<option> or transport.<name>.port; "
            + "staged selection is limited to the separate experimental fixture");
      }
      if (!key.startsWith("transport.") && !key.startsWith("service.")
          && !key.startsWith("extension.") && !SERVER_DEFAULTS.containsKey(key)
          && !NETWORK_DEFAULTS.containsKey(key) && !GENERAL_DEFAULTS.containsKey(key)
          && !"processor".equals(key)) {
        throw invalid(key, "unknown setting; use the documented configuration keys");
      }
      if ("extension.".equals(key)) {
        throw invalid(key, "expected an application extension property name");
      }
    }
    var defaults = new ArrayList<String>();
    var lines = new ArrayList<String>();
    var paths = new LinkedHashMap<String, String>();
    var serverProperties = section(server, "Properties", true);
    Map<String, String> sharedServer = resolve(serverProperties, "Property", SERVER_DEFAULTS,
        SERVER_DEFAULTS.keySet(), overrides, defaults, "Server");
    String address = sharedServer.get("server-address");
    if (address.isBlank() || address.chars().anyMatch(Character::isWhitespace)) {
      throw invalid("Server.server-address", "expected a non-blank bind address");
    }
    integer("Server.version-code", sharedServer.get("version-code"), 0);
    String profile = sharedServer.get("profile");
    if (!profile.isBlank() && Arrays.stream(profile.split(","))
        .noneMatch(value -> !value.isBlank())) {
      throw invalid("Server.profile", "use comma-separated names or an empty profile");
    }
    for (String key : List.of("server-name", "server-id", "version-name")) {
      if (sharedServer.get(key).isBlank()) {
        throw invalid("Server." + key, "expected a non-blank value");
      }
    }

    var networkProperties = section(network, "Properties", true);
    var shared = resolve(networkProperties, "Property", NETWORK_DEFAULTS, SHARED_KEYS,
        overrides, defaults, "Network");
    integer("Network.max-connections-per-ip", shared.get("max-connections-per-ip"), 1);
    integer("Network.packet-compression-threshold-bytes",
        shared.get("packet-compression-threshold-bytes"), Integer.MIN_VALUE);
    var configuration = section(server, "Configuration", true);
    requireChildren(configuration, Set.of("Workers", "Properties"));
    var workers = section(configuration, "Workers", true);
    var general = section(configuration, "Properties", true);
    var processor = resolve(workers, "Worker", Map.of("processor", "1"),
        Set.of("processor"), overrides, defaults, "Configuration.Workers");
    integer("Configuration.processor", processor.get("processor"), 1);
    var settings = resolve(general, "Property", GENERAL_DEFAULTS, GENERAL_DEFAULTS.keySet(),
        overrides, defaults, "Configuration");
    for (var entry : settings.entrySet()) {
      if ("keep-player-on-disconnection".equals(entry.getKey())) {
        bool("Configuration." + entry.getKey(), entry.getValue());
      } else {
        integer("Configuration." + entry.getKey(), entry.getValue(),
            Set.of("max-number-players", "max-number-rooms").contains(entry.getKey()) ? 1 : 0);
      }
    }

    // The public names describe connection-owned queues. Keep the existing
    // runtime storage keys until the internal configuration migration completes.
    for (Element node : children(general)) {
      String key = node.getAttribute("name");
      if (QUEUE_RUNTIME_KEYS.containsKey(key)) {
        String runtime = QUEUE_RUNTIME_KEYS.get(key);
        node.setAttribute("name", runtime);
        if (overrides.remove(key) != null) {
          paths.put(key, "/PROP_" + runtime.replace('-', '_').toUpperCase(Locale.ROOT));
        }
      }
    }

    Map<String, TransportConfigurationSchema> schemas;
    TransportRegistry factories;
    Map<String, DatagramListenerProvider> datagramFactories;
    Map<String, MessageListenerProvider> messageFactories;
    try {
      schemas = TransportConfigurationSchemas.discover(loader);
      factories = TransportProviders.discover(loader);
      datagramFactories = DatagramListenerProviders.discover(loader);
      messageFactories = MessageListenerProviders.discover(loader);
    } catch (IllegalArgumentException | ServiceConfigurationError failure) {
      throw invalid("Network.Transports", "could not discover provider schemas: " + failure.getMessage());
    }
    var named = new LinkedHashMap<String, Endpoint>();
    readEndpoints(transports, false, named, schemas, factories, datagramFactories, messageFactories);
    if (services != null) {
      readEndpoints(services, true, named, schemas, factories, datagramFactories, messageFactories);
    }
    applyOverrides(named, overrides, paths);

    var byProvider = new HashMap<String, Endpoint>();
    var streamPorts = new HashSet<Integer>();
    var datagramPorts = new HashSet<Integer>();
    ConfiguredStreamListener primaryStream = null;
    Endpoint datagramEndpoint = null;
    ConfiguredMessageListener messageListener = null;
    for (Endpoint endpoint : named.values()) {
      endpoint.validate(address, defaults);
      if (!endpoint.enabled) {
        lines.add(endpoint.name + " (" + endpoint.provider + "): disabled");
        continue;
      }
      if (endpoint.type() == null) {
        throw invalid(endpoint.name + ".provider",
            "schema found but no runtime lifecycle binding is installed for " + endpoint.provider);
      }
      if (endpoint.datagramProvider != null) {
        if (datagramEndpoint != null) {
          throw invalid(endpoint.name, "only one active connectionless endpoint is supported");
        }
        datagramEndpoint = endpoint;
      }
      if (endpoint.messageProvider != null) {
        if (messageListener != null) {
          throw invalid(endpoint.name, "only one active reliable message listener is supported");
        }
        try {
          messageListener = new ConfiguredMessageListener(endpoint.messageProvider,
              new TransportServerConfig(address, endpoint.port, endpoint.options));
        } catch (IllegalArgumentException failure) {
          throw invalid(endpoint.name, failure.getMessage());
        }
      }
      if (endpoint.streamProvider != null) {
        if (primaryStream != null) {
          throw invalid(endpoint.name, "only one active primary reliable stream is supported");
        }
        if (!endpoint.options.containsKey("max-connections")) {
          defaults.add(endpoint.name + ".max-connections=" + ConfiguredStreamListener.DEFAULT_CONNECTIONS);
        }
        int capacity = integer(endpoint.name + ".max-connections",
            endpoint.options.getOrDefault("max-connections",
                Integer.toString(ConfiguredStreamListener.DEFAULT_CONNECTIONS)), 1);
        try {
          var providerOptions = new LinkedHashMap<>(endpoint.options);
          // Admission is owned by the shared runtime route, not native socket IO.
          providerOptions.remove("max-connections");
          primaryStream = new ConfiguredStreamListener(endpoint.streamProvider,
              new TransportServerConfig(address, endpoint.port, providerOptions), capacity);
        } catch (IllegalArgumentException failure) {
          throw invalid(endpoint.name, failure.getMessage());
        }
      }
      if (byProvider.putIfAbsent(endpoint.provider, endpoint) != null) {
        throw invalid(endpoint.name, "only one active " + endpoint.provider
            + " is supported in this runtime");
      }
      if (endpoint.datagramPort() && !datagramPorts.add(endpoint.port)) {
        throw invalid(endpoint.name + ".port", "datagram listener ports must not conflict");
      }
      if (!endpoint.datagramPort() && !streamPorts.add(endpoint.port)) {
        throw invalid(endpoint.name + ".port", "TCP/WebSocket/HTTP ports must not conflict");
      }
      lines.add(endpoint.name + " (" + endpoint.provider + "): "
          + ("jetty-http".equals(endpoint.provider) ? "HTTP service" : address)
          + ":" + endpoint.port + " " + endpoint.options);
    }
    for (Endpoint endpoint : byProvider.values()) {
      if (endpoint.schema == null || endpoint.schema.requiredPeerProvider().isEmpty()) {
        continue;
      }
      var peer = named.get(endpoint.dependency);
      String requiredProvider = endpoint.schema.requiredPeerProvider().orElseThrow();
      if (peer == null || !peer.enabled || !requiredProvider.equals(peer.provider)) {
        throw invalid(endpoint.name + ".depends-on", "must name the enabled " + requiredProvider + " endpoint");
      }
      try {
        endpoint.schema.validatePeer(Map.copyOf(endpoint.options), Map.copyOf(peer.options));
      } catch (IllegalArgumentException failure) {
        throw invalid(endpoint.name, failure.getMessage());
      }
    }
    ConfiguredDatagramListener datagramListener = null;
    if (datagramEndpoint != null) {
      if (primaryStream == null) {
        throw invalid(datagramEndpoint.name, "a connectionless companion requires an active primary stream");
      }
      // Preserve the established companion receive limit from the selected peer, when declared.
      var peer = named.get(datagramEndpoint.dependency);
      String receiveLimit = peer == null ? "1024"
          : peer.options.getOrDefault("reader-buffer-size", "1024");
      try {
        datagramListener = new ConfiguredDatagramListener(datagramEndpoint.datagramProvider,
            new TransportServerConfig(address, datagramEndpoint.port, datagramEndpoint.options),
            Integer.parseInt(receiveLimit));
      } catch (IllegalArgumentException failure) {
        throw invalid(datagramEndpoint.name, failure.getMessage());
      }
    }
    var nioTcp = byProvider.get("nio-tcp");
    var udp = byProvider.get("nio-udp");
    var ws = byProvider.get("netty-websocket");
    if (nioTcp != null && (datagramEndpoint == null || udp != null)) {
      int readers = udp == null ? 0 : Integer.parseInt(udp.options.get("reader-workers"));
      int channels = udp == null ? 0 : readers * Integer.parseInt(udp.options.get("cache-size"));
      lines.add("NIO TCP: per-connection virtual I/O; independent UDP readers=" + readers
          + ", channels=" + channels + (channels > 1 ? " (OS-dependent shared binding)" : ""));
    }

    // Lower validated provider declarations to runtime startup values. Named
    // configurations cannot select the original Zero engine.
    put(workers, "Worker", "socket-reader", "1");
    put(workers, "Worker", "socket-writer", "2");
    put(workers, "Worker", "websocket-producer", "0");
    put(workers, "Worker", "websocket-consumer", "0");
    for (String buffer : List.of("socket-acceptor-buffer-size", "socket-reader-buffer-size",
        "socket-writer-buffer-size", "websocket-sender-buffer-size", "websocket-receiver-buffer-size")) {
      put(networkProperties, "Property", buffer, "1024");
    }
    put(networkProperties, "Property", "websocket-using-ssl", "false");
    if (nioTcp != null) {
      lowerOptions(nioTcp, NIO_OPTIONS, networkProperties, workers);
      if (udp != null) {
        put(workers, "Worker", "socket-reader", udp.options.get("reader-workers"));
      }
      put(networkProperties, "Property", "tcp-transport-selection", TcpTransportSelection.NIO_PRIMARY
          + ":" + nioTcp.options.get("max-connections"));
    }
    lowerOptions(ws, WS_OPTIONS, networkProperties, workers);
    var sockets = section(network, "Sockets", true);
    for (Endpoint endpoint : named.values()) {
      if (endpoint.enabled) {
        Element port = append(sockets, "Port");
        port.setAttribute("name", endpoint.name);
        port.setAttribute("type", endpoint.type());
        port.setAttribute("cacheSize", endpoint.options.getOrDefault("cache-size", "1"));
        port.setTextContent(Integer.toString(endpoint.port));
      }
    }
    network.removeChild(transports);
    if (services != null) {
      server.removeChild(services);
    }
    return new Result(Map.copyOf(paths), "Named provider configuration:\n  "
        + String.join("\n  ", lines) + (defaults.isEmpty() ? ""
        : "\nDefaults applied:\n  " + String.join("\n  ", defaults)), Optional.ofNullable(primaryStream),
        Optional.ofNullable(datagramListener), Optional.ofNullable(messageListener));
  }

  private static Map<String, String> resolve(Element parent, String tag,
      Map<String, String> fallbacks, Set<String> allowed, Map<String, String> overrides,
      List<String> defaults, String path) {
    var values = properties(parent, tag, allowed, path);
    for (String key : allowed.stream().sorted().toList()) {
      if (overrides.containsKey(key)) {
        values.put(key, overrides.get(key).strip());
      } else if (!values.containsKey(key) && fallbacks.containsKey(key)) {
        values.put(key, fallbacks.get(key));
        defaults.add(path + "." + key + "=" + fallbacks.get(key));
      }
    }
    values.forEach((key, value) -> put(parent, tag, key, value));
    return values;
  }

  private static void lowerOptions(Endpoint endpoint, Map<String, String> mapping,
      Element network, Element workers) {
    if (endpoint == null) {
      return;
    }
    mapping.forEach((option, key) -> {
      boolean worker = key.endsWith("-reader") || key.endsWith("-writer")
          || key.endsWith("-producer") || key.endsWith("-consumer");
      put(worker ? workers : network, worker ? "Worker" : "Property",
          key, endpoint.options.get(option));
    });
  }

  private static void readEndpoints(Element parent, boolean service,
      Map<String, Endpoint> named, Map<String, TransportConfigurationSchema> schemas,
      TransportRegistry factories, Map<String, DatagramListenerProvider> datagramFactories,
        Map<String, MessageListenerProvider> messageFactories) {
    String tag = service ? "Service" : "Transport";
    for (Element node : children(parent)) {
      if (!tag.equals(node.getTagName())) {
        throw invalid(parent.getTagName(), "expected <" + tag + ">");
      }
      var endpoint = new Endpoint(node, service, schemas, factories, datagramFactories, messageFactories);
      if (named.putIfAbsent(endpoint.name, endpoint) != null) {
        throw invalid(endpoint.name, "duplicate endpoint name");
      }
    }
  }

  private static void applyOverrides(Map<String, Endpoint> named,
      Map<String, String> overrides, Map<String, String> paths) {
    for (String key : List.copyOf(overrides.keySet())) {
      if (!key.startsWith("transport.") && !key.startsWith("service.")) {
        continue;
      }
      String[] parts = key.split("\\.", 4);
      Endpoint endpoint = parts.length < 3 ? null : named.get(parts[1]);
      if (endpoint == null || endpoint.service != "service".equals(parts[0])) {
        throw invalid(key, "unknown named endpoint");
      }
      String value = overrides.remove(key);
      if (parts.length == 3 && "enabled".equals(parts[2])) {
        endpoint.enabled = bool(key, value);
        paths.put(key, "");
      } else if (parts.length == 3 && "port".equals(parts[2])) {
        endpoint.port = port(key, value);
        paths.put(key, endpoint.logPath().isEmpty() ? "" : endpoint.logPath() + "/port");
      } else if (parts.length == 4 && "property".equals(parts[2])
          && endpoint.allowedOptions().contains(parts[3])) {
        endpoint.options.put(parts[3], value);
        String mapped = switch (endpoint.provider) {
          case "nio-tcp" -> NIO_OPTIONS.get(parts[3]);
          case "nio-udp" -> "reader-workers".equals(parts[3]) ? "socket-reader" : null;
          default -> WS_OPTIONS.get(parts[3]);
        };
        String log = endpoint.logPath().isEmpty()
            || (endpoint.streamProvider != null && !"nio-tcp".equals(endpoint.provider)) ? ""
            : "nio-tcp".equals(endpoint.provider) && "max-connections".equals(parts[3])
                ? "/NETWORK_TCP_TRANSPORT_SELECTION"
                : mapped == null ? endpoint.logPath() + "/cacheSize" : runtimeKey(mapped);
        paths.put(key, log);
      } else {
        throw invalid(key, "expected port, enabled, or property.<provider-option>");
      }
    }
  }

  private static String runtimeKey(String key) {
    String prefix = key.endsWith("-reader") || key.endsWith("-writer")
        || key.endsWith("-producer") || key.endsWith("-consumer")
        ? "WORKER_" : "NETWORK_PROP_";
    return "/" + prefix + key.replace('-', '_').toUpperCase(Locale.ROOT);
  }

  /**
   * A validated description of one current runtime listener or HTTP service.
   *
   * @since 2.0.0
   */
  private static final class Endpoint {
    private final String name;
    private final String provider;
    private final String dependency;
    private final TransportConfigurationSchema schema;
    private final DrainableStreamTransportProvider streamProvider;
    private final DatagramListenerProvider datagramProvider;
    private final MessageListenerProvider messageProvider;
    private final boolean service;
    private final String bind;
    private final Map<String, String> options;
    private boolean enabled;
    private int port;

    private Endpoint(Element node, boolean service, Map<String, TransportConfigurationSchema> schemas,
        TransportRegistry factories, Map<String, DatagramListenerProvider> datagramFactories,
        Map<String, MessageListenerProvider> messageFactories) {
      this.service = service;
      name = node.getAttribute("name");
      if (!name.matches("[A-Za-z0-9][A-Za-z0-9_-]*")) {
        throw invalid("endpoint name", "use letters, digits, hyphens or underscores");
      }
      provider = node.getAttribute("provider");
      schema = service ? null : schemas.get(provider);
      if (service ? !"jetty-http".equals(provider) : schema == null || "jetty-http".equals(provider)) {
        throw invalid(name + ".provider", service ? "expected jetty-http under Services"
            : "transport schema not installed; available: " + schemas.keySet().stream().sorted().toList());
      }
      var candidate = factories.find(provider).orElse(null);
      if (datagramFactories.containsKey(provider)
          && (service || !schema.datagramPort() || candidate != null)) {
        throw invalid(name + ".provider", "conflicting datagram provider binding");
      }
      if (messageFactories.containsKey(provider)
          && (service || schema.datagramPort() || candidate != null || datagramFactories.containsKey(provider))) {
        throw invalid(name + ".provider", "conflicting message provider binding");
      }
      if (candidate != null && STARTUP_TYPES.containsKey(provider)) {
        throw invalid(name + ".provider", "cannot replace a reserved built-in listener binding");
      }
      streamProvider = !service && !schema.datagramPort()
          && candidate instanceof DrainableStreamTransportProvider drainable ? drainable : null;
      datagramProvider = !service && schema.datagramPort() ? datagramFactories.get(provider) : null;
      messageProvider = !service && !schema.datagramPort() ? messageFactories.get(provider) : null;
      for (int i = 0; i < node.getAttributes().getLength(); i++) {
        String attribute = node.getAttributes().item(i).getNodeName();
        if (!Set.of("name", "provider", "port", "enabled", "depends-on", "bind-address")
            .contains(attribute)) {
          throw invalid(name + "." + attribute, "unknown endpoint attribute");
        }
      }
      dependency = node.getAttribute("depends-on");
      bind = node.getAttribute("bind-address");
      if (node.hasAttribute("bind-address") && bind.isBlank()) {
        throw invalid(name + ".bind-address", "expected a non-blank address");
      }
      if (service && node.hasAttribute("bind-address")
          || (schema == null || schema.requiredPeerProvider().isEmpty()) && node.hasAttribute("depends-on")) {
        throw invalid(name, "unsupported bind or dependency attribute for provider");
      }
      enabled = !node.hasAttribute("enabled") || bool(name + ".enabled", node.getAttribute("enabled"));
      port = port(name + ".port", node.getAttribute("port"));
      options = properties(node, "Property", allowedOptions(), name);
    }

    private Set<String> allowedOptions() {
      return schema == null ? Set.of() : schema.options().keySet();
    }

    private boolean datagramPort() {
      return schema != null && schema.datagramPort();
    }

    private void validate(String commonBind, List<String> defaults) {
      if (!bind.isBlank() && !bind.equals(commonBind)) {
        throw invalid(name + ".bind-address",
            "current providers share Server.server-address; expected the same address");
      }
      for (String option : allowedOptions().stream().sorted().toList()) {
        var rule = schema.options().get(option);
        if (!options.containsKey(option)) {
          options.put(option, rule.defaultValue());
          defaults.add(name + "." + option + "=" + rule.defaultValue());
        }
        try {
          options.put(option, rule.normalize(options.get(option)));
        } catch (IllegalArgumentException failure) {
          throw invalid(name + "." + option, failure.getMessage());
        }
      }
    }

    private String type() {
      if (streamProvider != null) {
        return "tcp";
      }
      if (messageProvider != null) {
        return "websocket";
      }
      return datagramProvider != null ? "udp" : STARTUP_TYPES.get(provider);
    }

    private String logPath() {
      if (type() == null) {
        return "";
      }
      return switch (type()) {
        case "tcp" -> "/NETWORK_TCP";
        case "udp" -> "/NETWORK_UDP";
        case "websocket" -> "/NETWORK_WEBSOCKET";
        default -> "/NETWORK_HTTP";
      };
    }
  }

  private static int port(String key, String value) {
    int result = integer(key, value, 1);
    if (result > 65_535) {
      throw invalid(key, "expected a port from 1 to 65535");
    }
    return result;
  }

  private static int integer(String key, String value, int minimum) {
    try {
      int result = Integer.parseInt(value.strip());
      if (result >= minimum) {
        return result;
      }
    } catch (NumberFormatException ignored) {
      // Do not echo arbitrary configuration values into diagnostics.
    }
    throw invalid(key, "expected an integer >= " + minimum);
  }

  private static boolean bool(String key, String value) {
    return switch (value.strip()) {
      case "true" -> true;
      case "false" -> false;
      default -> throw invalid(key, "expected true or false");
    };
  }

  private static Map<String, String> properties(Element parent, String tag,
      Set<String> allowed, String path) {
    var values = new LinkedHashMap<String, String>();
    for (Element node : children(parent)) {
      String key = node.getAttribute("name");
      if (!tag.equals(node.getTagName()) || !allowed.contains(key)
          || !children(node).isEmpty()) {
        throw invalid(path + "." + key, "unknown or malformed " + tag
            + "; allowed: " + allowed.stream().sorted().toList());
      }
      if (values.putIfAbsent(key, node.getTextContent().strip()) != null) {
        throw invalid(path + "." + key, "duplicate setting");
      }
    }
    return values;
  }

  private static void requireChildren(Element parent, Set<String> allowed) {
    for (Element node : children(parent)) {
      if (!allowed.contains(node.getTagName())) {
        throw invalid(parent.getTagName() + "/" + node.getTagName(), "allowed sections: "
            + allowed.stream().sorted().toList());
      }
    }
  }

  private static Element section(Element parent, String tag, boolean create) {
    Element found = null;
    for (Element node : children(parent)) {
      if (tag.equals(node.getTagName())) {
        if (found != null) {
          throw invalid(tag, "duplicate section");
        }
        found = node;
      }
    }
    return found == null && create ? append(parent, tag) : found;
  }

  private static List<Element> children(Element parent) {
    var result = new ArrayList<Element>();
    for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
      if (node instanceof Element element) {
        result.add(element);
      }
    }
    return result;
  }

  private static Element append(Element parent, String tag) {
    Element node = parent.getOwnerDocument().createElement(tag);
    parent.appendChild(node);
    return node;
  }

  private static void put(Element parent, String tag, String key, String value) {
    for (Element node : children(parent)) {
      if (tag.equals(node.getTagName()) && key.equals(node.getAttribute("name"))) {
        node.setTextContent(value);
        return;
      }
    }
    Element node = append(parent, tag);
    node.setAttribute("name", key);
    node.setTextContent(value);
  }

  private static IllegalArgumentException invalid(String field, String expected) {
    return new IllegalArgumentException("Invalid configuration " + field + ": " + expected
        + "." + MANUAL);
  }
}

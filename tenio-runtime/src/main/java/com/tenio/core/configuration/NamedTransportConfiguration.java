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

import com.tenio.core.command.client.CommandDispatcher;
import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.http.HttpServiceProvider;
import com.tenio.core.http.HttpServiceProviders;
import com.tenio.core.network.codec.decoder.BinaryPacketDecoder;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.ingress.frame.BinaryPacketFramer;
import com.tenio.core.transport.api.DatagramListenerProvider;
import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import com.tenio.core.transport.api.MessageListenerProvider;
import com.tenio.core.transport.api.TransportProviders;
import com.tenio.core.transport.api.TransportProviderRegistry;
import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import com.tenio.core.transport.configuration.ConfiguredMessageListener;
import com.tenio.core.transport.configuration.ConfiguredStreamListener;
import com.tenio.core.transport.configuration.TransportConfigurationSchema;
import com.tenio.core.transport.configuration.TransportConfigurationSchemas;
import com.tenio.core.transport.configuration.TransportOption;
import com.tenio.core.transport.configuration.TransportServerConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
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

  /**
   * Name of the shared packet compression threshold setting.
   */
  private static final String COMPRESSION_THRESHOLD_KEY = "packet-compression-threshold-bytes";

  /**
   * Name of the shared per-address connection limit.
   */
  private static final String CONNECTIONS_PER_IP_KEY = "max-connections-per-ip";

  /**
   * XML network section name.
   */
  private static final String NETWORK_ELEMENT = "Network";

  /**
   * XML settings container name.
   */
  private static final String PROPERTIES_ELEMENT = "Properties";

  /**
   * XML application configuration section name.
   */
  private static final String CONFIGURATION_ELEMENT = "Configuration";

  /**
   * XML named property element.
   */
  private static final String PROPERTY_ELEMENT = "Property";

  /**
   * Name of the maximum connection capacity option.
   */
  private static final String MAX_CONNECTIONS_KEY = "max-connections";

  /**
   * XML listener activation attribute and override key.
   */
  private static final String ENABLED_ATTRIBUTE = "enabled";

  /**
   * XML listener port attribute and override key.
   */
  private static final String PORT_ATTRIBUTE = "port";

  /**
   * XML name attribute for listeners and named properties.
   */
  private static final String NAME_ATTRIBUTE = "name";

  /**
   * XML list of eligible reliable listener dependencies.
   */
  private static final String DEPENDENCY_ATTRIBUTE = "depends-on";

  /**
   * XML listener bind address attribute.
   */
  private static final String BIND_ADDRESS_ATTRIBUTE = "bind-address";

  /**
   * XML provider selection attribute.
   */
  private static final String PROVIDER_ATTRIBUTE = "provider";

  /**
   * Name of the provider-specific override component.
   */
  private static final String PROPERTY_OVERRIDE_KEY = "property";

  /**
   * Maximum components of a named listener override key.
   */
  private static final int MAX_OVERRIDE_SEGMENTS = 4;

  /**
   * Number of components for a listener-level override.
   */
  private static final int LISTENER_OVERRIDE_SEGMENTS = 3;

  /**
   * Position of the property in a listener override key.
   */
  private static final int OVERRIDE_PROPERTY_INDEX = 2;

  /**
   * Position of the provider option in a listener override key.
   */
  private static final int OVERRIDE_OPTION_INDEX = 3;

  /**
   * Highest valid named listener port.
   */
  private static final int MAX_LISTENER_PORT = 65_535;

  /**
   * Suffix pointing invalid-configuration diagnostics to the configuration manual.
   */
  private static final String MANUAL = " See configuration.example.xml and "
      + "docs/configuration-overrides.md for valid named provider declarations.";
  /** Shared Stream framing option, independent of the selected provider. */
  private static final String MAX_STREAM_FRAME_BYTES_KEY = "max-stream-frame-bytes";

  /** Shared input size ceiling after packet transforms. */
  private static final String DECODED_LIMIT_KEY = "max-decoded-packet-bytes";

  /** Whether configured codecs must enforce their own output capacity. */
  private static final String BOUNDED_TRANSFORMS_KEY = "require-bounded-packet-transforms";

  private static final Set<String> SHARED_KEYS = Set.of(
      COMPRESSION_THRESHOLD_KEY, CONNECTIONS_PER_IP_KEY, MAX_STREAM_FRAME_BYTES_KEY,
      DECODED_LIMIT_KEY, BOUNDED_TRANSFORMS_KEY);
  private static final Map<String, String> SERVER_DEFAULTS = Map.of(
      "profile", "default,metrics", "server-name", "Game Server", "server-id", "game-server",
      "server-address", "127.0.0.1", "version-code", "1", "version-name", "1.0");
  private static final Map<String, String> NETWORK_DEFAULTS = Map.of(
      COMPRESSION_THRESHOLD_KEY, "10240", CONNECTIONS_PER_IP_KEY, "10",
      MAX_STREAM_FRAME_BYTES_KEY, Integer.toString(BinaryPacketFramer.DEFAULT_MAX_FRAME_BYTES),
      DECODED_LIMIT_KEY, Integer.toString(BinaryPacketDecoder.DEFAULT_MAX_DECODED_BYTES),
      BOUNDED_TRANSFORMS_KEY, "false");
  private static final Map<String, String> GENERAL_DEFAULTS = Map.ofEntries(
      Map.entry("max-concurrent-admissions", "256"),
      Map.entry("max-pending-player-commands", "100"),
      Map.entry("max-pending-room-commands", "64"),
      Map.entry("max-pending-commands", Integer.toString(CommandDispatcher.DEFAULT_MAX_COMMANDS)),
      Map.entry("max-concurrent-command-lanes", Integer.toString(CommandDispatcher.DEFAULT_MAX_LANES)),
      Map.entry("max-pending-command-bytes", Integer.toString(CommandDispatcher.DEFAULT_MAX_BYTES)),
      Map.entry("max-connection-response-queue-size", "100"),
      Map.entry("max-connection-response-queue-bytes", Integer.toString(OutboundQueue.DEFAULT_QUEUE_BYTES)),
      Map.entry("reliable-write-timeout-seconds", "30"),
      Map.entry("final-response-timeout-seconds", "5"),
      Map.entry("max-concurrent-admin-commands", "4"),
      Map.entry("keep-player-on-disconnection", "false"),
      Map.entry("max-number-players", "1000"), Map.entry("max-number-rooms", "1000"),
      Map.entry("max-player-idle-time", "180"),
      Map.entry("primary-connection-receive-scan-interval-seconds", "0"),
      Map.entry("primary-connection-receive-timeout-seconds", "0"));

  private NamedTransportConfiguration() {
  }

  /**
   * Contains safe diagnostic information, not arbitrary application properties.
   *
   * @param paths named override keys and their existing runtime log paths
   * @param summary effective provider settings and all defaults applied
   * @param streamListeners validated reliable stream listeners, indexed in declaration order
   * @param datagramListeners validated connectionless endpoints by name
   * @param httpService enabled HTTP servlet endpoint, or null when disabled
   * @param messageListeners validated reliable message endpoints by name
   * @since 2.0.0
   */
  record Result(Map<String, String> paths, String summary,
      Map<String, ConfiguredStreamListener> streamListeners,
      Map<String, NamedDatagramPlan> datagramListeners,
      Map<String, ConfiguredMessageListener> messageListeners, HttpServiceConfiguration httpService) {
  }

  /**
   * Validates and lowers the named schema before runtime initialization.
   * Rejects raw socket declarations before provider discovery.
   *
   * @param server XML root
   * @param overrides mutable remaining program arguments
   * @param loader application class loader for transport schema discovery
   * @return applied override paths and safe startup diagnostics
   */
  static Result prepare(Element server, Map<String, String> overrides, ClassLoader loader) {
    var network = section(server, NETWORK_ELEMENT, false);
    var transports = network == null ? null : section(network, "Transports", false);
    var services = section(server, "Services", false);
    boolean versioned = server.hasAttribute("schemaVersion");
    if (versioned && !"2".equals(server.getAttribute("schemaVersion"))) {
      throw invalid("Server.schemaVersion", "expected 2");
    }
    if (!"Server".equals(server.getTagName()) || network == null || transports == null
        || section(network, "Sockets", false) != null) {
      throw invalid("Network/Transports", "use named transports, not mixed Sockets and Transports");
    }

    requireChildren(server, Set.of(PROPERTIES_ELEMENT, NETWORK_ELEMENT, "Services", CONFIGURATION_ELEMENT, "Extension", "Cluster"));
    requireChildren(network, Set.of("Transports", PROPERTIES_ELEMENT));
    for (String key : overrides.keySet()) {
      if (key.startsWith("socket.")) {
        throw invalid(key, "use transport.<name>.property.<option> or transport.<name>.port; "
            + "raw transport selection is retired");
      }
      if (!key.startsWith("transport.") && !key.startsWith("service.")
          && !key.startsWith("extension.") && !SERVER_DEFAULTS.containsKey(key)
          && !NETWORK_DEFAULTS.containsKey(key) && !GENERAL_DEFAULTS.containsKey(key)) {
        throw invalid(key, "unknown setting; use the documented configuration keys");
      }
      if ("extension.".equals(key)) {
        throw invalid(key, "expected an application extension property name");
      }
    }
    var defaults = new ArrayList<String>();
    var lines = new ArrayList<String>();
    var paths = new LinkedHashMap<String, String>();
    var serverProperties = section(server, PROPERTIES_ELEMENT, true);
    Map<String, String> sharedServer = resolve(serverProperties, PROPERTY_ELEMENT, SERVER_DEFAULTS,
        SERVER_DEFAULTS.keySet(), overrides, paths, defaults, "Server");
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

    var networkProperties = section(network, PROPERTIES_ELEMENT, true);
    var shared = resolve(networkProperties, PROPERTY_ELEMENT, NETWORK_DEFAULTS, SHARED_KEYS,
        overrides, paths, defaults, NETWORK_ELEMENT);
    integer("Network.max-connections-per-ip", shared.get(CONNECTIONS_PER_IP_KEY), 1);
    integer("Network.packet-compression-threshold-bytes",
        shared.get(COMPRESSION_THRESHOLD_KEY), Integer.MIN_VALUE);
    String frameLimitPath = "Network." + MAX_STREAM_FRAME_BYTES_KEY;
    int frameLimit = integer(frameLimitPath, shared.get(MAX_STREAM_FRAME_BYTES_KEY), 1);
    if (frameLimit > BinaryPacketFramer.MAX_FRAME_BYTES) {
      throw invalid(frameLimitPath, "must not exceed " + BinaryPacketFramer.MAX_FRAME_BYTES);
    }
    String decodedLimitPath = "Network." + DECODED_LIMIT_KEY;
    if (integer(decodedLimitPath, shared.get(DECODED_LIMIT_KEY), 1) > BinaryPacketDecoder.MAX_DECODED_BYTES) {
      throw invalid(decodedLimitPath, "must not exceed " + BinaryPacketDecoder.MAX_DECODED_BYTES);
    }
    bool("Network." + BOUNDED_TRANSFORMS_KEY, shared.get(BOUNDED_TRANSFORMS_KEY));
    var configuration = section(server, CONFIGURATION_ELEMENT, true);
    requireChildren(configuration, Set.of(PROPERTIES_ELEMENT));
    var general = section(configuration, PROPERTIES_ELEMENT, true);
    var explicitSettings = properties(general, PROPERTY_ELEMENT, GENERAL_DEFAULTS.keySet(), CONFIGURATION_ELEMENT);
    int players = configuredCapacity("max-number-players", explicitSettings, overrides);
    int rooms = configuredCapacity("max-number-rooms", explicitSettings, overrides);
    var sizing = ResourceSizing.current(players, rooms);
    var resourceDefaults = new LinkedHashMap<>(GENERAL_DEFAULTS);
    var automatic = Map.of(
        "max-concurrent-admissions", sizing.admissions(),
        "max-pending-commands", sizing.pendingCommands(),
        "max-concurrent-command-lanes", sizing.commandLanes(),
        "max-pending-command-bytes", sizing.pendingCommandBytes(),
        "max-concurrent-admin-commands", sizing.adminCommands());
    automatic.forEach((key, value) -> resourceDefaults.put(key, Integer.toString(value)));
    if (!explicitSettings.containsKey("max-concurrent-command-lanes")
        && !overrides.containsKey("max-concurrent-command-lanes")) {
      int count = integer("Configuration.max-pending-commands",
          overrides.getOrDefault("max-pending-commands", explicitSettings.getOrDefault(
              "max-pending-commands", resourceDefaults.get("max-pending-commands"))).strip(), 1);
      resourceDefaults.put("max-concurrent-command-lanes", Integer.toString(Math.min(sizing.commandLanes(), count)));
    }
    lines.add("Resource sizing: JVM processors=" + sizing.processors() + ", max heap=" + sizing.heapBytes()
        + " bytes; registered Player limit=" + players + ", Room limit=" + rooms
        + ". Shared outbound workload budget=" + sizing.outboundBudgetBytes()
        + " bytes. Logical budgets do not reserve heap or guarantee capacity.");
    for (String key : automatic.keySet().stream().sorted().toList()) {
      if (overrides.containsKey(key) || explicitSettings.containsKey(key)) {
        lines.add("Configuration." + key + " explicitly configured (automatic recommendation "
            + resourceDefaults.get(key) + ")");
      } else {
        lines.add("Configuration." + key + "=" + resourceDefaults.get(key) + " [automatic]");
      }
    }
    var settings = resolve(general, PROPERTY_ELEMENT, resourceDefaults, GENERAL_DEFAULTS.keySet(),
        overrides, paths, defaults, CONFIGURATION_ELEMENT);
    for (var entry : settings.entrySet()) {
      if ("keep-player-on-disconnection".equals(entry.getKey())) {
        bool("Configuration." + entry.getKey(), entry.getValue());
      } else {
        integer("Configuration." + entry.getKey(), entry.getValue(),
            Set.of("max-number-players", "max-number-rooms", "max-concurrent-admissions", "max-pending-player-commands",
                "max-pending-room-commands", "max-connection-response-queue-bytes").contains(entry.getKey()) ? 1 : 0);
      }
    }

    deadline(settings, "reliable-write-timeout-seconds", MAX_RELIABLE_WRITE_TIMEOUT_SECONDS);
    deadline(settings, "final-response-timeout-seconds", MAX_FINAL_RESPONSE_TIMEOUT_SECONDS);
    deadline(settings, "max-concurrent-admin-commands", MAX_BACKGROUND_COMMANDS);
    int commandCapacity = integer("Configuration.max-pending-commands", settings.get("max-pending-commands"), 1);
    int commandLanes = integer("Configuration.max-concurrent-command-lanes",
        settings.get("max-concurrent-command-lanes"), 1);
    if (commandLanes > commandCapacity) {
      throw invalid("Configuration.max-concurrent-command-lanes", "must not exceed max-pending-commands");
    }
    deadline(settings, "max-pending-commands", sizing.maximumCommands());
    deadline(settings, "max-concurrent-command-lanes", sizing.maximumLanes());
    deadline(settings, "max-concurrent-admissions", sizing.maximumAdmissions());
    deadline(settings, "max-pending-command-bytes", sizing.maximumCommandBytes());

    Map<String, TransportConfigurationSchema> schemas;
    TransportProviderRegistry factories;
    Map<String, DatagramListenerProvider> datagramFactories;
    Map<String, MessageListenerProvider> messageFactories;
    Map<String, HttpServiceProvider> httpFactories;
    try {
      schemas = TransportConfigurationSchemas.discover(loader);
      factories = TransportProviders.discover(loader);
      datagramFactories = TransportProviders.discoverDatagrams(loader);
      messageFactories = TransportProviders.discoverMessages(loader);
      httpFactories = HttpServiceProviders.discover(loader);
    } catch (IllegalArgumentException | ServiceConfigurationError failure) {
      throw invalid("Network.Transports", "could not discover provider schemas: " + failure.getMessage());
    }
    var named = new LinkedHashMap<String, Endpoint>();
    readEndpoints(transports, false, named, schemas, factories, datagramFactories, messageFactories,
        httpFactories);
    if (services != null) {
      readEndpoints(services, true, named, schemas, factories, datagramFactories, messageFactories,
          httpFactories);
    }
    applyOverrides(named, overrides, paths);
    int listenerCapacity = ResourceSizing.listenerConnections(players,
        integer("Configuration.max-concurrent-admissions", settings.get("max-concurrent-admissions"), 1));

    var active = new ArrayList<Endpoint>();
    var streamPorts = new HashSet<Integer>();
    var datagramPorts = new HashSet<Integer>();
    var streamListeners = new LinkedHashMap<String, ConfiguredStreamListener>();
    var datagramListeners = new LinkedHashMap<String, NamedDatagramPlan>();
    var messageListeners = new LinkedHashMap<String, ConfiguredMessageListener>();
    for (Endpoint endpoint : named.values()) {
      endpoint.applyReliableCapacityDefault(listenerCapacity, lines);
      endpoint.validate(address, defaults);
      if (!endpoint.enabled) {
        lines.add(endpoint.name + " (" + endpoint.provider + "): disabled");
        continue;
      }
      if (!endpoint.service && endpoint.streamProvider == null
          && endpoint.messageProvider == null && endpoint.datagramProvider == null) {
        throw invalid(endpoint.name + ".provider",
            "schema found but no runtime lifecycle binding is installed for " + endpoint.provider);
      }
      if (endpoint.messageProvider != null) {
        try {
          messageListeners.put(endpoint.name, new ConfiguredMessageListener(endpoint.messageProvider,
              new TransportServerConfig(address, endpoint.port, endpoint.options)));
        } catch (IllegalArgumentException failure) {
          throw invalid(endpoint.name, failure.getMessage());
        }
      }
      if (endpoint.streamProvider != null) {
        if (!endpoint.options.containsKey(MAX_CONNECTIONS_KEY)) {
          defaults.add(endpoint.name + ".max-connections=" + listenerCapacity + " [automatic]");
        }
        int capacity = integer(endpoint.name + ".max-connections",
            endpoint.options.getOrDefault(MAX_CONNECTIONS_KEY,
                Integer.toString(listenerCapacity)), 1);
        try {
          var providerOptions = new LinkedHashMap<>(endpoint.options);
          // Admission is owned by the shared runtime route, not native socket IO.
          providerOptions.remove(MAX_CONNECTIONS_KEY);
          streamListeners.put(endpoint.name, new ConfiguredStreamListener(endpoint.streamProvider,
              new TransportServerConfig(address, endpoint.port, providerOptions), capacity));
        } catch (IllegalArgumentException failure) {
          throw invalid(endpoint.name, failure.getMessage());
        }
      }
      if (endpoint.service && active.stream().anyMatch(previous -> previous.service)) {
        throw invalid(endpoint.name, "only one active HTTP service is supported");
      }
      active.add(endpoint);
      if (endpoint.datagramPort() && !datagramPorts.add(endpoint.port)) {
        throw invalid(endpoint.name + ".port", "datagram listener ports must not conflict");
      }
      if (!endpoint.datagramPort() && !streamPorts.add(endpoint.port)) {
        throw invalid(endpoint.name + ".port", "reliable listener and HTTP service ports must not conflict");
      }
      lines.add(endpoint.name + " (" + endpoint.provider + "): "
          + (endpoint.service ? "HTTP service" : address)
          + ":" + endpoint.port + " " + endpoint.options);
    }
    var pairedReliable = new HashSet<String>();
    for (Endpoint endpoint : active) {
      var requiredProvider = endpoint.requiredPeerProvider;
      if (requiredProvider.isEmpty() && endpoint.datagramProvider == null) {
        continue;
      }
      var dependencies = Arrays.stream(endpoint.dependency.split(",", -1))
          .map(String::strip).toList();
      if (dependencies.stream().anyMatch(String::isBlank)
          || dependencies.stream().distinct().count() != dependencies.size()
          || (endpoint.datagramProvider == null && dependencies.size() != 1)) {
        throw invalid(endpoint.name + ".depends-on", "expected unique named dependencies");
      }
      int receiveLimit = Integer.MAX_VALUE;

      for (String dependency : dependencies) {
        var peer = named.get(dependency);
        if (peer == null || !peer.enabled
            || (requiredProvider.isPresent() && !requiredProvider.orElseThrow().equals(peer.provider))
            || (endpoint.datagramProvider != null && !streamListeners.containsKey(dependency)
                && !messageListeners.containsKey(dependency))) {
          throw invalid(endpoint.name + ".depends-on",
              "must name enabled compatible reliable endpoints"
                  + requiredProvider.map(id -> " (" + id + ")").orElse(""));
        }
        try {
          endpoint.schema.validatePeer(endpoint.options, peer.options);
          if (endpoint.datagramProvider != null) {
            if (!pairedReliable.add(dependency)) {
              throw invalid(endpoint.name + ".depends-on",
                  "a reliable listener may have only one Datagram companion: " + dependency);
            }
            // One shared listener must respect every admitted peer's bound.
            receiveLimit = Math.min(receiveLimit, endpoint.schema.datagramReceiveLimit(
                endpoint.options, peer.options));
          }
        } catch (IllegalArgumentException failure) {
          throw invalid(endpoint.name, failure.getMessage());
        }
      }
      if (endpoint.datagramProvider != null) {
        try {
          var datagramSettings = new ConfiguredDatagramListener(endpoint.datagramProvider,
              new TransportServerConfig(address, endpoint.port, endpoint.options), receiveLimit);
          datagramListeners.put(endpoint.name,
              new NamedDatagramPlan(endpoint.name, dependencies, datagramSettings));
          lines.add(endpoint.name + ".depends-on=" + String.join(",", dependencies));
          lines.add(endpoint.name + ".effective-receive-limit=" + receiveLimit + " bytes");
        } catch (IllegalArgumentException failure) {
          throw invalid(endpoint.name, failure.getMessage());
        }
      }
    }
    var httpService = active.stream().filter(endpoint -> endpoint.service)
        .map(endpoint -> new HttpServiceConfiguration(endpoint.name, endpoint.port, endpoint.provider,
            endpoint.httpProvider))
        .findFirst().orElse(null);
    network.removeChild(transports);
    if (services != null) {
      server.removeChild(services);
    }
    return new Result(Map.copyOf(paths), "Named provider configuration:\n  "
        + String.join("\n  ", lines) + (defaults.isEmpty() ? ""
        : "\nDefaults applied:\n  " + String.join("\n  ", defaults)),
        Collections.unmodifiableMap(new LinkedHashMap<>(streamListeners)),
        Collections.unmodifiableMap(new LinkedHashMap<>(datagramListeners)),
        Collections.unmodifiableMap(new LinkedHashMap<>(messageListeners)), httpService);
  }

  private static int configuredCapacity(String key, Map<String, String> values, Map<String, String> overrides) {
    return integer("Configuration." + key,
        overrides.getOrDefault(key, values.getOrDefault(key, GENERAL_DEFAULTS.get(key))).strip(), 1);
  }

  private static Map<String, String> resolve(Element parent, String tag,
      Map<String, String> fallbacks, Set<String> allowed, Map<String, String> overrides,
      Map<String, String> paths, List<String> defaults, String path) {
    var values = properties(parent, tag, allowed, path);
    for (String key : allowed.stream().sorted().toList()) {
      if (overrides.containsKey(key)) {
        values.put(key, overrides.remove(key).strip());
        paths.put(key, "/" + CoreConfigurationType.getByValue(key).name());
      } else if (!values.containsKey(key) && fallbacks.containsKey(key)) {
        values.put(key, fallbacks.get(key));
        defaults.add(path + "." + key + "=" + fallbacks.get(key));
      }
    }
    values.forEach((key, value) -> put(parent, tag, key, value));
    return values;
  }

  private static void readEndpoints(Element parent, boolean service,
      Map<String, Endpoint> named, Map<String, TransportConfigurationSchema> schemas,
      TransportProviderRegistry factories, Map<String, DatagramListenerProvider> datagramFactories,
        Map<String, MessageListenerProvider> messageFactories,
        Map<String, HttpServiceProvider> httpFactories) {
    String tag = service ? "Service" : "Transport";
    for (Element node : children(parent)) {
      if (!tag.equals(node.getTagName())) {
        throw invalid(parent.getTagName(), "expected <" + tag + ">");
      }
      var endpoint = new Endpoint(node, service, schemas, factories, datagramFactories,
          messageFactories, httpFactories);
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
      String[] parts = key.split("\\.", MAX_OVERRIDE_SEGMENTS);
      Endpoint endpoint = parts.length < LISTENER_OVERRIDE_SEGMENTS ? null : named.get(parts[1]);
      if (endpoint == null || endpoint.service != "service".equals(parts[0])) {
        throw invalid(key, "unknown named endpoint");
      }
      String value = overrides.remove(key);
      if (parts.length == LISTENER_OVERRIDE_SEGMENTS && ENABLED_ATTRIBUTE.equals(parts[OVERRIDE_PROPERTY_INDEX])) {
        endpoint.enabled = bool(key, value);
        paths.put(key, "");
      } else if (parts.length == LISTENER_OVERRIDE_SEGMENTS && PORT_ATTRIBUTE.equals(parts[OVERRIDE_PROPERTY_INDEX])) {
        endpoint.port = port(key, value);
        paths.put(key, endpoint.logPath().isEmpty() ? "" : endpoint.logPath() + "/port");
      } else if (parts.length == MAX_OVERRIDE_SEGMENTS && PROPERTY_OVERRIDE_KEY.equals(parts[OVERRIDE_PROPERTY_INDEX])
          && endpoint.allowedOptions().contains(parts[OVERRIDE_OPTION_INDEX])) {
        endpoint.options.put(parts[OVERRIDE_OPTION_INDEX], value);
        // Provider options belong to the named plan and its effective summary only.
        paths.put(key, "");
      } else {
        throw invalid(key, "expected port, enabled, or property.<provider-option>");
      }
    }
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
    private final HttpServiceProvider httpProvider;
    private final boolean service;
    private final String bind;
    private final boolean datagramPort;
    private final Optional<String> requiredPeerProvider;
    private final Map<String, TransportOption> optionRules;
    private Map<String, String> options;
    private boolean enabled;
    private int port;

    private Endpoint(Element node, boolean service, Map<String, TransportConfigurationSchema> schemas,
        TransportProviderRegistry factories, Map<String, DatagramListenerProvider> datagramFactories,
        Map<String, MessageListenerProvider> messageFactories,
        Map<String, HttpServiceProvider> httpFactories) {
      this.service = service;
      name = node.getAttribute(NAME_ATTRIBUTE);
      if (!name.matches("[A-Za-z0-9][A-Za-z0-9_-]*")) {
        throw invalid("endpoint name", "use letters, digits, hyphens or underscores");
      }
      provider = node.getAttribute(PROVIDER_ATTRIBUTE);
      schema = service ? null : schemas.get(provider);
      httpProvider = service ? httpFactories.get(provider) : null;
      if (service ? httpProvider == null : schema == null || httpFactories.containsKey(provider)) {
        throw invalid(name + ".provider", service
            ? "HTTP provider not installed; available: " + httpFactories.keySet().stream().sorted().toList()
            : "transport schema not installed; available: " + schemas.keySet().stream().sorted().toList());
      }
      datagramPort = schema != null && schema.datagramPort();
      requiredPeerProvider = schema == null ? Optional.empty() : schema.requiredPeerProvider();
      optionRules = schema == null ? Map.of() : Map.copyOf(schema.options());
      var candidate = factories.find(provider).orElse(null);
      if (datagramFactories.containsKey(provider)
          && (service || !datagramPort || candidate != null)) {
        throw invalid(name + ".provider", "conflicting datagram provider binding");
      }
      if (messageFactories.containsKey(provider)
          && (service || datagramPort || candidate != null || datagramFactories.containsKey(provider))) {
        throw invalid(name + ".provider", "conflicting message provider binding");
      }
      if (candidate != null && service) {
        throw invalid(name + ".provider", "cannot replace a reserved built-in listener binding");
      }
      streamProvider = !service && !datagramPort
          && candidate instanceof DrainableStreamTransportProvider drainable ? drainable : null;
      datagramProvider = datagramPort ? datagramFactories.get(provider) : null;
      messageProvider = !service && !datagramPort ? messageFactories.get(provider) : null;
      for (int i = 0; i < node.getAttributes().getLength(); i++) {
        String attribute = node.getAttributes().item(i).getNodeName();
        if (!Set.of(NAME_ATTRIBUTE, PROVIDER_ATTRIBUTE, PORT_ATTRIBUTE, ENABLED_ATTRIBUTE, DEPENDENCY_ATTRIBUTE, BIND_ADDRESS_ATTRIBUTE)
            .contains(attribute)) {
          throw invalid(name + "." + attribute, "unknown endpoint attribute");
        }
      }
      dependency = node.getAttribute(DEPENDENCY_ATTRIBUTE);
      bind = node.getAttribute(BIND_ADDRESS_ATTRIBUTE);
      if (node.hasAttribute(BIND_ADDRESS_ATTRIBUTE) && bind.isBlank()) {
        throw invalid(name + ".bind-address", "expected a non-blank address");
      }
      if (service && node.hasAttribute(BIND_ADDRESS_ATTRIBUTE)
          || (!datagramPort && requiredPeerProvider.isEmpty())
              && node.hasAttribute(DEPENDENCY_ATTRIBUTE)) {
        throw invalid(name, "unsupported bind or dependency attribute for provider");
      }
      enabled = !node.hasAttribute(ENABLED_ATTRIBUTE) || bool(name + ".enabled", node.getAttribute(ENABLED_ATTRIBUTE));
      port = port(name + ".port", node.getAttribute(PORT_ATTRIBUTE));
      options = properties(node, PROPERTY_ELEMENT, allowedOptions(), name);
    }

    private Set<String> allowedOptions() {
      return optionRules.keySet();
    }

    private boolean datagramPort() {
      return datagramPort;
    }

    private void applyReliableCapacityDefault(int recommendation, List<String> lines) {
      if (streamProvider == null && messageProvider == null) {
        return;
      }
      if (options.containsKey(MAX_CONNECTIONS_KEY)) {
        lines.add(name + ".max-connections explicitly configured (automatic recommendation "
            + recommendation + ")");
        return;
      }
      var rule = optionRules.get(MAX_CONNECTIONS_KEY);
      if (rule == null) {
        if (streamProvider != null) {
          lines.add(name + ".max-connections=" + recommendation + " [automatic]");
        }
        return;
      }
      try {
        String value = rule.normalize(Integer.toString(recommendation));
        options.put(MAX_CONNECTIONS_KEY, value);
        lines.add(name + ".max-connections=" + value + " [automatic]");
      } catch (IllegalArgumentException unsupported) {
        // A custom provider may permit a narrower domain than the general reliable listener limit.
        lines.add(name + ".max-connections uses provider default; automatic recommendation "
            + recommendation + " is outside its supported domain");
      }
    }

    private void validate(String commonBind, List<String> defaults) {
      if (!bind.isBlank() && !bind.equals(commonBind)) {
        throw invalid(name + ".bind-address",
            "current providers share Server.server-address; expected the same address");
      }
      for (String option : allowedOptions().stream().sorted().toList()) {
        var rule = optionRules.get(option);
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
      options = Collections.unmodifiableMap(options);
    }

    private String logPath() {
      return service ? "/NETWORK_HTTP" : "";
    }
  }

  private static int port(String key, String value) {
    int result = integer(key, value, 1);
    if (result > MAX_LISTENER_PORT) {
      throw invalid(key, "expected a port from 1 to 65535");
    }
    return result;
  }

  /** Maximum normal local write deadline in seconds. */
  private static final int MAX_RELIABLE_WRITE_TIMEOUT_SECONDS = 3_600;

  /** Maximum admitted terminal response deadline in seconds. */
  private static final int MAX_FINAL_RESPONSE_TIMEOUT_SECONDS = 300;

  /** Maximum concurrent background administration tasks. */
  private static final int MAX_BACKGROUND_COMMANDS = 256;

  private static void deadline(Map<String, String> settings, String key, int maximum) {
    String path = "Configuration." + key;
    if (integer(path, settings.get(key), 1) > maximum) {
      throw invalid(path, "must not exceed " + maximum);
    }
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
      String key = node.getAttribute(NAME_ATTRIBUTE);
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
      if (tag.equals(node.getTagName()) && key.equals(node.getAttribute(NAME_ATTRIBUTE))) {
        node.setTextContent(value);
        return;
      }
    }
    Element node = append(parent, tag);
    node.setAttribute(NAME_ATTRIBUTE, key);
    node.setTextContent(value);
  }

  private static IllegalArgumentException invalid(String field, String expected) {
    return new IllegalArgumentException("Invalid configuration " + field + ": " + expected
        + "." + MANUAL);
  }
}

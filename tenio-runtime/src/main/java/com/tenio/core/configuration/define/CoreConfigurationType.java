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

package com.tenio.core.configuration.define;

import com.tenio.common.configuration.ConfigurationType;
import com.tenio.core.configuration.CoreConfiguration;
import com.tenio.core.network.entity.connection.ReliableConnection;
import com.tenio.core.network.entity.outbound.packet.OutboundQueue;
import com.tenio.core.network.entity.outbound.packet.policy.OutboundQueuePolicy;
import java.util.HashMap;
import java.util.Map;

/**
 * Defines the core configuration types used throughout the server. This enum provides a centralized
 * way to manage and access various server configuration parameters, including server properties,
 * worker thread settings, network configurations, and player/room management settings.
 *
 * <p>Key features:
 *
 * <ul>
 *   <li>Server identity and version management
 *   <li>Worker thread pool configuration
 *   <li>Network and socket settings
 *   <li>Player and room management parameters
 *   <li>System monitoring and maintenance settings
 * </ul>
 *
 * <p>Configuration categories:
 *
 * <ul>
 *   <li>Server Properties: Basic server identification and settings
 *   <li>Worker Settings: Thread pool configurations for various tasks
 *   <li>Network Properties: Socket and connection settings
 *   <li>Player Properties: Player management and behavior settings
 *   <li>Room Properties: Room management and behavior settings
 * </ul>
 *
 * @see CoreConfiguration
 * @see ConfigurationType
 * @since 0.3.0
 */
public enum CoreConfigurationType implements ConfigurationType {

  /**
   * Mandatory comma-separated startup names, trimmed before annotated definitions are selected.
   *
   * @since 0.7.4
   */
  PROFILE("profile"),
  /**
   * The server name.
   */
  SERVER_NAME("server-name"),
  /**
   * The server ID (module name).
   */
  SERVER_ID("server-id"),
  /**
   * The server address.
   *
   * @since 0.3.0
   */
  SERVER_ADDRESS("server-address"),
  /**
   * This server version code in numeric type (It can be used to compare to other versions).
   */
  SERVER_VERSION_CODE("version-code"),
  /**
   * This server version code in text type.
   */
  SERVER_VERSION_NAME("version-name"),
  /**
   * Shared positive limit on concurrently executing initial reliable login, recovery and Datagram
   * companion authentication tasks. The startup default is derived from effective JVM processors, heap
   * and the configured Player ceiling (1-256). Every admitted task occupies a virtual-thread
   * slot until completion, including blocked application I/O. Excess work is rejected without a
   * pending queue and reports REACHED_MAX_CONCURRENT_ADMISSIONS through the relevant result event.
   * Established command execution, idle connections, Cluster requests and retained Players do not
   * occupy admission slots. Zero is invalid.
   * @since 2.0.0
   */
  PROP_MAX_CONCURRENT_ADMISSIONS("max-concurrent-admissions"),
  /**
   * Delay between primary-connection receive-timeout scans, in seconds. Scheduling requires
   * both a positive interval and a positive receive timeout; zero disables it.
   *
   * @since 2.0.0
   */
  INTERVAL_PRIMARY_CONNECTION_RECEIVE_SCAN("primary-connection-receive-scan-interval-seconds"),
  /**
   * Sets the maximum outstanding messages in an authenticated Player execution lane.
   *
   * @since 2.0.0
   */
  PROP_MAX_PENDING_PLAYER_COMMANDS("max-pending-player-commands"),
  /**
   * Sets the maximum outstanding invocations in each shared Room execution lane.
   *
   * @since 2.0.0
   */
  PROP_MAX_PENDING_ROOM_COMMANDS("max-pending-room-commands"),
  /** Maximum queued plus running application invocations across all execution lanes; automatically sized when omitted. */
  PROP_MAX_PENDING_COMMANDS("max-pending-commands"),
  /** Maximum simultaneously admitted execution lanes; automatically sized when omitted. */
  PROP_MAX_CONCURRENT_COMMAND_LANES("max-concurrent-command-lanes"),
  /** Total logical serialized payload bytes held by shared command execution; automatic heap-derived default. */
  PROP_MAX_PENDING_COMMAND_BYTES("max-pending-command-bytes"),
  /**
   * Sets the packet count bound for each {@link ReliableConnection} outbound queue, including the
   * in-flight head and optional authenticated Datagram companion. Stream and Message connections
   * use the same admission policy; zero removes the packet-count bound.
   *
   * @since 2.0.0
   * @see OutboundQueuePolicy
   * @see OutboundQueue.Admission
   */
  PROP_MAX_CONNECTION_RESPONSE_QUEUE_SIZE("max-connection-response-queue-size"),
  /** Maximum serialized payload bytes held per reliable outbound queue, in addition to the shared budget. */
  PROP_MAX_CONNECTION_RESPONSE_QUEUE_BYTES("max-connection-response-queue-bytes"),
  /** Maximum simultaneous background administrative commands; automatic hardware-aware default. */
  PROP_MAX_CONCURRENT_ADMIN_COMMANDS("max-concurrent-admin-commands"),
  /** Total deadline for one reliable local write in seconds. */
  PROP_RELIABLE_WRITE_TIMEOUT_SECONDS("reliable-write-timeout-seconds"),
  /** Deadline from terminal response admission to route retirement in seconds. */
  PROP_FINAL_RESPONSE_TIMEOUT_SECONDS("final-response-timeout-seconds"),
  /**
   * Determines whether a disconnected connection could be held for a while or be removed
   * immediately.
   */
  PROP_KEEP_PLAYER_ON_DISCONNECTION("keep-player-on-disconnection"),
  /**
   * Positive limit on registered Players (default 1000), including attached Players, detached
   * retained Players and connectionless bots. A slot is released on Player removal, not on
   * physical disconnection alone. New Player admission at capacity is refused with REACHED_MAX_PLAYERS;
   * actual registration also checks capacity atomically. A successful connection event is not a
   * reserved Player slot. This does not limit physical listener routes or live admission tasks.
   */
  PROP_MAX_NUMBER_PLAYERS("max-number-players"),
  /**
   * Sets the maximum number of rooms could be created on the server.
   */
  PROP_MAX_NUMBER_ROOMS("max-number-rooms"),
  /**
   * Sets the detached-player reconnect grace period in seconds; live connection silence is configured separately.
   */
  PROP_MAX_PLAYER_IDLE_TIME("max-player-idle-time"),
  /**
   * Maximum reliable receive silence for an authenticated primary Stream or Message connection, in seconds.
   * @since 2.0.0
   */
  PROP_PRIMARY_CONNECTION_RECEIVE_TIMEOUT_SECONDS("primary-connection-receive-timeout-seconds"),
  /**
   * Sets packet compression threshold in bytes at that the packet will be compressed.
   */
  NETWORK_PROP_PACKET_COMPRESSION_THRESHOLD_BYTES("packet-compression-threshold-bytes"),
  /** Maximum encoded body size for one inbound Stream frame, in bytes. */
  NETWORK_PROP_MAX_STREAM_FRAME_BYTES("max-stream-frame-bytes"),
  /** Maximum serialized input to object decoding after any packet transforms. */
  NETWORK_PROP_MAX_DECODED_PACKET_BYTES("max-decoded-packet-bytes"),
  /** Whether installed inbound packet transforms must enforce the output ceiling internally. */
  NETWORK_PROP_REQUIRE_BOUNDED_TRANSFORMS("require-bounded-packet-transforms"),
  /**
   * Shared positive maximum number of simultaneous admitted reliable Connections from one
   * remote IP (default 10). The default filter reserves before Core registration and releases
   * on retirement, including unauthenticated connections. Excess peers report
   * REACHED_MAX_CONNECTION_PER_IP with metadata only; no application response channel exists.
   * This is neither a registered Player limit, a per-listener physical cap nor a request-rate limit.
   */
  NETWORK_PROP_MAX_CONNECTIONS_PER_IP("max-connections-per-ip"),
  /**
   * HTTP in the server configuration.
   *
   * @since 0.5.0
   */
  NETWORK_HTTP("http-configuration");

  // Reverse-lookup map for getting a type from a value
  private static final Map<String, CoreConfigurationType> lookup = new HashMap<>();

  static {
    for (var configurationType : CoreConfigurationType.values()) {
      lookup.put(configurationType.getValue(), configurationType);
    }
  }

  private final String value;

  CoreConfigurationType(final String value) {
    this.value = value;
  }

  /**
   * Retrieves a configuration type by using its value.
   *
   * @param value the configuration's {@link String} value
   * @return a corresponding {@link CoreConfigurationType} instance
   */
  public static CoreConfigurationType getByValue(String value) {
    return lookup.get(value);
  }

  /**
   * Retrieves a configuration type's value.
   *
   * @return a {@link String} value
   */
  public final String getValue() {
    return value;
  }
}

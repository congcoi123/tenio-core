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

package com.tenio.core.network.entity.connection.internal;

import com.tenio.core.transport.channel.DatagramSender;
import java.io.IOException;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runtime-only identity of one bound Datagram companion and its eligible named Streams.
 * A scope is compared by object identity, never by provider ID, listener name or numerical port.
 * Rebinding the same configuration in a fresh lifecycle creates a distinct identity.
 *
 * @since 2.0.0
 */
public final class DatagramAssociationScope {

    /**
     * Highest valid association port.
     */
    private static final int MAX_LISTENER_PORT = 65_535;

  private final List<String> streamNames;
  private final int port;
  private final AtomicReference<State> state = new AtomicReference<>(State.CREATED);

  /**
   * The companion can activate once and is permanently withdrawn at retirement.
   * @since 2.0.0
   */
  private enum State {
    CREATED, ACTIVE, RETIRED
  }

  /**
   * Creates the scope before either endpoint publishes application traffic.
   * @param streamName exact named Stream listener
   * @param port companion port, or zero when no Datagram companion is configured
   */
  public DatagramAssociationScope(String streamName, int port) {
    this(List.of(streamName), port);
  }

  /**
   * Creates the scope for all explicitly eligible Streams of one bound companion.
   * @param streamNames exact configured Stream names
   * @param port companion port
   */
  public DatagramAssociationScope(List<String> streamNames, int port) {
    this.streamNames = List.copyOf(streamNames);
    if (this.streamNames.isEmpty() || this.streamNames.stream().anyMatch(String::isBlank)
        || this.streamNames.stream().distinct().count() != this.streamNames.size()
        || port < 0 || port > MAX_LISTENER_PORT || (port == 0 && this.streamNames.size() != 1)) {
      throw new IllegalArgumentException("Invalid named Stream companion scope");
    }
    this.port = port;
  }

  /**
   * Lists the Stream listeners eligible for this association.
   *
   * @return exact configured eligible Stream names for lifecycle validation
   */
  public List<String> streamNames() {
    return streamNames;
  }

  /**
   * Publishes companion availability only after a successful physical bind and activation.
   * An unpaired Stream can never advertise a Datagram port.
   */
  public void activate() {
    if (port == 0) {
      throw new IllegalStateException("Stream has no configured Datagram companion");
    }
    if (!state.compareAndSet(State.CREATED, State.ACTIVE)) {
      throw new IllegalStateException("Companion scope has already activated or retired");
    }
  }

  /** Withdraws the companion before shutdown or rollback. Existing sends become unavailable. */
  public void deactivate() {
    state.set(State.RETIRED);
  }

  /**
   * Reports the currently available companion endpoint before individual peer authentication.
   * @return bound companion port, or empty when absent or withdrawn
   */
  public OptionalInt availablePort() {
    return isAvailable() ? OptionalInt.of(port) : OptionalInt.empty();
  }

  /**
   * Checks the paired Datagram listener lifecycle.
   *
   * @return true only while the paired Datagram listener is active
   */
  public boolean isAvailable() {
    return state.get() == State.ACTIVE;
  }

  /**
   * Tags a provider-owned return route with this exact listener lifecycle.
   * Several physical channels of one bound Datagram listener share the scope.
   * @param sender real return route obtained from this listener callback
   * @return scope-checked sender that retains the provider's actual delivery path
   */
  public DatagramSender sender(DatagramSender sender) {
    if (port == 0) {
      throw new IllegalStateException("Cannot create a sender for an unpaired Stream");
    }
    return new ScopedSender(this, Objects.requireNonNull(sender, "sender"));
  }

  /**
   * Checks that an observed sender belongs to the exact Stream companion scope.
   * @param scope physical Connection's immutable listener identity
   * @param sender the actual return route from the receive callback
   * @return true only for the same active named scope
   */
  public static boolean matches(DatagramAssociationScope scope, DatagramSender sender) {
    if (sender instanceof ScopedSender scoped) {
      return scoped.scope == scope && scoped.isAvailable();
    }
    return false;
  }

  /**
   * A tagged return route retains the actual chosen channel, even when a listener has several.
   * @param scope exact bound companion ownership
   * @param delegate actual provider return route
   * @since 2.0.0
   */
  private record ScopedSender(DatagramAssociationScope scope, DatagramSender delegate)
      implements DatagramSender {

    @Override
    public boolean isAvailable() {
      return scope.isAvailable() && delegate.isAvailable();
    }

    @Override
    public int send(ByteBuffer payload, SocketAddress peer) throws IOException {
      return isAvailable() ? delegate.send(payload, peer) : 0;
    }
  }
}

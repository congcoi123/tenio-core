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

package com.tenio.core.transport.api;

import com.tenio.core.transport.capability.TransportCapabilities;
import java.net.SocketAddress;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Physical client connection metadata, independent of a particular transport library.
 *
 * @since 2.0.0
 */
public interface ClientConnection {
  /**
   * Identifies this physical connection.
   *
   * @return stable physical connection identifier
   */
  String id();
  /**
   * Identifies the owning transport provider.
   *
   * @return identifier of the owning transport provider
   */
  String providerId();
  /**
   * Exposes the underlying transport.
   *
   * @return underlying physical transport connection
   */
  TransportConnection transportConnection();
  /**
   * Describes the available transport capabilities.
   *
   * @return supported transport capabilities
   */
  TransportCapabilities capabilities();
  /**
   * Looks up the remote address.
   *
   * @return remote address if reported
   */
  Optional<SocketAddress> remoteAddress();
  /**
   * Reports the current lifecycle state.
   *
   * @return current lifecycle state
   */
  State state();
  /**
   * Records when the facade was created.
   *
   * @return creation timestamp
   */
  Instant createdAt();
  /**
   * Records when closure completed.
   *
   * @return closure timestamp, if closed
   */
  Optional<Instant> closedAt();
  /**
   * Initiates or observes closure of this physical connection.
   *
   * @return completion of the idempotent physical close operation
   */
  CompletionStage<Void> closeAsync();

  /**
   * Connection lifecycle states used to reject work after closing begins.
   */
  enum State {
    /** Accepting traffic. */
    OPEN,
    /** Closing; new traffic is rejected. */
    CLOSING,
    /** Close operation finished. */
    CLOSED
  }
}

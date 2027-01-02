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

package com.tenio.core.transport.configuration;

import java.util.Map;
import java.util.Optional;

/**
 * Describes one named transport provider's public configuration.
 * Discoverable schemas do not open sockets or authorize a runtime binding.
 * Use only non-secret options because effective values may appear in diagnostics.
 *
 * @since 2.0.0
 */
public interface TransportConfigurationSchema {

    /**
     * Returns the stable provider ID declared in XML.
     *
     * @return provider identifier
     */
    String id();

    /**
     * Returns the supported public options and their validation rules.
     *
     * @return immutable map keyed by option name
     */
    Map<String, TransportOption> options();

    /**
     * Reports whether this endpoint occupies the datagram rather than stream port namespace.
     *
     * @return true for an independent datagram listener
     */
    boolean datagramPort();

    /**
     * Reports a required companion provider, if any. The runtime validates that
     * the named dependency exists and is enabled before invoking the companion rule.
     *
     * @return required provider ID, or empty for a standalone transport
     */
    default Optional<String> requiredPeerProvider() {
        return Optional.empty();
    }

    /**
     * Validates an enabled endpoint's options with its enabled companion's options.
     * Both maps are immutable and already normalized by their respective schemas.
     *
     * @param options     this provider's canonical options
     * @param peerOptions companion provider's canonical options
     * @throws IllegalArgumentException if the requested combination is invalid
     */
    default void validatePeer(Map<String, String> options, Map<String, String> peerOptions) {
        // Independent endpoints have no companion constraint.
    }

    /**
     * Resolves the maximum complete datagram payload accepted by this endpoint before it binds.
     * A datagram schema must implement this rule using its own normalized options and, when
     * applicable, the explicitly selected companion's normalized options. Non-datagram schemas
     * are never asked for a datagram receive limit.
     *
     * @param options     this provider's immutable canonical options
     * @param peerOptions immutable canonical options of the selected companion, or empty if absent
     * @return positive maximum payload size in bytes
     * @throws IllegalArgumentException if no datagram receive limit is defined or the options are invalid
     * @since 2.0.0
     */
    default int datagramReceiveLimit(Map<String, String> options, Map<String, String> peerOptions) {
        throw new IllegalArgumentException("Datagram provider schema must define its receive limit");
    }
}

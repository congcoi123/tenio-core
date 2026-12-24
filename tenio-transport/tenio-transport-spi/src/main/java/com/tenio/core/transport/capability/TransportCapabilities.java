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

package com.tenio.core.transport.capability;

/**
 * Immutable description of the features actually supported by a transport.
 * A maximum count or payload size of zero means that the corresponding feature
 * is not supported. A negative stream limit means that no fixed limit is
 * advertised by the provider.
 *
 * @param reliableOrderedStream whether reliable ordered streams are supported
 * @param multipleStreams whether multiple independent streams are supported
 * @param bidirectionalStreams whether bidirectional streams are supported
 * @param unidirectionalStreams whether unidirectional streams are supported
 * @param unreliableDatagrams whether unreliable datagrams are supported
 * @param transportEncryption whether the transport provides encryption
 * @param connectionMigration whether an established connection can migrate paths
 * @param maxDatagramPayloadBytes maximum datagram payload, or zero when unsupported
 * @param maxBidirectionalStreams maximum bidirectional streams, or a negative value when unlimited
 * @param maxUnidirectionalStreams maximum unidirectional streams, or negative when unlimited
 *
 * @since 2.0.0
 */
public record TransportCapabilities(
        boolean reliableOrderedStream,
        boolean multipleStreams,
        boolean bidirectionalStreams,
        boolean unidirectionalStreams,
        boolean unreliableDatagrams,
        boolean transportEncryption,
        boolean connectionMigration,
        int maxDatagramPayloadBytes,
        int maxBidirectionalStreams,
        int maxUnidirectionalStreams) {

    /**
     * Validates supported capability combinations and stream and datagram limits.
     */
    public TransportCapabilities {
        if (maxDatagramPayloadBytes < 0) {
            throw new IllegalArgumentException("Maximum datagram payload cannot be negative");
        }
        if (!unreliableDatagrams && maxDatagramPayloadBytes != 0) {
            throw new IllegalArgumentException("Datagram payload limit requires datagram support");
        }
        if (!bidirectionalStreams && maxBidirectionalStreams != 0) {
            throw new IllegalArgumentException("Bidirectional stream limit requires stream support");
        }
        if (!unidirectionalStreams && maxUnidirectionalStreams != 0) {
            throw new IllegalArgumentException("Unidirectional stream limit requires stream support");
        }
        if (multipleStreams && (!reliableOrderedStream
                || (!bidirectionalStreams && !unidirectionalStreams))) {
            throw new IllegalArgumentException("Multiple streams require reliable stream support");
        }
        if (bidirectionalStreams && (!reliableOrderedStream || maxBidirectionalStreams == 0)) {
            throw new IllegalArgumentException("Bidirectional streams require a positive stream limit");
        }
        if (unidirectionalStreams && (!reliableOrderedStream || maxUnidirectionalStreams == 0)) {
            throw new IllegalArgumentException("Unidirectional streams require a positive stream limit");
        }
    }

    /**
     * Returns capabilities for a reliable, ordered, single-stream transport.
     *
     * @param encrypted whether transport encryption is provided
     * @return single-stream capabilities
     */
    public static TransportCapabilities reliableOrdered(boolean encrypted) {
        return new TransportCapabilities(true, false, false, false, false,
                encrypted, false, 0, 0, 0);
    }
}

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

package example.tenio.canary;

import com.tenio.core.transport.configuration.TransportConfigurationSchema;
import com.tenio.core.transport.configuration.TransportOption;
import java.util.Map;
import java.util.Optional;

/**
 * Independent schema for a connectionless companion provider unknown to the host.
 *
 * @since 2.0.0
 */
public final class ProbeDatagramSchema implements TransportConfigurationSchema {

    /**
     * Default canary datagram payload ceiling.
     */
    private static final int DEFAULT_PAYLOAD_BYTES = 4096;

    /**
     * Maximum configurable canary datagram payload ceiling.
     */
    private static final int MAX_PAYLOAD_BYTES = 8192;

    /**
     * Maximum complete datagram bytes supported by the canary protocol.
     */
    private static final int MAX_PROTOCOL_PAYLOAD_BYTES = 1024;

    /** Creates the external datagram schema. */
    public ProbeDatagramSchema() {
    }

    @Override
    public String id() {
        return "external-datagram-probe";
    }

    @Override
    public Map<String, TransportOption> options() {
        return Map.of("receive-ceiling", TransportOption.integer(DEFAULT_PAYLOAD_BYTES, 1, MAX_PAYLOAD_BYTES));
    }

    @Override
    public boolean datagramPort() {
        return true;
    }

    @Override
    public Optional<String> requiredPeerProvider() {
        return Optional.of("nio-tcp");
    }

    @Override
    public int datagramReceiveLimit(Map<String, String> options, Map<String, String> peerOptions) {
        // The probe protocol independently bounds its complete datagrams, regardless of peer buffers.
        return MAX_PROTOCOL_PAYLOAD_BYTES;
    }
}

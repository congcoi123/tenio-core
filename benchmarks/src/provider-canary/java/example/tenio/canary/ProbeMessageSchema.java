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

/**
 * Independent schema for a reliable message provider unknown to the host.
 *
 * @since 2.0.0
 */
public final class ProbeMessageSchema implements TransportConfigurationSchema {

    /**
     * Default configured message payload bound.
     */
    private static final int DEFAULT_PAYLOAD_BYTES = 4096;

    /**
     * Maximum configured message payload bound.
     */
    private static final int MAX_PAYLOAD_BYTES = 8192;

    /** Creates the external message schema. */
    public ProbeMessageSchema() {
    }

    @Override
    public String id() {
        return "external-message-probe";
    }

    @Override
    public Map<String, TransportOption> options() {
        return Map.of("message-ceiling", TransportOption.integer(DEFAULT_PAYLOAD_BYTES, 1, MAX_PAYLOAD_BYTES));
    }

    @Override
    public boolean datagramPort() {
        return false;
    }

}

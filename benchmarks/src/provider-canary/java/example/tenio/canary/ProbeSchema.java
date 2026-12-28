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
 * Independent test-only schema for a provider ID and setting unknown to runtime code.
 *
 * @since 2.0.0
 */
public final class ProbeSchema implements TransportConfigurationSchema {

    /**
     * Default provider-specific stream chunk length.
     */
    private static final int DEFAULT_CHUNK_BYTES = 23;

    /**
     * Maximum provider-specific stream chunk length.
     */
    private static final int MAX_CHUNK_BYTES = 8192;

    /**
     * Default maximum concurrent canary connections.
     */
    private static final int DEFAULT_MAX_CONNECTIONS = 2;

    /**
     * Maximum configurable concurrent canary connections.
     */
    private static final int MAX_CONNECTIONS = 8;

    /** Creates the external probe schema. */
    public ProbeSchema() {
    }

    @Override
    public String id() {
        return "external-stream-probe";
    }

    @Override
    public Map<String, TransportOption> options() {
        return Map.of("receive-chunk", TransportOption.integer(DEFAULT_CHUNK_BYTES, 1, MAX_CHUNK_BYTES),
                "max-connections", TransportOption.integer(DEFAULT_MAX_CONNECTIONS, 1, MAX_CONNECTIONS));
    }

    @Override
    public boolean datagramPort() {
        return false;
    }
}

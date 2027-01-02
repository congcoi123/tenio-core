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

package com.tenio.common.configuration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.tenio.common.logger.SystemLogger;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * This server needs some basic configuration to start running. The configuration file can be
 * defined as an XML file. See an example in <code>configuration.example.xml</code>. You can also
 * extend this file to create your own configuration settings.
 * Load and clear during setup, before publishing the configuration to worker threads.
 * String-based typed getters retain their original contract; non-string extension values
 * are available through get. Diagnostic output redacts conventional sensitive key names,
 * and callers should not store secrets in arbitrary nested extension objects.
 */
public abstract class CommonConfiguration extends SystemLogger implements Configuration {

    /**
     * All configuration values will be held in this map. You access values by your
     * defined keys.
     */
    private final Map<ConfigurationType, Object> configuration;
    /** Configuration sentinel historically used to mean unspecified. */
    private static final String UNDEFINED = "-1";
    /** Redaction marker for sensitive values in human-readable diagnostics. */
    private static final String REDACTED = "[REDACTED]";
    private final ObjectMapper objectMapper;

    /**
     * Creates a new instance.
     */
    public CommonConfiguration() {
        configuration = new HashMap<>();
        objectMapper = new ObjectMapper();
        objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
    }

    @Override
    public boolean getBoolean(ConfigurationType key) {
        var value = getString(key);
        if (value == null || UNDEFINED.equals(value) || "false".equalsIgnoreCase(value)) {
            return false;
        }
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        throw new IllegalArgumentException("Invalid boolean configuration: " + key);
    }

    @Override
    public int getInt(ConfigurationType key) {
        return Integer.parseInt((String) configuration.get(key));
    }

    @Override
    public float getFloat(ConfigurationType key) {
        return Float.parseFloat((String) configuration.get(key));
    }

    @Override
    public String getString(ConfigurationType key) {
        return (String) configuration.get(key);
    }

    @Override
    public Object get(ConfigurationType key) {
        return configuration.get(key);
    }

    @Override
    public boolean isDefined(ConfigurationType key) {
        var value = configuration.get(key);
        return value != null && !UNDEFINED.equals(value);
    }

    @Override
    public String toString() {
        var printable = new HashMap<ConfigurationType, Object>();
        configuration.forEach((key, value) -> printable.put(key,
                isSensitive(key) ? REDACTED : value));
        try {
            return objectMapper.writeValueAsString(printable);
        } catch (JsonProcessingException exception) {
            return printable.toString();
        }
    }

    @Override
    public void clear() {
        configuration.clear();
    }

    /**
     * Put a new configuration into the map.
     *
     * @param key   a key for the map
     * @param value a value for the map
     */
    protected void push(ConfigurationType key, Object value) {
        if (key == null) {
            return;
        }

        if (configuration.containsKey(key)) {
            if (isInfoEnabled()) {
                info("CONFIGURATION", buildgen("Duplicate configuration key [", key,
                        "] ignored; original value retained"));
            }
            return;
        }

        configuration.put(key, value);
    }

    private static boolean isSensitive(ConfigurationType key) {
        String name = key.toString().toLowerCase(Locale.ROOT);
        return name.contains("password") || name.contains("secret") || name.contains("token")
                || name.contains("credential") || name.contains("private_key") || name.contains("private-key")
                || name.contains("apikey") || name.contains("api_key") || name.contains("api-key");
    }

    /**
     * Your extension part can be handled here. Check the examples for more details
     * about how to use it.
     *
     * @param extProperties the extension data in key-value format
     * @see Map
     */
    protected abstract void extend(Map<String, String> extProperties);
}

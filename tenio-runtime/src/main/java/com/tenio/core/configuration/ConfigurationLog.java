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

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.io.JsonStringEncoder;
import com.tenio.common.configuration.Configuration;
import com.tenio.core.configuration.define.CoreConfigurationType;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

/**
 * Adds startup-only labels without changing the configuration or its JSON representation.
 */
final class ConfigurationLog {

    private static final JsonFactory JSON_FACTORY = new JsonFactory();
    /**
     * Suffix identifying an overridden configuration setting in diagnostics.
     */
    private static final String OVERRIDDEN = " [overridden]";

    private ConfigurationLog() {
    }

    static String project(Configuration configuration) {
        var output = new StringJoiner(",\n  ", "{\n  ", "\n}");
        for (var key : CoreConfigurationType.values()) {
            Object value = configuration.get(key);
            if (value instanceof String text) {
                output.add(quoted(key.name()) + " : " + quoted(text));
            } else if (key == CoreConfigurationType.NETWORK_HTTP && value instanceof HttpServiceConfiguration http) {
                output.add(quoted(key.name()) + " : { \"port\" : " + http.port() + " }");
            }
        }
        return output.toString();
    }

    private static String quoted(String value) {
        return "\"" + new String(JsonStringEncoder.getInstance().quoteAsString(value)) + "\"";
    }

    static String format(String configuration, Map<String, String> fieldPaths) {
        var keysByPath = new HashMap<String, String>();
        fieldPaths.forEach((key, path) -> {
            if (!path.isEmpty()) {
                keysByPath.put(path, key);
            }
        });
        var remaining = new TreeSet<>(fieldPaths.keySet());
        var output = new StringBuilder(configuration.length());
        int copied = 0;
        try (var parser = JSON_FACTORY.createParser(configuration)) {
            while (parser.nextToken() != null) {
                if (!parser.hasToken(JsonToken.FIELD_NAME)) {
                    continue;
                }
                var key = keysByPath.get(parser.getParsingContext().pathAsPointer().toString());
                if (key == null) {
                    continue;
                }
                parser.nextToken();
                parser.finishToken();
                parser.skipChildren();
                int end = (int) parser.currentLocation().getCharOffset();
                if (end < configuration.length() && configuration.charAt(end) == ',') {
                    end++;
                }
                output.append(configuration, copied, end).append(OVERRIDDEN);
                copied = end;
                remaining.remove(key);
            }
        } catch (IOException ignored) {
            return appendRemaining(new StringBuilder(), new TreeSet<>(fieldPaths.keySet()));
        }
        output.append(configuration, copied, configuration.length());
        return appendRemaining(output, remaining);
    }

    private static String appendRemaining(StringBuilder output, Set<String> keys) {
        if (!keys.isEmpty()) {
            output.append("\nConfiguration overrides without a logged field:");
            for (var key : keys) {
                output.append("\n  ").append(JsonStringEncoder.getInstance().quoteAsString(key))
                        .append(OVERRIDDEN);
            }
        }
        return output.toString();
    }
}

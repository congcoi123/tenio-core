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

import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Declares a default and a normalizer for a public, non-secret provider option.
 * Implementations must reject invalid values without echoing their contents.
 *
 * @param defaultValue provider-owned default value
 * @param normalizer   validates and canonicalizes an option value
 * @since 2.0.0
 */
public record TransportOption(String defaultValue, UnaryOperator<String> normalizer) {

    /**
     * Validates and canonicalizes the declared default at schema creation.
     */
    public TransportOption {
        Objects.requireNonNull(normalizer, "normalizer");
        defaultValue = Objects.requireNonNull(normalizer.apply(
            Objects.requireNonNull(defaultValue, "defaultValue")), "normalized default");
    }

    /**
     * Creates a bounded integer option with a validated default.
     *
     * @param fallback default integer
     * @param minimum  inclusive minimum
     * @param maximum  inclusive maximum
     * @return integer option rule
     * @throws IllegalArgumentException if the bounds or default are invalid
     */
    public static TransportOption integer(int fallback, int minimum, int maximum) {
        if (minimum > maximum) {
            throw new IllegalArgumentException("Invalid integer option bounds");
        }
        return new TransportOption(Integer.toString(fallback), value -> {
            try {
                int parsed = Integer.parseInt(value.strip());
                if (parsed >= minimum && parsed <= maximum) {
                    return Integer.toString(parsed);
                }
            } catch (NumberFormatException ignored) {
                // Do not include an untrusted value in startup diagnostics.
            }
            throw new IllegalArgumentException(
                "expected an integer from " + minimum + " to " + maximum);
        });
    }

    /**
     * Creates a strict boolean option.
     *
     * @param fallback default boolean
     * @return boolean option rule
     */
    public static TransportOption bool(boolean fallback) {
        return new TransportOption(Boolean.toString(fallback), value -> switch (value.strip()) {
            case "true" -> "true";
            case "false" -> "false";
            default -> throw new IllegalArgumentException("expected true or false");
        });
    }

    /**
     * Validates an explicit option and returns its canonical representation.
     *
     * @param value supplied public setting
     * @return normalized setting
     * @throws IllegalArgumentException if the value is outside the declared domain
     */
    public String normalize(String value) {
        return Objects.requireNonNull(
            normalizer.apply(Objects.requireNonNull(value, "value")), "normalized option");
    }
}

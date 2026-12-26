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

import com.tenio.core.transport.configuration.ConfiguredDatagramListener;
import java.util.List;
import java.util.Objects;

/**
 * An enabled Datagram listener and the explicitly eligible named Stream listeners it accompanies.
 * Provider identities and payload sizing are retained in the validated provider settings.
 *
 * @param name unique Datagram listener name
 * @param streamNames immutable ordered list of eligible Stream listener dependencies
 * @param settings validated provider-owned bind and receive settings
 * @since 2.0.0
 */
public record NamedDatagramPlan(String name, List<String> streamNames,
    ConfiguredDatagramListener settings) {

  /** Rejects a missing dependency or incomplete provider plan before startup. */
  public NamedDatagramPlan {
    streamNames = List.copyOf(streamNames);
    if (name == null || name.isBlank() || streamNames.isEmpty()
        || streamNames.stream().anyMatch(peer -> peer.isBlank() || name.equals(peer))
        || streamNames.stream().distinct().count() != streamNames.size()) {
      throw new IllegalArgumentException("Expected distinct named Datagram and Stream listeners");
    }
    Objects.requireNonNull(settings, "settings");
  }
}

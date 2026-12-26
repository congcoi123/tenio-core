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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Map.Entry;

/**
 * Test fixture for configuration, exposing {@code extend} to the verification suite.
 */
public class Configuration extends CoreConfiguration {

    /**
     * Creates the configuration fixture.
     */
    public Configuration() {
    }

  /**
   * Resolves the canonical repository example explicitly; never allows the configuration loader
   * to silently substitute its bundled defaults if the test fixture was not found.
   *
   * @return normalized absolute path to the shipped example XML
   * @throws IllegalStateException if the canonical example cannot be located
   */
  public static String exampleFile() {
    String configuredRoot = System.getProperty("tenio.test.reactorRoot");
    Path root = configuredRoot == null ? Path.of("").toAbsolutePath() : Path.of(configuredRoot);
    root = root.toAbsolutePath().normalize();
    if (configuredRoot == null && !Files.isRegularFile(root.resolve("tenio-api/pom.xml"))) {
      root = root.getParent();
    }
    if (root == null || !Files.isRegularFile(root.resolve("tenio-api/pom.xml"))) {
      throw new IllegalStateException("TenIO reactor root not found for example configuration");
    }
    Path example = root.resolve("configuration.example.xml");
    if (!Files.isRegularFile(example)) {
      throw new IllegalStateException("Missing reactor-root configuration.example.xml");
    }
    return example.toString();
  }

  @Override
  protected void extend(Map<String, String> extProperties) {
    for (Entry<String, String> entry : extProperties.entrySet()) {
      var paramName = entry.getKey();
      push(TestConfigurationType.getByValue(paramName), String.valueOf(entry.getValue()));
    }
  }
}

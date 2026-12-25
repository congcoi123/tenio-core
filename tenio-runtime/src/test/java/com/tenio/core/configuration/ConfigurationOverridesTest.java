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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.core.configuration.define.CoreConfigurationType;
import com.tenio.core.configuration.legacy.LegacyProviderConfigurationType;
import com.tenio.core.network.configuration.SocketConfiguration;
import com.tenio.core.network.configuration.SocketConfigurationType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Exercises configuration overrides behavior through {@code
 * overridesEveryScalarConfigurationKeyEvenWhenItsXmlSectionIsMissing}, {@code
 * mergesAnExplicitFileAndPreservesEmptyValuesAndEqualsSigns}, {@code
 * editsSocketAttributesAddsSocketsAndDisablesBundledTcp} and related scenarios.
 */
class ConfigurationOverridesTest {

    @TempDir
    Path directory;

    @Test
    void overridesEveryScalarConfigurationKeyEvenWhenItsXmlSectionIsMissing() throws Exception {
        var file = writeXml("<Server/>");
        var args = new ArrayList<String>();
        args.add(file.toString());
        for (var key : CoreConfigurationType.values()) {
            if (!key.getValue().endsWith("-configuration")) {
                args.add("--" + key.getValue() + "=override");
            }
        }

        for (var key : LegacyProviderConfigurationType.values()) {
            args.add("--" + key.getValue() + "=override");
        }
        var source = read(args.toArray(String[]::new));
        var configuration = load(source);

        assertEquals(Set.of("override"), source.profiles());
        for (var key : CoreConfigurationType.values()) {
            if (!key.getValue().endsWith("-configuration")) {
                assertEquals("override", configuration.getString(key), key.getValue());
            }
        }
        for (var key : LegacyProviderConfigurationType.values()) {
            assertEquals("override", configuration.getString(key), key.getValue());
            assertNull(CoreConfigurationType.getByValue(key.getValue()));
        }
        assertEquals("<Server/>", Files.readString(file));
    }

    @Test
    void mergesAnExplicitFileAndPreservesEmptyValuesAndEqualsSigns() throws Exception {
        var file = writeXml("""
                <Server>
                  <Properties><Property name="profile">xml</Property>
                    <Property name="server-name">XML server</Property></Properties>
                  <Extension><Properties><Property name="welcome">old</Property>
                    <Property name="unchanged">keep</Property></Properties></Extension>
                </Server>
                """);
        var source = read("--server-name=first", "--config=" + file, "--profile=",
                "--extension.welcome=Welcome & A=B", "--extension.added=", "--server-name=last");
        var config = load(source);

        assertEquals(file.toString(), source.path());
        assertEquals(Set.of(), source.profiles());
        assertEquals("", config.getString(CoreConfigurationType.PROFILE));
        assertEquals("last", config.getString(CoreConfigurationType.SERVER_NAME));
        assertEquals(Map.of("welcome", "Welcome & A=B", "unchanged", "keep", "added", ""), config.extensions);
        assertTrue(Files.readString(file).contains("<Property name=\"welcome\">old</Property>"));
    }

    @Test
    void editsSocketAttributesAddsSocketsAndDisablesBundledTcp() throws Exception {
        var source = read("--socket.tcp.enabled=false", "--socket.udp.cache-size=2",
                "--socket.udp.port=20005", "--socket.udp.name=Demo UDP",
                "--socket.websocket.port=8041", "--socket.http.port=9090");
        var config = load(source);

        assertNull(config.get(CoreConfigurationType.NETWORK_TCP));
        assertEquals(new SocketConfiguration("Demo UDP", SocketConfigurationType.UDP, 20005, 2),
                config.get(CoreConfigurationType.NETWORK_UDP));
        assertEquals(new SocketConfiguration("websocket", SocketConfigurationType.WEB_SOCKET, 8041, 1),
                config.get(CoreConfigurationType.NETWORK_WEBSOCKET));
        assertEquals(new SocketConfiguration("http", SocketConfigurationType.HTTP, 9090, 1),
                config.get(CoreConfigurationType.NETWORK_HTTP));
    }

    @Test
    void canReplaceTheTypeOfAnExistingSocketWithoutLosingItsOtherFields() throws Exception {
        var config = load(read("--socket.tcp.type=websocket", "--profile=default"));

        assertEquals(new SocketConfiguration("tcp", SocketConfigurationType.WEB_SOCKET, 8032, 1),
                config.get(CoreConfigurationType.NETWORK_WEBSOCKET));
        assertNull(config.get(CoreConfigurationType.NETWORK_TCP));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void labelsTheSuppliedScalarAndExactSocketFieldsOnlyInTheStartupLog(String newline) throws Exception {
        var source = read("--server-name=Game Server", "--socket.tcp.port=8033",
                "--socket.udp.port=20004", "--socket.udp.cache-size=2", "--extension.greeting=Hello");
        var configuration = load(source);
        var json = configuration.toString();
        var rendered = json.replace("\r\n", "\n").replace("\n", newline);
        var log = source.formatStartupLog(rendered);

        assertTrue(log.contains("\"SERVER_NAME\" : \"Game Server\""), log);
        assertTrue(log.matches("(?s).*\"Game Server\",? \\[overridden\\].*"), log);
        assertTrue(log.contains("\"port\" : 8033, [overridden]"), log);
        assertTrue(log.contains("\"port\" : 20004, [overridden]"), log);
        assertTrue(log.contains("\"cacheSize\" : 2 [overridden]"), log);
        assertTrue(log.lines().anyMatch(line -> line.strip().equals("\"cacheSize\" : 1")), log);
        assertTrue(log.endsWith("extension.greeting [overridden]"), log);
        assertEquals(json, configuration.toString());
        assertFalse(json.contains("[overridden]"), json);
    }

    @Test
    void labelsRetypedSocketsAndListsDisabledSocketsByOptionName() throws Exception {
        var source = read("--socket.tcp.type=websocket", "--socket.tcp.port=8034");
        var log = source.formatStartupLog(load(source).toString());
        assertTrue(log.contains("\"NETWORK_WEBSOCKET\""), log);
        assertTrue(log.contains("\"type\" : \"WEB_SOCKET\", [overridden]"), log);
        assertTrue(log.contains("\"port\" : 8034, [overridden]"), log);

        var disabled = read("--socket.tcp.enabled=false");
        log = disabled.formatStartupLog(load(disabled).toString());
        assertFalse(log.contains("\"NETWORK_TCP\""), log);
        assertTrue(log.endsWith("socket.tcp.enabled [overridden]"), log);
    }

    @Test
    void preservesTheOriginalLogIfNoOverridesWereSupplied() throws Exception {
        var source = read();
        var json = load(source).toString();
        assertEquals(json, source.formatStartupLog(json));
    }

    @ParameterizedTest
    @ValueSource(strings = {"--unknown=55", "--server-name", "--socket.udp.cache-size=2",
            "--socket.tcp.port=65536", "--socket.udp.enabled=maybe", "--socket.http.port=bad",
            "--socket.tcp.cache-size=0", "--extension.=value", "--config=not-present.xml"})
    void rejectsInvalidOverrides(String argument) {
        assertThrows(IllegalArgumentException.class, () -> read(argument));
    }

    @Test
    void explicitTransportSelectionCanBeOverriddenWithoutChangingXml() throws Exception {
        var file = writeXml("<Server><Properties><Property name=\"profile\">default</Property>"
                + "</Properties><Network><Properties>"
                + "<Property name=\"tcp-transport-selection\">nio-default</Property>"
                + "</Properties></Network></Server>");
        var source = read(file.toString(),
                "--tcp-transport-selection=nio-with-local-staged:19005:32");
        var config = load(source);
        assertEquals("nio-with-local-staged:19005:32",
                config.getString(LegacyProviderConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
        assertTrue(source.formatStartupLog(config.toString()).contains("[overridden]"));
        assertTrue(Files.readString(file).contains(">nio-default</Property>"));
    }

    @Test
    void transportSelectionDefaultsToPrimaryNioWhenOmitted() throws Exception {
        var config = load(read());
        assertNull(config.get(LegacyProviderConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
        assertEquals(2048, config.configuredStream().orElseThrow().maxConnections());
    }

    @Test
    void rejectsDuplicateAndMisplacedTransportSelection() throws Exception {
        var property = "<Property name=\"tcp-transport-selection\">nio-default</Property>";
        var duplicate = "<Server><Properties><Property name=\"profile\">default</Property>"
                + "</Properties><Network><Properties>" + property + property
                + "</Properties></Network></Server>";
        var misplaced = "<Server><Properties><Property name=\"profile\">default</Property>"
                + property + "</Properties></Server>";
        for (String xml : List.of(duplicate, misplaced)) {
            var file = writeXml(xml);
            assertThrows(IllegalArgumentException.class, () -> load(read(file.toString())));
        }
    }

    @Test
    void reusedConfigurationCannotRetainOldOptInSelection() throws Exception {
        var config = new DefaultCoreConfiguration();
        var staged = read("--tcp-transport-selection=nio-with-local-staged:19005:32");
        config.loadPrepared(staged.path(), staged);
        var defaults = read();
        assertThrows(IllegalArgumentException.class,
                () -> config.loadPrepared(defaults.path(), defaults));
        config.clear();
        config.loadPrepared(defaults.path(), defaults);
        assertNull(config.get(LegacyProviderConfigurationType.NETWORK_TCP_TRANSPORT_SELECTION));
        assertEquals(2048, config.configuredStream().orElseThrow().maxConnections());
    }

    private ConfigurationSource read(String... args) throws Exception {
        boolean legacy = Arrays.stream(args).anyMatch(argument ->
                argument.startsWith("--socket.") || argument.startsWith("--tcp-transport-selection="));
        boolean explicit = Arrays.stream(args).anyMatch(argument ->
                argument.startsWith("--config=") || !argument.startsWith("--"));
        if (legacy && !explicit) {
            try (var stream = getClass().getResourceAsStream("/configuration.runtime-baseline.xml")) {
                var baseline = Files.createTempFile(directory, "runtime-baseline-", ".xml");
                Files.copy(Objects.requireNonNull(stream), baseline,
                        StandardCopyOption.REPLACE_EXISTING);
                var arguments = new ArrayList<String>();
                arguments.add("--config=" + baseline);
                arguments.addAll(List.of(args));
                return ConfigurationSource.readArguments(arguments.toArray(String[]::new),
                        getClass().getClassLoader());
            }
        }
        return ConfigurationSource.readArguments(args, getClass().getClassLoader());
    }

    private TrackingConfiguration load(ConfigurationSource source) throws Exception {
        var configuration = new TrackingConfiguration();
        configuration.loadPrepared(source.path(), source);
        return configuration;
    }

    private Path writeXml(String text) throws Exception {
        return Files.writeString(directory.resolve("server.xml"), text);
    }

    /**
     * Test tracking configuration used by {@code ConfigurationOverridesTest}, with {@code extend} operations.
     */
    private static final class TrackingConfiguration extends CoreConfiguration {

        private Map<String, String> extensions;

        @Override
        protected void extend(Map<String, String> extProperties) {
            extensions = Map.copyOf(extProperties);
        }
    }
}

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

    /**
     * Creates a test instance for JUnit.
     */
    ConfigurationOverridesTest() {
    }

    /**
     * Temporary directory supplied by JUnit.
     */
    @TempDir
    Path directory;

    /**
     * Tests overrides every scalar configuration key even when its xml section is missing.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void overridesEveryScalarConfigurationKeyEvenWhenItsXmlSectionIsMissing() throws Exception {
        var file = writeXml("<Server><Network><Transports><Transport name=\"game\" provider=\"nio-tcp\" port=\"8032\"/></Transports></Network></Server>");
        var args = new ArrayList<String>();
        args.add(file.toString());
        for (var key : CoreConfigurationType.values()) {
            if (!key.getValue().endsWith("-configuration")) {
                args.add("--" + key.getValue() + "=" + scalar(key));
            }
        }

        var source = read(args.toArray(String[]::new));
        var configuration = load(source);

        assertEquals(Set.of("override"), source.profiles());
        for (var key : CoreConfigurationType.values()) {
            if (!key.getValue().endsWith("-configuration")) {
                assertEquals(scalar(key), configuration.getString(key), key.getValue());
            }
        }
        assertEquals("<Server><Network><Transports><Transport name=\"game\" provider=\"nio-tcp\" port=\"8032\"/></Transports></Network></Server>", Files.readString(file));
    }

    /**
     * Checks shared overrides retain the validated form and extension values retain whitespace.
     *
     * @throws Exception if configuration loading fails
     */
    @Test
    void keepsCanonicalScalarsAndOpaqueExtensions() throws Exception {
        var config = load(read("--max-number-rooms= 12 ", "--keep-player-on-disconnection= false ",
                "--extension.greeting=  hello  "));
        assertEquals(12, config.getInt(CoreConfigurationType.PROP_MAX_NUMBER_ROOMS));
        assertFalse(config.getBoolean(CoreConfigurationType.PROP_KEEP_PLAYER_ON_DISCONNECTION));
        assertEquals("  hello  ", config.extensions.get("greeting"));
    }

    /**
     * Checks startup output includes public override fields and omits application values.
     *
     * @throws Exception if configuration loading fails
     */
    @Test
    void startupLogOnlyRendersCoreSettings() throws Exception {
        var source = read("--max-number-rooms=12", "--extension.greeting=opaque-extension-canary");
        String log = ConfigurationSource.startupLog(load(source), source);
        assertTrue(log.contains("\"PROP_MAX_NUMBER_ROOMS\" : \"12\""));
        assertTrue(log.contains("extension.greeting [overridden]"));
        assertFalse(log.contains("opaque-extension-canary"));
        assertFalse(source.formatStartupLog("malformed-private-rendering").contains("malformed-private-rendering"));
    }

    private static String scalar(CoreConfigurationType key) {
        return switch (key) {
            case PROFILE, SERVER_NAME, SERVER_ID, SERVER_VERSION_NAME -> "override";
            case SERVER_ADDRESS -> "127.0.0.1";
            case PROP_KEEP_PLAYER_ON_DISCONNECTION, NETWORK_PROP_REQUIRE_BOUNDED_TRANSFORMS -> "true";
            default -> "12";
        };
    }

    /**
     * Tests merges an explicit file and preserves empty values and equals signs.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void mergesAnExplicitFileAndPreservesEmptyValuesAndEqualsSigns() throws Exception {
        var file = writeXml("""
                <Server>
                  <Network><Transports><Transport name="game" provider="nio-tcp" port="8032"/></Transports></Network>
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

    /**
     * Tests overrides named endpoints and retains provider identity.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void overridesNamedEndpointsAndRetainsProviderIdentity() throws Exception {
        var config = load(read("--transport.motion.enabled=true", "--transport.motion.port=20005",
                "--transport.web.enabled=true", "--transport.web.port=8041", "--service.rest.enabled=true"));
        assertEquals(20005, config.configuredDatagrams().get("motion").settings().config().port());
        assertEquals(8041, config.configuredMessages().get("web").config().port());
        assertEquals("nio-tcp", config.configuredStreams().get("game").provider().id());
        var http = (HttpServiceConfiguration) config.get(CoreConfigurationType.NETWORK_HTTP);
        assertEquals("rest", http.name());
        assertEquals(9090, http.port());
        assertEquals("jetty-http", http.provider());
    }

    /**
     * Tests labels the supplied scalar and exact socket fields only in the startup log.
     *
     * @param newline fixture newline
     * @throws Exception if the fixture operation fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n"})
    void labelsTheSuppliedScalarAndExactSocketFieldsOnlyInTheStartupLog(String newline) throws Exception {
        var source = read("--server-name=Game Server", "--transport.game.port=8034", "--extension.greeting=Hello");
        var configuration = load(source);
        var json = configuration.toString();
        var rendered = json.replace("\r\n", "\n").replace("\n", newline);
        var log = source.formatStartupLog(rendered);

        assertTrue(log.contains("\"SERVER_NAME\" : \"Game Server\""), log);
        assertTrue(log.matches("(?s).*\"Game Server\",? \\[overridden\\].*"), log);
        assertTrue(source.description().contains("8034"));
        assertTrue(log.contains("extension.greeting [overridden]"), log);
        assertEquals(json, configuration.toString());
        assertFalse(json.contains("[overridden]"), json);
    }

    /**
     * Tests preserves the original log if no overrides were supplied.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void preservesTheOriginalLogIfNoOverridesWereSupplied() throws Exception {
        var source = read();
        var json = load(source).toString();
        assertEquals(json, source.formatStartupLog(json));
    }

    /**
     * Tests rejects invalid overrides.
     *
     * @param argument fixture argument
     */
    @ParameterizedTest
    @ValueSource(strings = {"--unknown=55", "--server-name", "--socket.udp.cache-size=2",
            "--socket.tcp.port=65536", "--socket.udp.enabled=maybe", "--socket.http.port=bad",
            "--socket.tcp.cache-size=0", "--extension.=value", "--config=not-present.xml"})
    void rejectsInvalidOverrides(String argument) {
        assertThrows(IllegalArgumentException.class, () -> read(argument));
    }

    /**
     * Tests transport selection defaults to primary nio when omitted.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void transportSelectionDefaultsToPrimaryNioWhenOmitted() throws Exception {
        var config = load(read());
        assertEquals(ResourceSizing.listenerConnections(config.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS),
            config.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS)),
            config.configuredStreams().get("game").maxConnections());
    }

    /**
     * Tests rejects duplicate and misplaced transport selection.
     *
     * @throws Exception if the fixture operation fails
     */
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

    /**
     * Tests reused configuration cannot retain old opt in selection.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void reusedConfigurationCannotRetainOldOptInSelection() throws Exception {
        var config = new CoreConfiguration();
        var staged = read("--transport.game.property.max-connections=32");
        config.loadPrepared(staged.path(), staged);
        var defaults = read();
        assertThrows(IllegalArgumentException.class,
                () -> config.loadPrepared(defaults.path(), defaults));
        config.clear();
        config.loadPrepared(defaults.path(), defaults);
        assertEquals(ResourceSizing.listenerConnections(config.getInt(CoreConfigurationType.PROP_MAX_NUMBER_PLAYERS),
            config.getInt(CoreConfigurationType.PROP_MAX_CONCURRENT_ADMISSIONS)),
            config.configuredStreams().get("game").maxConnections());
    }

    private ConfigurationSource read(String... args) throws Exception {
        boolean explicit = Arrays.stream(args).anyMatch(argument ->
                argument.startsWith("--config=") || !argument.startsWith("--"));
        if (!explicit) {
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

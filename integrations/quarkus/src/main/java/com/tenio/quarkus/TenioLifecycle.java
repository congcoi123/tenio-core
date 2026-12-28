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

package com.tenio.quarkus;

import com.tenio.core.ApplicationLauncher;
import com.tenio.core.server.Server;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;

/**
 * Starts and stops an embedded TenIO server with Quarkus.
 */
@Singleton
final class TenioLifecycle {

    /**
     * Prefix used for framework configuration override properties.
     */
    private static final String OVERRIDES_PREFIX = "tenio.overrides.";

    private final Config config;
    private final boolean enabled;
    private final Optional<String> configuration;
    private final Instance<TenioComponents> applicationComponents;
    private Server server;

    @Inject
    TenioLifecycle(Config config,
                   @ConfigProperty(name = "tenio.enabled", defaultValue = "false") boolean enabled,
                   @ConfigProperty(name = "tenio.config") Optional<String> configuration,
                   Instance<TenioComponents> applicationComponents) {
        this.config = config;
        this.enabled = enabled;
        this.configuration = configuration;
        this.applicationComponents = applicationComponents;
    }

    void onStartup(@Observes StartupEvent event) throws Exception {
        if (enabled) {
            var components = applicationComponents.isUnsatisfied() ? List.of() : applicationComponents.get().instances();
            var overrides = new HashMap<String, String>();
            for (var name : config.getPropertyNames()) {
                if (name.startsWith(OVERRIDES_PREFIX)) {
                    var value = config.getConfigValue(name).getValue();
                    if (value != null) {
                        overrides.put(name.substring(OVERRIDES_PREFIX.length()), value);
                    }
                }
            }
            server = ApplicationLauncher.startEmbedded(configuration.orElse(null), components, overrides);
        }
    }

    void onShutdown(@Observes ShutdownEvent event) {
        if (server != null) {
            server.shutdown();
        }
    }
}

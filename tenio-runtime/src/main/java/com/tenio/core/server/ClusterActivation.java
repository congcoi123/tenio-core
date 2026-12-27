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

package com.tenio.core.server;

import com.tenio.core.bootstrap.BootstrapHandler;
import com.tenio.core.cluster.ClusterProvider;
import com.tenio.core.cluster.ClusterService;
import com.tenio.core.handler.event.EventClusterLifecycle;
import com.tenio.core.handler.event.EventClusterRequest;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import org.w3c.dom.Element;

/** Owns the optional service between profile selection, server startup and teardown. */
final class ClusterActivation implements AutoCloseable {

    private final ClusterService service;
    private final List<EventClusterLifecycle> observers;
    private boolean ready;

    private ClusterActivation(ClusterService service, List<EventClusterLifecycle> observers) {
        this.service = service;
        this.observers = observers;
    }

    static ClusterActivation prepare(Element element, BootstrapHandler bootstrap) {
        if (element == null) {
            return null;
        }
        var observers = bootstrap.activeBeans(EventClusterLifecycle.class);
        try {
            var handlers = bootstrap.activeBeans(EventClusterRequest.class);
            if (handlers.size() != 1) {
                throw new IllegalArgumentException("Enabled Cluster requires exactly one active EventClusterRequest "
                        + "handler. Check startup profiles and docs/cluster.md.");
            }
            String name = element.getAttribute("provider");
            var providers = ServiceLoader.load(ClusterProvider.class).stream()
                    .map(ServiceLoader.Provider::get).filter(provider -> provider.id().equals(name)).toList();
            if (providers.size() != 1) {
                throw new IllegalArgumentException("Enabled Cluster requires one matching Cluster provider. "
                        + "Check the tenio-cluster JAR and docs/cluster.md.");
            }
            return new ClusterActivation(providers.getFirst().prepare(element, handlers.getFirst()), observers);
        } catch (RuntimeException | ServiceConfigurationError failure) {
            failed(observers, failure);
            throw failure;
        }
    }

    private static void failed(List<EventClusterLifecycle> observers, Throwable cause) {
        for (var observer : observers) {
            try {
                observer.onClusterFailure();
            } catch (RuntimeException failure) {
                cause.addSuppressed(failure);
            }
        }
    }

    void start() {
        service.start();
    }

    void ready() {
        service.activate();
        ready = true;
        for (var observer : observers) {
            observer.onClusterReady(service);
        }
    }

    void abort(Throwable cause) {
        failed(observers, cause);
    }

    @Override
    public void close() {
        service.close();
        if (ready) {
            ready = false;
            for (var observer : observers) {
                try {
                    observer.onClusterShutdown();
                } catch (RuntimeException ignored) {
                    // Observer failures cannot prevent the remaining Core services from stopping.
                }
            }
        }
    }
}

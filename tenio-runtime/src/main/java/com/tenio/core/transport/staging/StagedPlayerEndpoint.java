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

package com.tenio.core.transport.staging;

import com.tenio.core.transport.api.DrainableStreamTransportProvider;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * An explicitly enabled loopback staging facade for a protocol application.
 * It never changes production route selection or grants a player identity.
 *
 * @since 2.0.0
 */
public final class StagedPlayerEndpoint {
    private final StagedPlayerDirectory directory;
    private final StagedTcpPacketEndpoint endpoint;

    /**
     * Bounds for an isolated staging run. Constructing settings never opens a listener.
     *
     * @param enabled whether the opt-in endpoint may be created
     * @param port listener port; zero requests an available port
     * @param maxConnections maximum simultaneous owned connections
     * @param maxChunks maximum queued input chunks per route
     * @param maxBytes maximum queued input bytes per route
     */
    public record Settings(boolean enabled, int port, int maxConnections, int maxChunks,
                        int maxBytes) {
        /**
         * Validates the loopback listening port and positive capacity limits.
         */
        public Settings {
            if (port < 0 || port > 65_535 || maxConnections < 1 || maxChunks < 1 || maxBytes < 1) {
                throw new IllegalArgumentException("Invalid staging endpoint bounds");
            }
        }

        /**
         * Reports default disabled settings.
         *
         * @return default disabled settings
         */
        public static Settings disabled() {
            return new Settings(false, 0, 16, 16, 64 * 1024);
        }
    }

    /** The caller supplies protocol handling and is responsible for authenticating identities. */
    @FunctionalInterface
    public interface ApplicationFactory {
        /**
         * Creates the application binding associated with this newly admitted physical connection.
         *
         * @param connection physical reply and close handle, which may be used for pre-association
         *                   protocol messages only under the caller's policy
         * @param player application session handle for approved association and fenced player writes
         * @return the application's byte and close handling
         */
        StagedTcpPacketEndpoint.ApplicationBinding open(
                StagedTcpPacketEndpoint.ApplicationConnection connection,
                StagedPlayerDirectory.Attachment player);
    }

    private StagedPlayerEndpoint(DrainableStreamTransportProvider provider, Settings settings,
            Executor executor, ApplicationFactory factory,
            Consumer<Throwable> errors, StagedTcpPacketEndpoint.DrainPolicy drainPolicy) {
        Objects.requireNonNull(factory, "staged applicationFactory");
        directory = new StagedPlayerDirectory(Math.max(1024, settings.maxConnections()));
        endpoint = StagedTcpPacketEndpoint.withApplicationLifecycle(provider, settings.port(),
                settings.maxConnections(), settings.maxChunks(), settings.maxBytes(), executor,
                connection -> bind(connection, factory), errors, drainPolicy);
    }

    /**
     * Makes a staging endpoint only when explicitly enabled. Binding requires a later start call.
     *
     * @param provider explicitly selected provider supporting bounded stream drain
     * @param settings explicit staging configuration
     * @param executor asynchronous application executor
     * @param factory lifecycle-aware protocol application factory
     * @param errors listener for staging failures
     * @return an explicit localhost staging endpoint, or empty when disabled
     */
    public static Optional<StagedPlayerEndpoint> createIfEnabled(DrainableStreamTransportProvider provider,
            Settings settings, Executor executor,
            ApplicationFactory factory, Consumer<Throwable> errors) {
        return createIfEnabled(provider, settings, executor, factory, errors,
                StagedTcpPacketEndpoint.DrainPolicy.defaults());
    }

    /**
     * Creates the explicit staging endpoint with a chosen physical socket drain limit.
     *
     * @param provider explicitly selected provider supporting bounded stream drain
     * @param settings explicit staging configuration
     * @param executor asynchronous application executor
     * @param factory lifecycle-aware protocol application factory
     * @param errors listener for staging failures
     * @param drainPolicy socket limit separate from any application cleanup or observer deadline
     * @return a staging endpoint or empty when disabled
     */
    public static Optional<StagedPlayerEndpoint> createIfEnabled(DrainableStreamTransportProvider provider,
            Settings settings, Executor executor,
            ApplicationFactory factory, Consumer<Throwable> errors,
            StagedTcpPacketEndpoint.DrainPolicy drainPolicy) {
        Objects.requireNonNull(settings, "settings");
        return settings.enabled()
                ? Optional.of(new StagedPlayerEndpoint(provider, settings, executor, factory, errors, drainPolicy))
                : Optional.empty();
    }

    private StagedTcpPacketEndpoint.ApplicationBinding bind(
            StagedTcpPacketEndpoint.ApplicationConnection connection, ApplicationFactory factory) {
        var player = directory.attach(connection.id(), connection);
        final StagedTcpPacketEndpoint.ApplicationBinding application;
        try {
            application = Objects.requireNonNull(factory.open(connection, player), "application binding");
        } catch (RuntimeException | Error failure) {
            player.retire();
            throw failure;
        }
        return new StagedTcpPacketEndpoint.ApplicationBinding() {
            @Override
            public void onBytes(byte[] bytes) {
                if (player.acceptsInput()) {
                    application.onBytes(bytes);
                } else {
                    connection.closeAsync();
                }
            }

            @Override
            public void onClosed(Throwable cause) {
                player.retire();
                application.onClosed(cause);
            }
        };
    }

    /**
     * Reports completion of the explicit loopback bind.
     *
     * @return completion of the explicit loopback bind
     */
    public CompletionStage<Void> start() {
        return endpoint.start();
    }

    /**
     * Reports completion of socket drain and application cleanup.
     *
     * @return completion of socket drain and application cleanup
     */
    public CompletionStage<Void> stop() {
        return endpoint.stop();
    }

    /**
     * Requests stop and limits this observer's wait. A timeout does not cancel
     * cleanup or declare the endpoint stopped. Call {@link #stop()} to await
     * the real outcome before disposing of the application executor.
     *
     * @param maximumWait positive maximum wait for this observation
     * @return the stop outcome or this observer's timeout
     */
    public CompletionStage<Void> stopWithin(Duration maximumWait) {
        long nanos = Objects.requireNonNull(maximumWait, "maximumWait").toNanos();
        if (nanos <= 0) {
            throw new IllegalArgumentException("Positive staging shutdown wait is required");
        }
        return stop().toCompletableFuture().orTimeout(nanos, TimeUnit.NANOSECONDS)
                .minimalCompletionStage();
    }

    /**
     * Reports aggregate route counters for this endpoint.
     *
     * @return aggregate route counters for this endpoint
     */
    public StagedTcpPacketEndpoint.RouteSnapshot routeSnapshot() {
        return endpoint.routeSnapshot();
    }

    /**
     * Reports retired routes whose primary outcome was a socket-drain deadline.
     *
     * @return retired routes whose primary outcome was a socket-drain deadline
     */
    public long retiredAfterDrainDeadline() {
        return endpoint.retiredAfterDrainDeadline();
    }

    /**
     * Reports aggregate logical identity counters for this endpoint.
     *
     * @return aggregate logical identity counters for this endpoint
     */
    public StagedPlayerDirectory.IdentitySnapshot identitySnapshot() {
        return directory.identitySnapshot();
    }

    /**
     * Removes dormant staging identity state, without detaching an active owner.
     *
     * @param approvedPlayerId canonical identity already known to the application
     * @return whether the dormant record was removed
     */
    public boolean forgetDormant(String approvedPlayerId) {
        return directory.forget(approvedPlayerId);
    }

    /**
     * Reports number of routes still awaiting full retirement.
     *
     * @return number of routes still awaiting full retirement
     */
    public int activeRoutes() {
        return endpoint.activeRoutes();
    }

    /**
     * Reports current loopback address, when started.
     *
     * @return current loopback address, when started
     */
    public Optional<InetSocketAddress> localAddress() {
        return endpoint.localAddress();
    }

    /**
     * Reads the current physical owner. This does not resolve or authenticate identity.
     *
     * @param approvedPlayerId canonical identity already known to the application
     * @return current staging ownership
     */
    public Optional<StagedPlayerDirectory.Owner> owner(String approvedPlayerId) {
        return directory.owner(approvedPlayerId);
    }
}

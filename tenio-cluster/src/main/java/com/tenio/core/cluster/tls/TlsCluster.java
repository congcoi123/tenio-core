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

package com.tenio.core.cluster.tls;

import com.tenio.core.cluster.ClusterPayload;
import com.tenio.core.cluster.ClusterRequest;
import com.tenio.core.cluster.ClusterService;
import com.tenio.core.cluster.PeerStatistics;
import com.tenio.core.cluster.tls.TlsClusterProvider.Peer;
import com.tenio.core.handler.event.EventClusterRequest;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.LongAdder;

/**
 * One authenticated exchange per socket. Separate gates preserve inbound progress during outgoing traffic.
 * The accept loop reserves inbound capacity before accepting a socket, including while a previous exchange closes.
 */
final class TlsCluster implements ClusterService {

    /**
     * Maximum route identifier length in the TLS envelope.
     */
    private static final int MAX_ROUTE_BYTES = 128;
    /**
     * Version of the cluster envelope protocol.
     */
    private static final int VERSION = 1;

    private final SSLServerSocketFactory serverSocketFactory;
    private final SSLSocketFactory socketFactory;
    private final InetSocketAddress bind;
    private final Map<String, Peer> peers;
    private final Map<X509Certificate, String> peerIdsByCertificate;
    private final EventClusterRequest responder;
    private final int maximum;
    private final int timeout;
    private final Semaphore inbound;
    private final Semaphore outbound;
    private final Semaphore subscriptions;
    private final Map<String, Counters> counters;
    private final Set<SSLSocket> sockets;
    private final ExecutorService workers;
    private final ScheduledThreadPoolExecutor timer;
    private SSLServerSocket listener;
    private volatile boolean active;

    TlsCluster(SSLContext context, InetSocketAddress bind, Map<String, Peer> peers,
               EventClusterRequest responder, int capacity, int maximum, int timeout) {
        this.counters = new ConcurrentHashMap<>();
        this.sockets = ConcurrentHashMap.newKeySet();
        this.workers = Executors.newVirtualThreadPerTaskExecutor();
        this.timer = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().daemon().name("tenio-cluster-deadlines").factory());
        serverSocketFactory = context.getServerSocketFactory();
        socketFactory = context.getSocketFactory();
        this.bind = bind;
        this.peers = Map.copyOf(peers);
        var peerIds = new HashMap<X509Certificate, String>();
        this.peers.forEach((id, peer) -> {
            if (peerIds.putIfAbsent(peer.certificate(), id) != null) {
                throw new IllegalArgumentException("Duplicate Cluster peer certificate");
            }
        });
        peerIdsByCertificate = Map.copyOf(peerIds);
        this.responder = Objects.requireNonNull(responder);
        this.maximum = maximum;
        this.timeout = timeout;
        inbound = new Semaphore(capacity);
        outbound = new Semaphore(capacity);
        subscriptions = new Semaphore(capacity);
        timer.setRemoveOnCancelPolicy(true);
        peers.keySet().forEach(id -> counters.put(id, new Counters()));
    }

    private static X509Certificate identity(SSLSocket socket) throws Exception {
        var certificate = (X509Certificate) socket.getSession().getPeerCertificates()[0];
        certificate.checkValidity();
        return certificate;
    }

    private static long remaining(long end) {
        return end - System.nanoTime();
    }

    private static void discard(SSLSocket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // The exchange has already been abandoned.
        }
    }

    @Override
    public synchronized void start() {
        if (listener != null || workers.isShutdown()) {
            throw new IllegalStateException("Cluster already started or closed");
        }
        try {
            listener = (SSLServerSocket) serverSocketFactory.createServerSocket();
            listener.setEnabledProtocols(new String[]{"TLSv1.3"});
            listener.setNeedClientAuth(true);
            listener.bind(bind, inbound.availablePermits());
        } catch (IOException | RuntimeException failure) {
            close();
            throw new IllegalStateException("Cluster bind failed. Check Cluster address and port in docs/cluster.md.",
                failure);
        }
    }

    @Override
    public synchronized void activate() {
        if (listener == null || workers.isShutdown() || active) {
            throw new IllegalStateException("Cluster endpoint cannot activate");
        }
        active = true;
        try {
            workers.execute(this::accept);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    private void accept() {
        while (active) {
            try {
                // A completed reply can reach its peer before our TLS close finishes. Reserve a
                // slot before accepting the next socket instead of rejecting that legitimate request.
                inbound.acquire();
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            }

            boolean handedOff = false;
            try {
                if (!active) {
                    return;
                }
                SSLSocket socket = (SSLSocket) listener.accept();
                long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
                handedOff = submit(socket, () -> serve(socket, end));
            } catch (IOException | RuntimeException failure) {
                if (active) {
                    close();
                }
                return;
            } finally {
                // The worker retains the slot through socket retirement; all other paths release it here.
                if (!handedOff) {
                    inbound.release();
                }
            }
        }
    }

    private synchronized boolean submit(SSLSocket socket, Runnable operation) {
        if (!active) {
            discard(socket);
            return false;
        }
        sockets.add(socket);
        try {
            workers.execute(operation);
            return true;
        } catch (RuntimeException | Error failure) {
            sockets.remove(socket);
            discard(socket);
            throw failure;
        }
    }

    private void serve(SSLSocket socket, long end) {
        try (socket) {
            long left = remaining(end);
            if (!active || left <= 0) {
                return;
            }
            var expiry = timer.schedule(() -> discard(socket), left, TimeUnit.NANOSECONDS);
            try {
                socket.setSoTimeout(timeout);
                socket.startHandshake();
                X509Certificate remote = identity(socket);
                String sender = peerIdsByCertificate.get(remote);
                if (sender == null) {
                    return;
                }
                var peer = peers.get(sender);
                var input = new DataInputStream(socket.getInputStream());
                var output = new DataOutputStream(socket.getOutputStream());
                if (input.readInt() != VERSION) {
                    return;
                }
                int routeLength = input.readUnsignedByte();
                if (routeLength == 0 || routeLength > MAX_ROUTE_BYTES) {
                    return;
                }
                byte[] routeBytes = new byte[routeLength];
                input.readFully(routeBytes);
                String route = new String(routeBytes, StandardCharsets.US_ASCII);
                if (!peer.routes().contains(route)) {
                    return;
                }
                var request = new ClusterRequest(route, read(input));
                if (!active || remaining(end) <= 0) {
                    return;
                }
                var response = responder.onClusterRequest(sender, request).toCompletableFuture();
                try {
                    var payload = response.get(remaining(end), TimeUnit.NANOSECONDS);
                    if (active && remaining(end) > 0) {
                        output.writeInt(VERSION);
                        write(output, payload);
                    }
                } finally {
                    response.cancel(true);
                }
            } finally {
                expiry.cancel(false);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception rejected) {
            // Authentication, policy and application failures terminate only this exchange.
        } finally {
            sockets.remove(socket);
            inbound.release();
        }
    }

    private ClusterPayload read(DataInputStream input) throws IOException {
        int length = input.readInt();
        if (length < 0 || length > maximum) {
            throw new IOException("Invalid cluster payload size");
        }
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new ClusterPayload(ByteBuffer.wrap(bytes));
    }

    private void write(DataOutputStream output, ClusterPayload payload) throws IOException {
        if (payload.size() > maximum) {
            throw new IOException("Cluster response exceeds max-bytes");
        }
        byte[] bytes = new byte[payload.size()];
        payload.bytes().get(bytes);
        output.writeInt(bytes.length);
        output.write(bytes);
        output.flush();
    }

    @Override
    public CompletableFuture<ClusterPayload> request(String peerId, ClusterRequest request, Duration limit) {
        long started = System.nanoTime();
        Objects.requireNonNull(request);
        if (peerId.isBlank() || limit.isNegative() || limit.isZero()) {
            throw new IllegalArgumentException("Expected a peer and a positive timeout");
        }
        Peer peer = peers.get(peerId);
        if (peer == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unknown cluster peer"));
        }
        TlsClusterProvider.route(request.route());
        var stats = counters.get(peerId);
        if (!active || request.payload().size() > maximum || !outbound.tryAcquire()) {
            stats.rejected.increment();
            return CompletableFuture.failedFuture(new RejectedExecutionException("Cluster admission rejected"));
        }
        long end = started + (limit.compareTo(Duration.ofMillis(timeout)) < 0
            ? limit.toNanos() : TimeUnit.MILLISECONDS.toNanos(timeout));
        var result = new CompletableFuture<ClusterPayload>();
        stats.pending.increment();
        boolean handedOff = false;
        try {
            var socket = (SSLSocket) socketFactory.createSocket();
            result.whenComplete((value, error) -> discard(socket));
            handedOff = submit(socket, () -> exchange(socket, peer, request, started, end, result, stats));
            if (!handedOff) {
                result.completeExceptionally(new RejectedExecutionException("Cluster stopped"));
            }
        } catch (IOException | RuntimeException failure) {
            result.completeExceptionally(failure);
        } finally {
            if (!handedOff) {
                stats.failed.increment();
                stats.pending.decrement();
                outbound.release();
            }
        }
        return result;
    }

    private void exchange(SSLSocket socket, Peer peer, ClusterRequest request, long started, long end,
                          CompletableFuture<ClusterPayload> result, Counters stats) {
        ClusterPayload payload = null;
        Exception error = null;
        try (socket) {
            long left = remaining(end);
            if (left <= 0 || !active) {
                throw new TimeoutException("Cluster exchange did not start before retirement");
            }
            var expiry = timer.schedule(() -> discard(socket), left, TimeUnit.NANOSECONDS);
            try {
                socket.setEnabledProtocols(new String[]{"TLSv1.3"});
                socket.setSoTimeout(timeout);
                socket.connect(peer.address(), timeout);
                socket.startHandshake();
                if (!peer.certificate().equals(identity(socket))) {
                    throw new IOException("Unexpected cluster identity");
                }
                if (!active || result.isCancelled() || remaining(end) <= 0) {
                    throw new TimeoutException("Cluster exchange retired before request write");
                }
                var output = new DataOutputStream(socket.getOutputStream());
                output.writeInt(VERSION);
                byte[] route = request.route().getBytes(StandardCharsets.US_ASCII);
                output.writeByte(route.length);
                output.write(route);
                write(output, request.payload());
                stats.sent.add(request.payload().size());
                var input = new DataInputStream(socket.getInputStream());
                if (input.readInt() != VERSION) {
                    throw new IOException("Incompatible cluster response");
                }
                payload = read(input);
                stats.received.add(payload.size());
            } finally {
                expiry.cancel(false);
            }
        } catch (Exception failure) {
            error = failure;
        } finally {
            sockets.remove(socket);
            stats.pending.decrement();
            stats.elapsed.add(System.nanoTime() - started);
            outbound.release();
        }
        if (remaining(end) <= 0) {
            error = new TimeoutException("Cluster request timed out");
        }
        if (error == null && active && !result.isCancelled()) {
            stats.completed.increment();
            result.complete(payload);
        } else {
            stats.failed.increment();
            result.completeExceptionally(error == null ? new IOException("Cluster stopped") : error);
        }
    }

    @Override
    public Flow.Publisher<ClusterPayload> snapshots(String peerId, ClusterRequest snapshot, Duration limit) {
        return subscriber -> {
            var stream = new SnapshotSubscription(subscriber, () -> request(peerId, snapshot, limit));
            subscriber.onSubscribe(stream);
            boolean admitted = false;
            synchronized (this) {
                if (active && subscriptions.tryAcquire()) {
                    try {
                        workers.execute(() -> {
                            try {
                                stream.run();
                            } finally {
                                subscriptions.release();
                            }
                        });
                        admitted = true;
                    } catch (RejectedExecutionException rejected) {
                        // Reject the subscription outside the lifecycle monitor.
                    } finally {
                        if (!admitted) {
                            subscriptions.release();
                        }
                    }
                }
            }
            if (!admitted) {
                stream.reject();
            }
        };
    }

    @Override
    public PeerStatistics statistics(String peerId) {
        Counters stats = counters.get(peerId);
        if (stats == null) {
            throw new IllegalArgumentException("Unknown cluster peer");
        }
        return new PeerStatistics(stats.completed.sum(), stats.failed.sum(), stats.rejected.sum(),
            stats.pending.sum(), stats.sent.sum(), stats.received.sum(), stats.elapsed.sum());
    }

    @Override
    public synchronized void close() {
        active = false;
        if (listener != null) {
            try {
                listener.close();
            } catch (IOException ignored) {
                // Continue closing existing peer exchanges.
            }
        }
        sockets.forEach(TlsCluster::discard);
        workers.shutdownNow();
        timer.shutdownNow();
    }

    /**
     * Per-peer counters updated by concurrent request workers.
     */
    private static final class Counters {

        private final LongAdder completed;
        private final LongAdder failed;
        private final LongAdder rejected;
        private final LongAdder pending;
        private final LongAdder sent;
        private final LongAdder received;
        private final LongAdder elapsed;

        /**
         * Initializes independent cluster request and payload statistic accumulators.
         */
        private Counters() {
            this.completed = new LongAdder();
            this.failed = new LongAdder();
            this.rejected = new LongAdder();
            this.pending = new LongAdder();
            this.sent = new LongAdder();
            this.received = new LongAdder();
            this.elapsed = new LongAdder();
        }
    }
}

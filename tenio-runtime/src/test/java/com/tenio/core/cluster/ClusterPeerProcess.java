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

package com.tenio.core.cluster;

import com.tenio.core.ApplicationLauncher;
import com.tenio.core.bootstrap.annotation.EventHandler;
import com.tenio.core.cluster.ClusterClient;
import com.tenio.core.cluster.ClusterPayload;
import com.tenio.core.cluster.ClusterRequest;
import com.tenio.core.handler.event.EventClusterLifecycle;
import com.tenio.core.handler.event.EventClusterRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Scanner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

/** Packaged embedded Cluster peer driven by the headless process workload. */
public final class ClusterPeerProcess {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 12;
    private ClusterPeerProcess() {
    }

    /**
     * Starts the peer and processes workload commands.
     * @param args configuration path and handler selection
     * @throws Exception if the process cannot start
     */
    public static void main(String[] args) throws Exception {
        var handler = new Handler();
        var beans = new ArrayList<>();
        if (!args[1].equals("missing")) {
            beans.add(handler);
        }
        if (args[1].equals("duplicate") || args[1].equals("inactive")) {
            beans.add(new Second());
        }
        var server = ApplicationLauncher.startEmbedded(args[0], beans);
        System.out.println("CLUSTER_READY");
        try (var commands = new Scanner(System.in, StandardCharsets.UTF_8)) {
            while (commands.hasNextLine()) {
                var command = commands.nextLine().split(" ");
                switch (command[0]) {
                    case "stop" -> { return; }
                    case "request" -> handler.request(command[1], command[2], command[3], Long.parseLong(command[4]));
                    case "snapshots" -> handler.snapshots(command[1]);
                    case "status" -> System.out.println("CLUSTER_ENABLED " + (handler.client != null));
                    default -> throw new IllegalArgumentException("Invalid fixture command");
                }
            }
        } finally {
            server.shutdown();
        }
    }

    /** Active responder and local lifecycle observer. */
    @EventHandler
    public static final class Handler implements EventClusterRequest, EventClusterLifecycle {
        private ClusterClient client;

        /** Creates the active fixture responder. */
        public Handler() {
        }

        @Override
        public CompletionStage<ClusterPayload> onClusterRequest(String peer, ClusterRequest request) {
            if (request.route().equals("wait")) {
                System.out.println("CLUSTER_INBOUND_WAIT");
                return new CompletableFuture<>();
            }
            return CompletableFuture.completedFuture(payload(peer + "/" + decode(request.payload())));
        }

        @Override
        public void onClusterReady(ClusterClient messaging) {
            client = messaging;
        }

        @Override
        public void onClusterFailure() {
            System.out.println("CLUSTER_FAILURE");
        }

        @Override
        public void onClusterShutdown() {
            System.out.println("CLUSTER_SHUTDOWN");
        }

        private void request(String peer, String route, String value, long millis) {
            client.request(peer, new ClusterRequest(route, payload(value)), Duration.ofMillis(millis))
                    .whenComplete((result, failure) -> System.out.println("CLUSTER_RESULT " + value + " "
                            + (failure == null ? decode(result) : failure.getClass().getSimpleName())));
        }

        private void snapshots(String peer) throws InterruptedException {
            var stream = client.snapshots(peer, new ClusterRequest("echo", payload("snapshot")),
                    Duration.ofSeconds(5));
            var complete = new CountDownLatch(1);
            stream.subscribe(new Flow.Subscriber<ClusterPayload>() {
                private Flow.Subscription subscription;
                private int count;

                @Override
                public void onSubscribe(Flow.Subscription value) {
                    subscription = value;
                    value.request(2);
                }

                @Override
                public void onNext(ClusterPayload value) {
                    if (++count == 2) {
                        subscription.cancel();
                        System.out.println("CLUSTER_SNAPSHOTS " + decode(value));
                        complete.countDown();
                    }
                }

                @Override
                public void onError(Throwable error) {
                    System.out.println("CLUSTER_SNAPSHOT_ERROR " + error);
                    complete.countDown();
                }

                @Override
                public void onComplete() {
                    complete.countDown();
                }
            });
            if (!complete.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Snapshots did not complete");
            }
        }

        private static ClusterPayload payload(String value) {
            return new ClusterPayload(StandardCharsets.UTF_8.encode(value));
        }

        private static String decode(ClusterPayload value) {
            return StandardCharsets.UTF_8.decode(value.bytes()).toString();
        }
    }

    /** Second responder enabled by a separate profile. */
    @EventHandler(profile = "second")
    public static final class Second implements EventClusterRequest {
        /** Creates an alternate fixture responder. */
        public Second() {
        }

        @Override
        public CompletionStage<ClusterPayload> onClusterRequest(String peer, ClusterRequest request) {
            return CompletableFuture.completedFuture(request.payload());
        }
    }
}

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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

/**
 * Serializes subscriber callbacks and spends one demand credit per fresh snapshot.
 */
final class SnapshotSubscription implements Flow.Subscription {

    private final Flow.Subscriber<? super ClusterPayload> subscriber;
    private final Supplier<CompletableFuture<ClusterPayload>> fetch;
    private long demand;
    private boolean cancelled;
    private boolean invalid;
    private CompletableFuture<ClusterPayload> pending;

    SnapshotSubscription(Flow.Subscriber<? super ClusterPayload> subscriber,
                         Supplier<CompletableFuture<ClusterPayload>> fetch) {
        this.subscriber = subscriber;
        this.fetch = fetch;
    }

    @Override
    public synchronized void request(long count) {
        if (cancelled || invalid) {
            return;
        }
        if (count < 1) {
            invalid = true;
            if (pending != null) {
                pending.cancel(true);
            }
        } else {
            demand = count > Long.MAX_VALUE - demand ? Long.MAX_VALUE : demand + count;
        }
        notifyAll();
    }

    @Override
    public synchronized void cancel() {
        cancelled = true;
        if (pending != null) {
            pending.cancel(true);
        }
        notifyAll();
    }

    void reject() {
        fail(new RejectedExecutionException("Cluster subscription capacity exhausted or stopped"));
    }

    private void fail(Exception failure) {
        synchronized (this) {
            if (cancelled) {
                return;
            }
            cancel();
            if (invalid) {
                failure = new IllegalArgumentException("Snapshot demand must be positive");
            }
        }
        subscriber.onError(failure);
    }

    void run() {
        try {
            while (true) {
                synchronized (this) {
                    while (demand == 0 && !cancelled && !invalid) {
                        wait();
                    }
                    if (cancelled) {
                        return;
                    }
                    if (invalid) {
                        throw new IllegalArgumentException("Snapshot demand must be positive");
                    }
                    demand--;
                    pending = fetch.get();
                }
                ClusterPayload value = pending.get();
                synchronized (this) {
                    pending = null;
                    if (cancelled) {
                        return;
                    }
                    if (invalid) {
                        throw new IllegalArgumentException("Snapshot demand must be positive");
                    }
                }
                subscriber.onNext(value);
            }
        } catch (Exception failure) {
            fail(failure);
        }
    }
}

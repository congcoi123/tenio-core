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

package com.tenio.common.benchmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenio.common.data.ImmutableSnapshot;
import com.tenio.common.data.msgpack.MsgPackUtility;
import com.tenio.common.data.zero.utility.ZeroUtility;
import com.tenio.common.logger.pool.StringBuilderPool;
import com.tenio.common.task.Task;
import com.tenio.common.task.implement.TaskManagerImpl;
import com.tenio.common.utility.ClassLoaderUtility;
import com.tenio.common.worker.WorkerPool;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntToLongFunction;
import org.junit.jupiter.api.Test;

/** Bounded headless workload runner; activated explicitly by the benchmarks Maven profile. */
class CommonBenchmarkTest {

    /** Measured codec and snapshot operations in the quick workload. */
    private static final int QUICK_OPERATIONS = 10_000;
    /** Measured codec and snapshot operations in the extended workload. */
    private static final int EXTENDED_OPERATIONS = 100_000;
    /** Warmup operations per sequential workload. */
    private static final int WARMUP_OPERATIONS = 1_000;
    /** Parallel caller count used during pool and worker pressure. */
    private static final int CALLERS = 8;
    /** Timeout for finite headless workloads in seconds. */
    private static final int WAIT_SECONDS = 30;
    /** Live scheduled task lifetime in seconds before it would fire without cancellation. */
    private static final int TASK_DELAY_SECONDS = 60;
    /** Smaller operation divisor for startup and scheduler checks. */
    private static final int CONTROL_DIVISOR = 100;

    @Test
    void runCatalogue() throws Exception {
        int operations = "extended".equals(System.getProperty("tenio.benchmark.suite"))
                ? EXTENDED_OPERATIONS : QUICK_OPERATIONS;
        var zero = ZeroUtility.newZeroMap().putInteger("id", 1)
                .putString("name", "Shrine 日本語")
                .putIntegerArray("points", List.of(1, 2, 3, 4))
                .putZeroMap("nested", ZeroUtility.newZeroMap().putBoolean("active", true))
                .putByteArray("binary", new byte[128]);
        var message = MsgPackUtility.newMsgPackMap().putInteger("id", 1)
                .putString("name", "Shrine 日本語").putIntegerArray("points", new int[]{1, 2, 3, 4})
                .putMsgPackMap("nested", MsgPackUtility.newMsgPackMap().putBoolean("active", true))
                .putByteArray("binary", new byte[128]);

        measure("Serialization", "Zero round trip", operations, index -> {
            var decoded = ZeroUtility.binariesToMap(zero.toBinaries());
            return decoded.getInteger("id") + decoded.getIntegerArray("points").size()
                    + (decoded.getZeroMap("nested").getBoolean("active") ? 1 : 0);
        }, operations * 6L);
        measure("Serialization", "MessagePack round trip", operations, index -> {
            var decoded = MsgPackUtility.deserialize(message.toBinaries());
            return decoded.getInteger("id") + decoded.getIntegerArray("points").length
                    + (decoded.getMsgPackMap("nested").getBoolean("active") ? 1 : 0);
        }, operations * 6L);
        var snapshot = zero.getReadonlyZeroMap();
        measure("Snapshots", "Detached Zero reads", operations, index -> {
            var child = snapshot.getZeroMap("nested");
            child.putBoolean("active", false);
            byte[] encoded = snapshot.toBinaries();
            return encoded.length + (snapshot.getZeroMap("nested").getBoolean("active") ? 1 : 0);
        }, (snapshot.toBinaries().length + 1L) * operations);
        var source = Map.<String, Object>of("data", new int[]{1, 2, 3, 4}, "ready", true);
        measure("Snapshots", "Immutable generic copy", operations, index ->
                ((List<?>) ImmutableSnapshot.ofMap(source).get("data")).size(), operations * 4L);

        pool(operations);
        worker(operations);
        scheduler(Math.max(1, operations / CONTROL_DIVISOR));
        int discoveries = Math.max(1, operations / CONTROL_DIVISOR);
        final long started = System.nanoTime();
        int discovered = 0;
        for (int i = 0; i < discoveries; i++) {
            var classes = ClassLoaderUtility.getClasses("com.tenio.common.data.zero");
            assertTrue(classes.stream().anyMatch(type -> type.getName().endsWith("ZeroUtility")));
            discovered += classes.size();
        }
        assertTrue(discovered > 0);
        report("Startup discovery", "Class discovery", discoveries, started, discovered);
    }

    private static void measure(String category, String label, int count,
            IntToLongFunction operation, long expected) {
        for (int i = 0; i < WARMUP_OPERATIONS; i++) {
            operation.applyAsLong(i);
        }
        final long started = System.nanoTime();
        long sink = 0;
        for (int i = 0; i < count; i++) {
            sink += operation.applyAsLong(i);
        }
        assertEquals(expected, sink);
        report(category, label, count, started, sink);
    }

    private static void pool(int count) throws Exception {
        var pool = StringBuilderPool.getInstance();
        pool.cleanup();
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(CALLERS);
        var futures = new ArrayList<Future<Integer>>();
        int perCaller = count / CALLERS;
        try {
            for (int worker = 0; worker < CALLERS; worker++) {
                futures.add(executor.submit(() -> {
                    assertTrue(start.await(WAIT_SECONDS, TimeUnit.SECONDS));
                    int total = 0;
                    for (int i = 0; i < perCaller; i++) {
                        var builder = pool.get();
                        try {
                            builder.append("payload");
                            total += builder.length();
                        } finally {
                            pool.repay(builder);
                        }
                    }
                    return total;
                }));
            }
            final long started = System.nanoTime();
            start.countDown();
            long sink = 0;
            for (var future : futures) {
                sink += future.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
            int actual = perCaller * CALLERS;
            assertEquals("payload".length() * (long) actual, sink);
            assertEquals(pool.getPoolSize(), pool.getAvailableSlot());
            report("Concurrency", "Builder borrow and repay", actual, started, sink);
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
            pool.cleanup();
        }
    }

    private static void worker(int count) throws InterruptedException {
        var worker = new WorkerPool("benchmark", CALLERS, count);
        var executed = new CountDownLatch(count);
        var applied = new AtomicInteger();
        try {
            final long started = System.nanoTime();
            for (int i = 0; i < count; i++) {
                worker.execute(() -> {
                    applied.incrementAndGet();
                    executed.countDown();
                }, "benchmark");
            }
            assertTrue(executed.await(WAIT_SECONDS, TimeUnit.SECONDS));
            assertEquals(count, applied.get());
            report("Concurrency", "Worker task execution", count, started, applied.get());
        } finally {
            worker.stop();
        }
    }

    private static void scheduler(int count) throws InterruptedException {
        var executor = Executors.newSingleThreadScheduledExecutor();
        var manager = TaskManagerImpl.newInstance();
        try {
            final long started = System.nanoTime();
            int cancelled = 0;
            for (int i = 0; i < count; i++) {
                var task = new ScheduledFixture(executor);
                manager.create("same", task);
                assertFalse(task.scheduler.isCancelled());
                manager.kill("same");
                assertTrue(task.scheduler.isCancelled());
                cancelled++;
            }
            report("Scheduler", "Create and cancel", count, started, cancelled);
        } finally {
            manager.clear();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS));
        }
    }

    private static void report(String category, String label, int count, long started, long sink) {
        long elapsed = Math.max(1, System.nanoTime() - started);
        System.out.printf(Locale.ROOT,
                "BENCHMARK {\"category\":\"%s\",\"workload\":\"%s\",\"operations\":%d,"
                        + "\"elapsedNanos\":%d,\"verifiedSink\":%d}%n",
                category, label, count, elapsed, sink);
    }

    /** Real delayed scheduling fixture, with cancellation checked against the scheduler. */
    private static final class ScheduledFixture implements Task {
        private final ScheduledExecutorService executor;
        private ScheduledFuture<?> scheduler;

        private ScheduledFixture(ScheduledExecutorService executor) {
            this.executor = executor;
        }

        @Override
        public void run() {
            scheduler = executor.schedule(() -> {}, TASK_DELAY_SECONDS, TimeUnit.SECONDS);
        }

        @Override
        public ScheduledFuture<?> getScheduler() {
            return scheduler;
        }

        @Override
        public void shutdown() {
            scheduler.cancel(false);
        }
    }
}

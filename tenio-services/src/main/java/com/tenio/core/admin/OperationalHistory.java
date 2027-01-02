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

package com.tenio.core.admin;

import com.tenio.common.logger.SystemLogger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Bounded instance-local history. Export callbacks run on a dedicated daemon worker.
 */
public final class OperationalHistory extends SystemLogger implements AutoCloseable {

    /**
     * Maximum wait for the operational history drain executor.
     */
    private static final long SHUTDOWN_TIMEOUT_SECONDS = 5;

    /**
     * Maximum queued operational history exports.
     */
    private static final int FILE_BACKLOG = 1024;

    private final UUID instance;
    private final int capacity;
    private final ArrayDeque<Entry> entries;
    private final Path file;
    private final LongAdder lostExports;
    private ThreadPoolExecutor worker;
    private Consumer<Entry> exporter;
    private boolean closed;

    /**
     * Creates bounded memory history.
     *
     * @param capacity maximum retained observations
     */
    public OperationalHistory(int capacity) {
        this(capacity, null);
    }

    private OperationalHistory(int capacity, Path file) {
        this.instance = UUID.randomUUID();
        this.lostExports = new LongAdder();
        if (file == null && capacity < 1) {
            throw new IllegalArgumentException("History capacity must be positive");
        }
        this.capacity = capacity;
        this.file = file;
        entries = file == null ? new ArrayDeque<>() : null;
    }

    /**
     * Stores the event stream on disk with a bounded export queue and no in-memory history.
     *
     * @param directory destination directory
     * @return file-backed history
     * @throws IOException if the archive cannot be created
     */
    public static OperationalHistory toFile(Path directory) throws IOException {
        Files.createDirectories(directory);
        Path path = Files.createTempFile(directory, "tenio-history-", ".tsv");
        Files.writeString(path, "timestamp\tinstance\tconnection\ttransport\tevent\treason\n");
        var history = new OperationalHistory(0, path);
        history.enableExport(FILE_BACKLOG, history::appendToFile);
        return history;
    }

    private static String escape(String value) {
        return Objects.toString(value, "").replace("\\", "\\\\").replace("\t", "\\t")
            .replace("\r", "\\r").replace("\n", "\\n");
    }

    /**
     * Reports the archive path.
     *
     * @return archive path in file mode, or null in memory mode
     */
    public Path file() {
        return file;
    }

    private void appendToFile(Entry event) {
        String row = String.join("\t", Instant.ofEpochMilli(event.timestamp()).toString(),
            event.instance().toString(), Long.toString(event.connectionId()), escape(event.transport()),
            event.kind().name(), escape(event.reason()));
        try {
            Files.writeString(file, row + "\n", StandardOpenOption.APPEND);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Configures asynchronous export.
     *
     * @param backlog maximum pending exports
     * @param sink    observation consumer
     */
    public synchronized void enableExport(int backlog, Consumer<Entry> sink) {
        if (worker != null || closed) {
            throw new IllegalStateException("Exporter already configured or history closed");
        }
        exporter = Objects.requireNonNull(sink);
        worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(backlog),
            Thread.ofPlatform().daemon(true).name("tenio-history-export").factory());
    }

    /**
     * Records an observation without blocking on export.
     *
     * @param id        observed connection identifier
     * @param transport transport name
     * @param kind      event classification
     * @param reason    reported reason
     */
    public synchronized void record(long id, String transport, Kind kind, String reason) {
        if (closed) {
            return;
        }
        var entry = new Entry(System.currentTimeMillis(), instance, id, transport, kind, reason);
        if (entries != null) {
            if (entries.size() == capacity) {
                entries.removeFirst();
            }
            entries.addLast(entry);
        }
        if (worker != null) {
            try {
                worker.execute(() -> {
                    try {
                        exporter.accept(entry);
                    } catch (RuntimeException failure) {
                        lostExports.increment();
                        if (file != null && isErrorEnabled() && lostExports.sum() == 1) {
                            error(failure, "Writing operational history failed");
                        }
                    }
                });
            } catch (RejectedExecutionException full) {
                lostExports.increment();
            }
        }
    }

    /**
     * Copies retained observations.
     *
     * @return immutable history snapshot
     */
    public synchronized List<Entry> snapshot() {
        return entries == null ? List.of() : List.copyOf(entries);
    }

    /**
     * Counts export failures and capacity rejections.
     *
     * @return cumulative lost exports
     */
    public long droppedExports() {
        return lostExports.sum();
    }

    @Override
    public void close() {
        close(TimeUnit.SECONDS.toNanos(SHUTDOWN_TIMEOUT_SECONDS));
    }

    /**
     * Stops recording and drains export within the remaining shutdown time.
     *
     * @param maximumWaitNanos maximum time to wait for the writer
     */
    public void close(long maximumWaitNanos) {
        ThreadPoolExecutor drain;
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            if (entries != null) {
                entries.clear();
                if (worker != null) {
                    lostExports.add(worker.shutdownNow().size());
                }
                return;
            }
            drain = worker;
            drain.shutdown();
        }
        try {
            long wait = Math.min(TimeUnit.SECONDS.toNanos(SHUTDOWN_TIMEOUT_SECONDS), maximumWaitNanos);
            if (!drain.awaitTermination(wait, TimeUnit.NANOSECONDS)) {
                lostExports.add(drain.shutdownNow().size());
            }
        } catch (InterruptedException interrupted) {
            lostExports.add(drain.shutdownNow().size());
            Thread.currentThread().interrupt();
        }
        long lost = droppedExports();
        if (lost > 0 && isWarnEnabled()) {
            warn("Operational history lost ", lost, " events while exporting to ", file);
        }
    }

    /**
     * Classifies disconnection, reconnection and network-pressure transitions in the history.
     */
    public enum Kind {

        /**
         * Connection disconnected.
         */
        DISCONNECT,
        /**
         * Player reconnected.
         */
        RECONNECT,
        /**
         * Network pressure began.
         */
        PRESSURE_START,
        /**
         * Network pressure ended.
         */
        PRESSURE_END
    }

    /**
     * Immutable operational history observation with timestamp and transport context.
     *
     * @param timestamp    event time in epoch milliseconds
     * @param instance     unique server instance identifier
     * @param connectionId recorded connection identifier in the history format
     * @param transport    transport name
     * @param kind         event classification
     * @param reason       reported reason
     */
    public record Entry(long timestamp, UUID instance, long connectionId, String transport,
                        Kind kind, String reason) {
    }
}

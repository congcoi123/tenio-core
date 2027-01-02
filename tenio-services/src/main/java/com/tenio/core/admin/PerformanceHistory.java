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

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Optional bounded asynchronous performance export. Files contain no player/connection identities.
 * Rotation retains at most seven completed/current files in the configured dedicated directory. A
 * writer is created only when the performance profile is selected. Querying never runs on the EDT.
 */
public final class PerformanceHistory extends SystemLogger implements AutoCloseable {

    /**
     * Number of fields in the original history record format.
     */
    private static final int BASE_RECORD_FIELDS = 13;

    /**
     * Number of fields in a record containing command timing metrics.
     */
    private static final int EXTENDED_RECORD_FIELDS = 16;

    /**
     * Column position for the player count value in a history record.
     */
    private static final int PLAYER_COUNT_FIELD = 2;

    /**
     * Column position for the room count value in a history record.
     */
    private static final int ROOM_COUNT_FIELD = 3;

    /**
     * Column position for the connection count value in a history record.
     */
    private static final int CONNECTION_COUNT_FIELD = 4;

    /**
     * Column position for the cpu value in a history record.
     */
    private static final int CPU_FIELD = 5;

    /**
     * Column position for the heap value in a history record.
     */
    private static final int HEAP_FIELD = 6;

    /**
     * Column position of cumulative garbage collection time.
     */
    private static final int GC_MILLIS_FIELD = 7;

    /**
     * Column position of incoming bytes per second.
     */
    private static final int READ_BYTES_PER_SECOND_FIELD = 8;

    /**
     * Column position of outgoing bytes per second.
     */
    private static final int WRITTEN_BYTES_PER_SECOND_FIELD = 9;

    /**
     * Column position of cumulative incoming packet drops.
     */
    private static final int INBOUND_DROPS_FIELD = 10;

    /**
     * Column position of cumulative outgoing packet drops.
     */
    private static final int OUTBOUND_DROPS_FIELD = 11;

    /**
     * Column position of queued and running commands.
     */
    private static final int COMMAND_OUTSTANDING_FIELD = 12;

    /**
     * Column position of the command latency percentile.
     */
    private static final int COMMAND_P95_FIELD = BASE_RECORD_FIELDS;

    /**
     * Column position of maximum command latency.
     */
    private static final int COMMAND_MAXIMUM_FIELD = 14;

    /**
     * Column position of failed commands.
     */
    private static final int COMMAND_FAILURES_FIELD = 15;

    /**
     * Minimum query resolution to preserve both endpoints.
     */
    private static final int MIN_QUERY_POINTS = 2;

    /**
     * Maximum points returned by a history query.
     */
    private static final int MAX_QUERY_POINTS = 2000;

    /**
     * Polling interval for pending performance archive records.
     */
    private static final long WRITER_POLL_MILLIS = 100;

    /**
     * Maximum wait for performance archive writer shutdown.
     */
    private static final long WRITER_JOIN_MILLIS = 5000;
    /**
     * Filename prefix for performance history archives.
     */
    private static final String PREFIX = "tenio-performance-";
    /**
     * Maximum pending entries held by the bounded queue.
     */
    private static final int QUEUE_CAPACITY = 256;
    /**
     * Maximum retained performance archive files.
     */
    private static final int RETAINED_FILES = 7;
    /**
     * Maximum performance archive size in bytes before rotation.
     */
    private static final long FILE_BYTES = 8 * 1024 * 1024;
    /**
     * Maximum recent performance samples retained in memory.
     */
    private static final int MEMORY_SAMPLES = 720;

    private final ArrayBlockingQueue<Sample> pending;
    private final ArrayDeque<Sample> recent;
    private final Path directory;
    private final String bootId;
    private final AtomicLong lost;
    private final Thread writer;
    private final FileChannel lockChannel;
    private final FileLock archiveLock;
    private volatile boolean closing;
    private int fileIndex;
    private long fileSize;
    private BufferedWriter output;

    /**
     * Opens a dedicated export directory. A live ring is retained only when a monitor is available.
     *
     * @param directory    performance-only output directory
     * @param retainRecent enable a bounded in-memory ring for local inspection
     * @throws IOException if the directory cannot be prepared
     */
    public PerformanceHistory(Path directory, boolean retainRecent) throws IOException {
        this.pending = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
        this.bootId = UUID.randomUUID().toString();
        this.lost = new AtomicLong();
        this.directory = directory;
        recent = retainRecent ? new ArrayDeque<>() : null;
        Files.createDirectories(directory);
        lockChannel = FileChannel.open(
            directory.resolve(".tenio-performance.lock"),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE
        );
        FileLock acquired;
        try {
            acquired = lockChannel.tryLock();
        } catch (OverlappingFileLockException unavailable) {
            lockChannel.close();
            throw new IOException("Performance directory is already in use", unavailable);
        }
        if (acquired == null) {
            lockChannel.close();
            throw new IOException("Performance directory is already in use");
        }
        archiveLock = acquired;
        writer = Thread.ofPlatform().daemon(true).name("tenio-performance-export").unstarted(this::drain);
        writer.start();
    }

    /**
     * Identifies this server start.
     *
     * @return the server-start identifier included in every sample
     */
    public String bootId() {
        return bootId;
    }

    /**
     * Reports the archive directory.
     *
     * @return output directory
     */
    public Path directory() {
        return directory;
    }

    /**
     * Counts lost exports.
     *
     * @return samples lost due to a full export queue or I/O failure
     */
    public long droppedExports() {
        return lost.get();
    }

    /**
     * Records a sample without waiting for disk I/O.
     *
     * @param sample observation to export
     */
    public synchronized void record(Sample sample) {
        if (closing) {
            return;
        }
        if (recent != null) {
            if (recent.size() == MEMORY_SAMPLES) {
                recent.removeFirst();
            }
            recent.addLast(sample);
        }
        if (!pending.offer(sample)) {
            lost.incrementAndGet();
        }
    }

    /**
     * Copies the recent samples.
     *
     * @return immutable recent samples, or an empty list in file-only mode
     */
    public synchronized List<Sample> recent() {
        return recent == null ? List.of() : List.copyOf(recent);
    }

    /**
     * Reads a bounded-size retained archive for an explicit local investigation. At most 2,000 points
     * are returned. When downsampling, each bucket retains its busiest CPU sample so spikes are
     * visible; the last sample is retained. This is a historical approximation.
     *
     * @param from          inclusive UTC start
     * @param to            inclusive UTC end
     * @param maximumPoints desired chart/table bound, between 2 and 2000
     * @return chronologically sorted points from all retained boots
     * @throws IOException when archive access fails
     */
    public List<Sample> query(Instant from, Instant to, int maximumPoints) throws IOException {
        if (maximumPoints < MIN_QUERY_POINTS || maximumPoints > MAX_QUERY_POINTS || to.isBefore(from)) {
            throw new IllegalArgumentException("Invalid performance query range or point limit");
        }
        var buckets = new TreeMap<Integer, Sample>();
        Sample latest = null;
        long first = from.toEpochMilli(), last = to.toEpochMilli();
        double width = Math.max(1.0, ((double) last - first + 1) / (maximumPoints - 1));
        for (Path file : files()) {
            try (var lines = Files.lines(file)) {
                var iterator = lines.iterator();
                while (iterator.hasNext()) {
                    String line = iterator.next();
                    if (line.startsWith("#")) {
                        continue;
                    }
                    try {
                        var sample = Sample.parse(line);
                        if (sample.timestamp < first || sample.timestamp > last) {
                            continue;
                        }
                        if (latest == null || sample.timestamp > latest.timestamp) {
                            latest = sample;
                        }
                        int bucket = Math.min(maximumPoints - MIN_QUERY_POINTS, (int) ((sample.timestamp - first) / width));
                        var previous = buckets.get(bucket);
                        if (previous == null || sample.cpuPercent >= previous.cpuPercent) {
                            buckets.put(bucket, sample);
                        }
                    } catch (IllegalArgumentException malformed) {
                        /* Ignore a crashed/incomplete final line. */
                    }
                }
            } catch (NoSuchFileException rotated) {
                /* File rotated between list and open. */
            }
        }
        var result = new ArrayList<>(buckets.values());
        if (latest != null && !result.contains(latest)) {
            result.add(latest);
        }
        result.sort(Comparator.comparingLong(Sample::timestamp));
        return List.copyOf(result);
    }

    private List<Path> files() throws IOException {
        try (var files = Files.list(directory)) {
            return files.filter(p -> p.getFileName().toString().startsWith(PREFIX)
                    && p.getFileName().toString().endsWith(".tsv")
                    && Files.isRegularFile(p)
                )
                .sorted(Comparator.comparingLong(this::modified))
                .toList();
        }
    }

    private long modified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException missing) {
            return 0;
        }
    }

    private void open() throws IOException {
        if (output != null) {
            output.close();
        }
        var file = directory.resolve(PREFIX + bootId + "-" + fileIndex++ + ".tsv");
        output = Files.newBufferedWriter(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        String header =
            "# epochMillis\tbootId\tplayers\trooms\tconnections\tcpuPercent\theapBytes\tgcMillis"
                + "\treadBytesPerSecond\twrittenBytesPerSecond\tinboundDrops\toutboundDrops"
                + "\tcommandOutstanding\tcommandP95Nanos\tcommandMaximumNanos\tcommandFailures";
        output.write(header);
        output.newLine();
        fileSize = header.length() + 1;
        var files = files();
        for (int i = 0; i < files.size() - RETAINED_FILES; i++) {
            Files.deleteIfExists(files.get(i));
        }
    }

    private void drain() {
        try {
            while (!closing || !pending.isEmpty()) {
                Sample sample;
                try {
                    sample = pending.poll(WRITER_POLL_MILLIS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException interrupted) {
                    continue;
                }
                if (sample == null) {
                    continue;
                }
                try {
                    if (output == null || fileSize >= FILE_BYTES) {
                        open();
                    }
                    String line = sample.line();
                    output.write(line);
                    output.newLine();
                    output.flush();
                    fileSize += line.length() + 1;
                } catch (IOException failure) {
                    lost.incrementAndGet();
                    if (isErrorEnabled()) {
                        error(failure, "Performance export failed");
                    }
                    try {
                        if (output != null) {
                            output.close();
                        }
                    } catch (IOException ignored) {
                    }
                    output = null;
                }
            }
        } finally {
            try {
                if (output != null) {
                    output.close();
                }
            } catch (IOException failure) {
                if (isErrorEnabled()) {
                    error(failure);
                }
            }
            try {
                archiveLock.release();
                lockChannel.close();
            } catch (IOException failure) {
                if (isErrorEnabled()) {
                    error(failure);
                }
            }
        }
    }

    /**
     * Stops sampling admission and drains exports, waiting at most five seconds.
     */
    @Override
    public void close() {
        close(TimeUnit.MILLISECONDS.toNanos(WRITER_JOIN_MILLIS));
    }

    /**
     * Stops sampling and drains export within the remaining shutdown time.
     *
     * @param maximumWaitNanos maximum time to wait for the writer
     */
    public void close(long maximumWaitNanos) {
        synchronized (this) {
            closing = true;
        }
        writer.interrupt();
        try {
            long wait = Math.min(TimeUnit.MILLISECONDS.toNanos(WRITER_JOIN_MILLIS), maximumWaitNanos);
            if (wait > 0) {
                TimeUnit.NANOSECONDS.timedJoin(writer, wait);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        if (writer.isAlive() && isErrorEnabled()) {
            error("Performance export did not finish before shutdown deadline");
        }
    }

    /**
     * One UTC sample. Rates are measured over actual elapsed monotonic time, not assumed intervals.
     *
     * @param timestamp             epoch milliseconds
     * @param bootId                unique server-start identifier
     * @param players               current players
     * @param rooms                 current rooms
     * @param connections           current connection count (archive field name)
     * @param cpuPercent            process CPU percentage, or -1 if unavailable
     * @param heapBytes             used JVM heap
     * @param gcMillis              cumulative GC time
     * @param readBytesPerSecond    inbound serialized/network byte rate
     * @param writtenBytesPerSecond outbound byte rate
     * @param inboundDrops          cumulative inbound drops
     * @param outboundDrops         cumulative outbound capacity/policy drops
     * @param commandOutstanding    opted-in queued plus running commands
     * @param commandP95Nanos       observed command-duration percentile
     * @param commandMaximumNanos   maximum observed command duration
     * @param commandFailures       observed failed commands
     */
    public record Sample(
        long timestamp,
        String bootId,
        int players,
        int rooms,
        int connections,
        double cpuPercent,
        long heapBytes,
        long gcMillis,
        long readBytesPerSecond,
        long writtenBytesPerSecond,
        long inboundDrops,
        long outboundDrops,
        int commandOutstanding,
        long commandP95Nanos,
        long commandMaximumNanos,
        long commandFailures
    ) {

        /**
         * Creates a sample without optional command duration metrics.
         *
         * @param timestamp             epoch milliseconds
         * @param bootId                server-start identifier
         * @param players               current player count
         * @param rooms                 current room count
         * @param connections           current connection count
         * @param cpuPercent            process CPU percentage
         * @param heapBytes             used heap bytes
         * @param gcMillis              cumulative GC time
         * @param readBytesPerSecond    inbound byte rate
         * @param writtenBytesPerSecond outbound byte rate
         * @param inboundDrops          inbound drops
         * @param outboundDrops         outbound drops
         * @param commandOutstanding    queued and running commands
         */
        public Sample(
            long timestamp,
            String bootId,
            int players,
            int rooms,
            int connections,
            double cpuPercent,
            long heapBytes,
            long gcMillis,
            long readBytesPerSecond,
            long writtenBytesPerSecond,
            long inboundDrops,
            long outboundDrops,
            int commandOutstanding
        ) {
            this(
                timestamp,
                bootId,
                players,
                rooms,
                connections,
                cpuPercent,
                heapBytes,
                gcMillis,
                readBytesPerSecond,
                writtenBytesPerSecond,
                inboundDrops,
                outboundDrops,
                commandOutstanding,
                0,
                0,
                0
            );
        }

        static Sample parse(String line) {
            var p = line.split("\t");
            if (p.length != BASE_RECORD_FIELDS && p.length != EXTENDED_RECORD_FIELDS) {
                throw new IllegalArgumentException("Invalid performance sample");
            }
            return new Sample(
                Long.parseLong(p[0]),
                p[1],
                Integer.parseInt(p[PLAYER_COUNT_FIELD]),
                Integer.parseInt(p[ROOM_COUNT_FIELD]),
                Integer.parseInt(p[CONNECTION_COUNT_FIELD]),
                Double.parseDouble(p[CPU_FIELD]),
                Long.parseLong(p[HEAP_FIELD]),
                Long.parseLong(p[GC_MILLIS_FIELD]),
                Long.parseLong(p[READ_BYTES_PER_SECOND_FIELD]),
                Long.parseLong(p[WRITTEN_BYTES_PER_SECOND_FIELD]),
                Long.parseLong(p[INBOUND_DROPS_FIELD]),
                Long.parseLong(p[OUTBOUND_DROPS_FIELD]),
                Integer.parseInt(p[COMMAND_OUTSTANDING_FIELD]),
                p.length == EXTENDED_RECORD_FIELDS ? Long.parseLong(p[COMMAND_P95_FIELD]) : 0,
                p.length == EXTENDED_RECORD_FIELDS ? Long.parseLong(p[COMMAND_MAXIMUM_FIELD]) : 0,
                p.length == EXTENDED_RECORD_FIELDS ? Long.parseLong(p[COMMAND_FAILURES_FIELD]) : 0);
        }

        String line() {
            return timestamp
                + "\t"
                + bootId
                + "\t"
                + players
                + "\t"
                + rooms
                + "\t"
                + connections
                + "\t"
                + cpuPercent
                + "\t"
                + heapBytes
                + "\t"
                + gcMillis
                + "\t"
                + readBytesPerSecond
                + "\t"
                + writtenBytesPerSecond
                + "\t"
                + inboundDrops
                + "\t"
                + outboundDrops
                + "\t"
                + commandOutstanding
                + "\t"
                + commandP95Nanos
                + "\t"
                + commandMaximumNanos
                + "\t"
                + commandFailures;
        }
    }
}

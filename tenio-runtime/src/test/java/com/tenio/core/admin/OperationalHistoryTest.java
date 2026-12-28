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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises operational history behavior through {@code blockedExporterCannotBlockRecordingOrGrowHistory}, {@code
 * fileModeDrainsEventsAndKeepsNoSnapshot}.
 */
class OperationalHistoryTest {

    /**
     * Latch wait seconds for this fixture.
     */
    private static final int LATCH_WAIT_SECONDS = 3;

    /**
     * Creates a test instance for JUnit.
     */
    OperationalHistoryTest() {
    }

    /**
     * Tests blocked exporter cannot block recording or grow history.
     *
     * @throws Exception if the fixture operation fails
     */
    @Test
    void blockedExporterCannotBlockRecordingOrGrowHistory() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var history = new OperationalHistory(2)) {
            history.enableExport(1, event -> {
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            history.record(1, "STREAM", OperationalHistory.Kind.DISCONNECT, "idle");
            assertTrue(entered.await(LATCH_WAIT_SECONDS, TimeUnit.SECONDS));
            history.record(2, "STREAM", OperationalHistory.Kind.RECONNECT, "resumed");
            history.record(3, "STREAM", OperationalHistory.Kind.DISCONNECT, "idle");
            assertEquals(1, history.droppedExports());
            assertEquals(2, history.snapshot().getFirst().connectionId());
        } finally {
            release.countDown();
        }
    }

    /**
     * Tests file mode drains events and keeps no snapshot.
     *
     * @param directory fixture directory
     * @throws Exception if the fixture operation fails
     */
    @Test
    void fileModeDrainsEventsAndKeepsNoSnapshot(@TempDir Path directory) throws Exception {
        var history = OperationalHistory.toFile(directory);
        try (history) {
            history.record(8, "STREAM", OperationalHistory.Kind.DISCONNECT, "EXCEPTION");
            history.record(9, "STREAM", OperationalHistory.Kind.RECONNECT, "resumed");
            assertTrue(history.snapshot().isEmpty());
        }
        var rows = Files.readAllLines(history.file());
        assertEquals(3, rows.size());
        assertTrue(rows.get(1).endsWith("\t8\tSTREAM\tDISCONNECT\tEXCEPTION"));
        assertTrue(rows.get(2).endsWith("\t9\tSTREAM\tRECONNECT\tresumed"));
        assertEquals(0, history.droppedExports());
    }
}

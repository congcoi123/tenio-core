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

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * Local-only, explicit range queries. Archive I/O never runs on the Swing event thread.
 */
final class PerformancePanel extends JPanel {

    /**
     * Selectable archive ranges in minutes.
     */
    private static final Integer[] RANGE_MINUTES = new Integer[]{15, 60, 360, 1440, 10080};

    /**
     * Maximum history points returned per graph query.
     */
    private static final int MAX_PLOT_POINTS = 300;

    /**
     * Seconds per minute for the selected history range.
     */
    private static final long SECONDS_PER_MINUTE = 60L;

    /**
     * Selection index for heap usage.
     */
    private static final int HEAP_METRIC_INDEX = 2;

    /**
     * Selection index for ingress throughput.
     */
    private static final int READ_METRIC_INDEX = 3;

    /**
     * Selection index for egress throughput.
     */
    private static final int WRITE_METRIC_INDEX = 4;

    /**
     * Selection index for command percentile latency.
     */
    private static final int P95_METRIC_INDEX = 5;

    /**
     * Bytes per binary mebibyte.
     */
    private static final double BYTES_PER_MEBIBYTE = 1024.0 * 1024;

    /**
     * Nanoseconds per microsecond for the latency graph.
     */
    private static final double NANOS_PER_MICROSECOND = 1000.0;

    /**
     * Graph left margin in pixels.
     */
    private static final int PLOT_LEFT = 80;

    /**
     * Graph top margin in pixels.
     */
    private static final int PLOT_TOP = 25;

    /**
     * Graph right margin in pixels.
     */
    private static final int PLOT_RIGHT_MARGIN = 25;

    /**
     * Graph bottom margin in pixels.
     */
    private static final int PLOT_BOTTOM_MARGIN = 45;

    /**
     * Horizontal inset of the empty graph message.
     */
    private static final int EMPTY_LABEL_INSET = 8;

    /**
     * Vertical offset for graph labels.
     */
    private static final int TEXT_LINE_OFFSET = 20;

    /**
     * Inset for the maximum axis label.
     */
    private static final int MAXIMUM_LABEL_INSET = 5;

    /**
     * Horizontal offset for the zero label.
     */
    private static final int ZERO_LABEL_OFFSET = 20;

    /**
     * Baseline of the metric title.
     */
    private static final int TITLE_BASELINE = 16;

    /**
     * Space reserved at the right for the ending timestamp.
     */
    private static final int END_LABEL_WIDTH = 95;

    /**
     * Color used for consecutive points in the same boot.
     */
    private static final Color PLOT_COLOR = new Color(35, 100, 175);
    private final JComboBox<String> metric;
    private final JComboBox<Integer> minutes;
    private final AtomicBoolean loading;
    private final JLabel status;
    private List<PerformanceHistory.Sample> points;

    PerformancePanel(PerformanceHistory history, Executor worker, BooleanSupplier closed) {
        super(new BorderLayout());
        this.metric = new JComboBox<>(
            new String[]{
                "Players",
                "CPU %",
                "Heap MiB",
                "Read B/s",
                "Written B/s",
                "Command p95 µs",
                "Command maximum µs"
            }
        );
        this.minutes = new JComboBox<>(RANGE_MINUTES);
        this.loading = new AtomicBoolean();
        this.status = new JLabel("Choose a range and Load. Points preserve CPU peaks when downsampled.");
        this.points = List.of();
        var controls = new JPanel();
        controls.add(metric);
        controls.add(new JLabel("Minutes"));
        controls.add(minutes);
        var load = new JButton("Load");
        controls.add(load);
        add(controls, BorderLayout.NORTH);
        var plot = new JPanel() {
            @Override
            protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                draw((Graphics2D) graphics, getWidth(), getHeight());
            }
        };
        add(plot);
        add(status, BorderLayout.SOUTH);
        metric.addActionListener(event -> plot.repaint());
        load.addActionListener(
            event -> {
                if (closed.getAsBoolean() || !loading.compareAndSet(false, true)) {
                    return;
                }
                int range = (Integer) minutes.getSelectedItem();
                load.setEnabled(false);
                try {
                    worker.execute(() -> {
                        try {
                            var end = Instant.now();
                            var samples = history.query(end.minusSeconds(range * SECONDS_PER_MINUTE), end, MAX_PLOT_POINTS);
                            SwingUtilities.invokeLater(
                                () -> {
                                    if (closed.getAsBoolean()) {
                                        return;
                                    }
                                    points = samples;
                                    plot.repaint();
                                    status.setText(samples.size()
                                        + " retained points; export losses: "
                                        + history.droppedExports());
                                }
                            );
                        } catch (Exception failure) {
                            SwingUtilities.invokeLater(() -> {
                                if (!closed.getAsBoolean()) {
                                    status.setText("Unable to read archive: " + failure.getClass().getSimpleName());
                                }
                            });
                        } finally {
                            SwingUtilities.invokeLater(() -> {
                                loading.set(false);
                                if (!closed.getAsBoolean()) {
                                    load.setEnabled(true);
                                }
                            });
                        }
                    });
                } catch (RejectedExecutionException rejected) {
                    loading.set(false);
                    load.setEnabled(true);
                }
            });
    }

    private double value(PerformanceHistory.Sample point) {
        return switch (metric.getSelectedIndex()) {
            case 0 -> point.players();
            case 1 -> Math.max(0, point.cpuPercent());
            case HEAP_METRIC_INDEX -> point.heapBytes() / BYTES_PER_MEBIBYTE;
            case READ_METRIC_INDEX -> point.readBytesPerSecond();
            case WRITE_METRIC_INDEX -> point.writtenBytesPerSecond();
            case P95_METRIC_INDEX -> point.commandP95Nanos() / NANOS_PER_MICROSECOND;
            default -> point.commandMaximumNanos() / NANOS_PER_MICROSECOND;
        };
    }

    private void draw(Graphics2D g, int width, int height) {
        int left = PLOT_LEFT,
            top = PLOT_TOP,
            right = Math.max(left + 1, width - PLOT_RIGHT_MARGIN),
            bottom = Math.max(top + 1, height - PLOT_BOTTOM_MARGIN);
        g.setColor(Color.GRAY);
        g.drawLine(left, top, left, bottom);
        g.drawLine(left, bottom, right, bottom);
        if (points.isEmpty()) {
            g.drawString("No samples in the selected range", left + EMPTY_LABEL_INSET, top + TEXT_LINE_OFFSET);
            return;
        }
        double maximum = Math.max(1, points.stream().mapToDouble(this::value).max().orElse(1));
        long start = points.getFirst().timestamp(),
            span = Math.max(1, points.getLast().timestamp() - start);
        g.drawString(String.format(Locale.ROOT, "%,.1f", maximum), MAXIMUM_LABEL_INSET, top + MAXIMUM_LABEL_INSET);
        g.drawString("0", left - ZERO_LABEL_OFFSET, bottom);
        g.drawString((String) metric.getSelectedItem(), left, TITLE_BASELINE);
        var time = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault());
        g.drawString(time.format(Instant.ofEpochMilli(start)), left, bottom + TEXT_LINE_OFFSET);
        g.drawString(time.format(Instant.ofEpochMilli(start + span)), Math.max(left, right - END_LABEL_WIDTH), bottom + TEXT_LINE_OFFSET);
        int previousX = -1, previousY = -1;
        String boot = null;
        for (var point : points) {
            int x = left + (int) ((point.timestamp() - start) * (right - left) / span);
            int y = bottom - (int) (value(point) * (bottom - top) / maximum);
            if (!point.bootId().equals(boot)) {
                g.setColor(Color.LIGHT_GRAY);
                g.drawLine(x, top, x, bottom);
            } else if (previousX >= 0) {
                g.setColor(PLOT_COLOR);
                g.drawLine(previousX, previousY, x, y);
            }
            previousX = x;
            previousY = y;
            boot = point.bootId();
        }
    }
}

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

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.WindowConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.Serial;
import java.text.NumberFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Local desktop console with the operating system look and feel.
 */
public final class AdminWindow implements AutoCloseable {

    /**
     * Initial row count for the command output.
     */
    private static final int OUTPUT_ROWS = 8;

    /**
     * Initial text column count for the command output.
     */
    private static final int OUTPUT_COLUMNS = 64;

    /**
     * Spacing in pixels between administration panel components.
     */
    private static final int PANEL_GAP = 4;

    /**
     * Initial proportion of available space reserved for the upper pane.
     */
    private static final double INITIAL_SPLIT_WEIGHT = 0.6;

    /**
     * Initial administration window width in pixels.
     */
    private static final int WINDOW_WIDTH = 680;

    /**
     * Initial administration window height in pixels.
     */
    private static final int WINDOW_HEIGHT = 500;

    /**
     * Time between administration refreshes in milliseconds.
     */
    private static final int REFRESH_MILLIS = 5000;

    /**
     * Number of components in a command help row.
     */
    private static final int HELP_SPLIT_LIMIT = 2;

    /**
     * Number of columns in the inspection table.
     */
    private static final int RESULT_COLUMN_COUNT = 2;

    /**
     * Preferred inspection label column width.
     */
    private static final int RESULT_LABEL_WIDTH = 310;

    /**
     * Preferred inspection value column width.
     */
    private static final int RESULT_VALUE_WIDTH = 520;

    /**
     * Initial inspection dialog width.
     */
    private static final int DIALOG_WIDTH = 870;

    /**
     * Initial inspection dialog height.
     */
    private static final int DIALOG_HEIGHT = 450;

    /**
     * Maximum buffered command-output characters before trimming.
     */
    private static final int OUTPUT_MAX_CHARS = 32000;

    /** Message appended once when a batch of command output exceeds its capacity. */
    private static final String OUTPUT_TRUNCATED = "\n[Command output truncated]";
    private final StringBuilder pendingOutput;
    private boolean outputScheduled;
    private boolean outputTruncated;
    private final Query query;
    private final LocalCommands commands;
    private final AtomicBoolean closed;
    private final ExecutorService worker;
    private final PerformanceHistory performanceHistory;
    private JFrame frame;
    private JDialog fullListDialog;
    private Timer refresh;
    private JTextArea output;
    private JTextField input;
    private CommandHistory commandHistory;
    private DefaultTableModel table;
    private Chart chart;
    private boolean busy;
    private String pending;

    /**
     * Opens the administration window on the Swing event thread.
     *
     * @param title    the window title
     * @param query    handler for inspection queries
     * @param commands handler for local console commands
     */
    public AdminWindow(String title, Query query, LocalCommands commands) {
        this(title, query, commands, null);
    }

    /**
     * Opens the administration window on the Swing event thread.
     *
     * @param title    the window title
     * @param query    handler for inspection queries
     * @param commands handler for local console commands
     * @param history  optional history used by the live chart
     */
    public AdminWindow(String title, Query query, LocalCommands commands, PerformanceHistory history) {
        this.closed = new AtomicBoolean();
        this.pendingOutput = new StringBuilder();
        this.worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon(true).name("tenio-admin-ui-query").factory()
        );
        this.performanceHistory = history;
        this.query = query;
        this.commands = commands;
        SwingUtilities.invokeLater(() -> open(title));
    }

    private void open(String title) {
        if (closed.get()) {
            return;
        }
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | UnsupportedLookAndFeelException unavailable) {
            // Swing's installed default remains available.
        }
        frame = new JFrame(title);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                close();
            }
        });
        table = new DefaultTableModel(new Object[]{"Metric", "Value"}, 0) {

            @Serial
            private static final long serialVersionUID = 1085936742573677037L;

            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        chart = new Chart();
        chart.setBorder(BorderFactory.createTitledBorder("Connected players (last 60 samples)"));
        output = new JTextArea(OUTPUT_ROWS, OUTPUT_COLUMNS);
        output.setEditable(false);
        input = new JTextField();
        input.setToolTipText("Press Up or Down to recall commands");
        input.addActionListener(event -> execute(input.getText().strip(), true));
        commandHistory = new CommandHistory(input);
        var tabs = new JTabbedPane();
        tabs.addTab("Statistics", new JScrollPane(new JTable(table)));
        tabs.addTab("Players", chart);
        if (performanceHistory != null) {
            tabs.addTab("Performance history", new PerformancePanel(performanceHistory, worker, closed::get));
        }
        var lower = new JPanel(new BorderLayout(PANEL_GAP, PANEL_GAP));
        lower.add(new JScrollPane(output));
        var commandPanel = new JPanel(new BorderLayout(PANEL_GAP, PANEL_GAP));
        commandPanel.add(new JLabel(AdminCommands.shortcuts()), BorderLayout.NORTH);
        commandPanel.add(input, BorderLayout.CENTER);
        lower.add(commandPanel, BorderLayout.SOUTH);
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabs, lower);
        split.setResizeWeight(INITIAL_SPLIT_WEIGHT);
        frame.add(split);
        frame.setSize(new Dimension(WINDOW_WIDTH, WINDOW_HEIGHT));
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
        input.requestFocusInWindow();
        refresh = new Timer(REFRESH_MILLIS, e -> {
            if ((frame.getExtendedState() & JFrame.ICONIFIED) == 0) {
                execute("stats", false);
            }
        });
        refresh.start();
        execute("stats", false);
    }

    private void execute(String command, boolean manual) {
        if (closed.get() || command.isBlank()) {
            return;
        }
        if (manual && AdminCommands.normalize(command).equals("clear")) {
            commandHistory.record(command);
            input.setText("");
            output.setText("");
            return;
        }
        if (busy && manual && pending == null) {
            pending = command;
            input.setEditable(false);
        }
        if (busy) {
            return;
        }
        busy = true;
        if (manual) {
            commandHistory.record(command);
            input.setText("");
            append("> " + command);
        }
        try {
            worker.execute(() -> runCommand(command, manual));
        } catch (RejectedExecutionException rejected) {
            finishCommand();
        }
    }

    private void runCommand(String command, boolean manual) {
        try {
            String normalized = AdminCommands.normalize(command);
            boolean fullHelp = normalized.equals("help all");
            boolean handled = manual && !AdminCommands.handles(command) && commands != null
                && commands.execute(command, this::queueOutput);
            if (normalized.equals("help") || !handled) {
                var result = fullHelp ? fullHelp() : query.run(normalized);
                SwingUtilities.invokeLater(() -> {
                    if (closed.get()) {
                        return;
                    }
                    if (normalized.equals("stats") || normalized.equals("server stats")) {
                        table.setRowCount(0);
                        for (int i = 0; i < result.labels().size(); i++) {
                            table.addRow(new Object[]{result.labels().get(i), result.values().get(i)});
                            if (result.labels().get(i).equals("Players")) {
                                chart.addSample(Integer.parseInt(result.values().get(i).replace(",", "")));
                            }
                        }
                    } else if (manual && AdminCommands.opensFullList(normalized)
                        && !result.labels().equals(List.of("Result"))) {
                        showFullList(normalized, result);
                    } else if (manual) {
                        for (int i = 0; i < result.labels().size(); i++) {
                            append(result.labels().get(i) + ": " + result.values().get(i));
                        }
                        if (result.labels().isEmpty()) {
                            append("No entries");
                        }
                    }
                });
            }
        } catch (Exception failure) {
            queueOutput("Command failed: " + failure.getClass().getSimpleName());
        } finally {
            SwingUtilities.invokeLater(this::finishCommand);
        }
    }

    private void finishCommand() {
        busy = false;
        String next = pending;
        pending = null;
        if (!closed.get()) {
            input.setEditable(true);
            if (next != null) {
                execute(next, true);
            }
        }
    }

    private InspectionResult fullHelp() throws Exception {
        var builtInHelp = query.run("help");
        var labels = new ArrayList<>(builtInHelp.labels());
        var values = new ArrayList<>(builtInHelp.values());
        if (commands != null) {
            commands.execute("help all", text -> {
                String[] details = text.split(" - ", HELP_SPLIT_LIMIT);
                labels.add(details[0]);
                values.add(details.length == HELP_SPLIT_LIMIT
                    ? details[1].lines().map(String::strip).collect(Collectors.joining(" | "))
                    : "");
            });
        }
        return new InspectionResult(labels, values);
    }

    private void showFullList(String command, InspectionResult result) {
        if (fullListDialog != null) {
            fullListDialog.dispose();
        }

        var model = new AbstractTableModel() {

            @Serial
            private static final long serialVersionUID = 4752507403571234510L;

            @Override
            public int getRowCount() {
                return result.labels().size();
            }

            @Override
            public int getColumnCount() {
                return RESULT_COLUMN_COUNT;
            }

            @Override
            public String getColumnName(int column) {
                return column == 0 ? "Item" : "Value";
            }

            @Override
            public Object getValueAt(int row, int column) {
                return column == 0 ? result.labels().get(row) : result.values().get(row);
            }
        };

        var results = new JTable(model);
        results.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        results.getColumnModel().getColumn(0).setPreferredWidth(RESULT_LABEL_WIDTH);
        results.getColumnModel().getColumn(1).setPreferredWidth(RESULT_VALUE_WIDTH);
        var dialog = new JDialog(frame, "TenIO | " + command, false);
        fullListDialog = dialog;
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent event) {
                if (fullListDialog == dialog) {
                    fullListDialog = null;
                }
            }
        });
        dialog.add(new JScrollPane(results));
        dialog.setSize(DIALOG_WIDTH, DIALOG_HEIGHT);
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private void queueOutput(String outputText) {
        String text = String.valueOf(outputText);
        synchronized (pendingOutput) {
            if (closed.get()) {
                return;
            }
            int available = OUTPUT_MAX_CHARS - OUTPUT_TRUNCATED.length() - pendingOutput.length();
            int copied = Math.min(text.length(), available);
            pendingOutput.append(text, 0, copied);
            if (copied < text.length() || copied == available) {
                outputTruncated = true;
            } else {
                pendingOutput.append('\n');
            }
            if (outputScheduled) {
                return;
            }
            outputScheduled = true;
        }
        SwingUtilities.invokeLater(this::flushOutput);
    }

    private void flushOutput() {
        String text;
        synchronized (pendingOutput) {
            text = outputTruncated ? pendingOutput + OUTPUT_TRUNCATED : pendingOutput.toString();
            pendingOutput.setLength(0);
            outputScheduled = false;
            outputTruncated = false;
        }
        append(text);
    }

    private void append(String text) {
        if (closed.get()) {
            return;
        }
        if (text.length() >= OUTPUT_MAX_CHARS) {
            text = text.substring(0, OUTPUT_MAX_CHARS - OUTPUT_TRUNCATED.length() - 1) + OUTPUT_TRUNCATED;
        }
        int excess = output.getDocument().getLength() - OUTPUT_MAX_CHARS + text.length() + 1;
        if (excess > 0) {
            output.replaceRange("", 0, excess);
        }
        output.append(text + '\n');
        output.setCaretPosition(output.getDocument().getLength());
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            worker.shutdownNow();
            synchronized (pendingOutput) {
                pendingOutput.setLength(0);
                outputTruncated = false;
            }
            SwingUtilities.invokeLater(() -> {
                busy = false;
                pending = null;
                if (refresh != null) {
                    refresh.stop();
                }
                if (frame != null) {
                    frame.dispose();
                }
            });
        }
    }

    /**
     * Runs an inspection query from the administration window.
     */
    @FunctionalInterface
    public interface Query {
        /**
         * Runs a query supplied by the administration window.
         *
         * @param input the local query text
         * @return the inspection rows
         * @throws Exception if the query fails
         */
        InspectionResult run(String input) throws Exception;
    }

    /**
     * Routes local console commands to the administration window.
     */
    @FunctionalInterface
    public interface LocalCommands {
        /**
         * Runs a local console command and sends its output to the window.
         *
         * @param command the command text
         * @param output  the recipient for output lines
         * @return true if the command was handled
         */
        boolean execute(String command, Consumer<String> output);
    }

    /**
     * Renders bounded recent performance samples in the desktop administration window.
     */
    private static final class Chart extends JPanel {

        /**
         * Extra left margin for vertical axis labels.
         */
        private static final int AXIS_LABEL_PADDING = 16;

        /**
         * Chart right margin in pixels.
         */
        private static final int RIGHT_PADDING = 14;

        /**
         * Chart vertical padding and label clearance in pixels.
         */
        private static final int VERTICAL_PADDING = 8;

        /**
         * Left padding of the chart title.
         */
        private static final int TITLE_LEFT_PADDING = 6;

        /**
         * Vertical axis tick length in pixels.
         */
        private static final int TICK_LENGTH = 4;

        /**
         * Divisor for centering the tick label baseline.
         */
        private static final int LABEL_BASELINE_DIVISOR = 2;

        /**
         * Radius of the first plotted sample marker.
         */
        private static final int POINT_RADIUS = 2;

        /**
         * Diameter of the first plotted sample marker.
         */
        private static final int POINT_DIAMETER = POINT_RADIUS + POINT_RADIUS;
        /**
         * Maximum recent samples retained for the live chart.
         */
        private static final int SAMPLE_LIMIT = 60;
        /**
         * Target number of evenly spaced ticks on the live chart.
         */
        private static final int TARGET_TICKS = 4;

        private final ArrayDeque<Integer> samples;

        /** Creates an empty chart sample series. */
        private Chart() {
            this.samples = new ArrayDeque<>();
        }

        void addSample(int count) {
            if (samples.size() == SAMPLE_LIMIT) {
                samples.removeFirst();
            }
            samples.addLast(count);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int peak = Math.max(1, samples.stream().mapToInt(Integer::intValue).max().orElse(0));
            long step = Math.ceilDiv((long) peak, TARGET_TICKS);
            long maximum = Math.ceilDiv(peak, step) * step;
            var formatter = NumberFormat.getIntegerInstance(Locale.US);
            var font = g.getFontMetrics();
            int left = Math.max(font.stringWidth("Players"), font.stringWidth(formatter.format(maximum))) + AXIS_LABEL_PADDING;
            int right = getWidth() - RIGHT_PADDING;
            int top = getInsets().top + font.getHeight() + VERTICAL_PADDING;
            int bottom = getHeight() - font.getDescent() - VERTICAL_PADDING;
            if (right <= left || bottom <= top) {
                return;
            }

            g.setColor(getForeground());
            g.drawString("Players", TITLE_LEFT_PADDING, top - VERTICAL_PADDING);
            g.drawLine(left, top, left, bottom);
            g.drawLine(left, bottom, right, bottom);
            for (long count = 0; count <= maximum; count += step) {
                int y = bottom - (int) Math.round((double) count / maximum * (bottom - top));
                String label = formatter.format(count);
                g.drawLine(left - TICK_LENGTH, y, left, y);
                g.drawString(label, left - VERTICAL_PADDING - font.stringWidth(label), y + font.getAscent() / LABEL_BASELINE_DIVISOR);
            }

            int index = 0;
            int previousX = 0;
            int previousY = 0;
            for (int count : samples) {
                int x = left + index * (right - left) / (SAMPLE_LIMIT - 1);
                int y = bottom - (int) Math.round((double) count / maximum * (bottom - top));
                if (index == 0) {
                    g.fillOval(x - POINT_RADIUS, y - POINT_RADIUS, POINT_DIAMETER, POINT_DIAMETER);
                } else {
                    g.drawLine(previousX, previousY, x, y);
                }
                index++;
                previousX = x;
                previousY = y;
            }
        }
    }
}

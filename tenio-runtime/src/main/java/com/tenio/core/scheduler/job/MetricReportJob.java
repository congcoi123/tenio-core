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

package com.tenio.core.scheduler.job;

import com.tenio.core.bootstrap.annotation.Component;
import com.tenio.core.bootstrap.annotation.Scheduled;
import com.tenio.core.configuration.constant.CoreConstant;
import com.tenio.core.network.statistic.NetworkReaderStatistic;
import com.tenio.core.network.statistic.NetworkWriterStatistic;
import com.tenio.core.scheduler.task.CcuReportTask;
import com.tenio.core.scheduler.task.DeadlockScanTask;
import com.tenio.core.scheduler.task.SystemMonitoringTask;
import com.tenio.core.scheduler.task.TrafficCounterTask;
import com.tenio.core.server.Server;

/**
 * Collects server metrics on the injector-owned scheduler.
 */
@Component(profile = CoreConstant.METRICS_PROFILE)
public final class MetricReportJob {

    /**
     * Creates the metric reporting jobs before statistics are configured.
     */
    public MetricReportJob() {
        this.ccuReport = new CcuReportTask(Server.getInstance().getEventManager());
        this.deadlockScan = new DeadlockScanTask();
        this.systemMonitoring = new SystemMonitoringTask(Server.getInstance().getEventManager());
        this.trafficCounter = new TrafficCounterTask(Server.getInstance().getEventManager());
    }

    /**
     * Delay before the scheduled job first runs, in seconds.
     */
    private static final int INITIAL_DELAY_SECONDS = 60;
    /**
     * Interval between metric reports, in seconds.
     */
    private static final int METRICS_INTERVAL_SECONDS = 60;

    private final CcuReportTask ccuReport;
    private final DeadlockScanTask deadlockScan;
    private final SystemMonitoringTask systemMonitoring;
    private final TrafficCounterTask trafficCounter;

    /**
     * Connects counters created during network startup.
     *
     * @param reader reader statistics sampled by the job
     * @param writer writer statistics sampled by the job
     */
    public void configure(NetworkReaderStatistic reader, NetworkWriterStatistic writer) {
        ccuReport.setPlayerManager(Server.getInstance().getPlayerManager());
        trafficCounter.setNetworkReaderStatistic(reader);
        trafficCounter.setNetworkWriterStatistic(writer);
    }

    /**
     * Reports the current concurrent user count.
     */
    @Scheduled(threadName = "REPORT_CONCURRENT_USERS", intervalSeconds = METRICS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void ccuReport() {
        ccuReport.sample();
    }

    /**
     * Checks JVM threads for deadlocks.
     */
    @Scheduled(threadName = "SCAN_FOR_DEADLOCKS", intervalSeconds = METRICS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void deadlockScan() {
        deadlockScan.sample();
    }

    /**
     * Reports JVM system measurements.
     */
    @Scheduled(threadName = "REPORT_SYSTEM_METRICS", intervalSeconds = METRICS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void systemMonitoring() {
        systemMonitoring.sample();
    }

    /**
     * Reports traffic from the configured reader and writer statistics.
     */
    @Scheduled(threadName = "REPORT_NETWORK_TRAFFIC", intervalSeconds = METRICS_INTERVAL_SECONDS,
            initialDelaySeconds = INITIAL_DELAY_SECONDS)
    public void trafficCounter() {
        trafficCounter.sample();
    }
}

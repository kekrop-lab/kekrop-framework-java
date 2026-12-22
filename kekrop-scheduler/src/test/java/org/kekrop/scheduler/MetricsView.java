package org.kekrop.scheduler;

import org.jetbrains.annotations.NotNull;
import org.kekrop.metrics.KekropMetrics;

/** Reads the scheduler's metrics back from the Prometheus scrape of the shared registry. */
final class MetricsView {

    private MetricsView() {}

    /** The value of {@code scheduler.runs} for one job and outcome, {@code 0} when absent. */
    static long runs(@NotNull String job, @NotNull String outcome) {
        return sum("scheduler_runs_total{", "job=\"" + job + "\"", "outcome=\"" + outcome + "\"");
    }

    /** How many durations {@code scheduler.run} recorded for one job. */
    static long recordedRuns(@NotNull String job) {
        return sum("scheduler_run_seconds_count{", "job=\"" + job + "\"", "");
    }

    private static long sum(String prefix, String first, String second) {
        long total = 0;
        for (String line : KekropMetrics.scrape().split("\n")) {
            if (line.startsWith(prefix) && line.contains(first) && line.contains(second)) {
                total += (long) Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
            }
        }
        return total;
    }
}

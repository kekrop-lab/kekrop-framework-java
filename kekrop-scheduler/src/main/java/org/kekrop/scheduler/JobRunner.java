package org.kekrop.scheduler;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.logger.KekropLogger;
import org.kekrop.metrics.KekropCounter;
import org.kekrop.metrics.KekropMetrics;
import org.kekrop.metrics.KekropTimer;

/**
 * Runs one job on its own virtual thread (SCHEDULER-MODULE-3).
 *
 * <p>One thread does both the waiting and the running, so a job never runs in parallel with itself. A tick
 * that falls during a run cannot start a second one: when the run ends, the ticks that fell before its end
 * are counted as skipped and the job waits for the first tick that is not behind it (SCHEDULER-TIMING-4).
 */
final class JobRunner implements Runnable {

    private static final KekropLogger LOG = KekropLogger.getLogger(JobRunner.class);

    @NotNull private final String id;
    @NotNull private final Runnable body;
    @NotNull private final SchedulerClock clock;
    @NotNull private final Instant firstTick;
    @NotNull private final Duration period;
    @NotNull private final KekropCounter success;
    @NotNull private final KekropCounter failure;
    @NotNull private final KekropCounter skipped;
    @NotNull private final KekropTimer timer;
    @NotNull private final Thread thread;

    // Guards running/stopped: stopping() must interrupt a waiting thread but never a running one,
    // and the
    // thread must not start a run after stopping() decided it should not.
    @NotNull private final Object lock = new Object();
    private boolean running;
    private boolean stopped;

    JobRunner(@NotNull JobDescriptor job, @NotNull SchedulerClock clock) {
        this.clock = clock;
        Instant start = clock.now();
        this.firstTick =
                job.anchored() ? firstAnchoredTick(start, job.atHour(), job.atMinute()) : start;
        this.period = job.period();
        // Validated before a runner is built; the checks only satisfy the nullable record
        // components.
        this.id = Objects.requireNonNull(job.id(), "job id");
        this.body = Objects.requireNonNull(job.run(), "job runnable");
        this.success = KekropMetrics.counter("scheduler.runs", "job", id, "outcome", "success");
        this.failure = KekropMetrics.counter("scheduler.runs", "job", id, "outcome", "failure");
        this.skipped = KekropMetrics.counter("scheduler.runs", "job", id, "outcome", "skipped");
        this.timer = KekropMetrics.timer("scheduler.run", "job", id);
        this.thread =
                Thread.ofVirtual()
                        .name("kekrop-scheduler-" + id)
                        // An Error is deliberately not caught (SCHEDULER-FAILURE-3); this only
                        // makes the end of the
                        // job visible in the application log instead of on stderr.
                        .uncaughtExceptionHandler((t, e) ->
                                LOG.error("Job '" + id + "' ended for good after an uncaught " + e))
                        .unstarted(this);
    }

    /**
     * The first instant at or after {@code start} whose UTC time of day is {@code atHour:atMinute}
     * (unset minute reads as 0); an anchor equal to {@code start} counts as today (SCHEDULER-TIMING-2).
     */
    static @NotNull Instant firstAnchoredTick(@NotNull Instant start, int atHour, int atMinute) {
        LocalTime anchor = LocalTime.of(atHour, atMinute == JobDescriptor.UNSET ? 0 : atMinute);
        LocalDate today = start.atZone(ZoneOffset.UTC).toLocalDate();
        Instant candidate = today.atTime(anchor).toInstant(ZoneOffset.UTC);
        return candidate.isBefore(start)
                ? today.plusDays(1).atTime(anchor).toInstant(ZoneOffset.UTC)
                : candidate;
    }

    void start() {
        thread.start();
    }

    /** Forbids new runs and wakes the thread if it is waiting; a run in progress is left alone. */
    void stop() {
        synchronized (lock) {
            stopped = true;
            if (!running) {
                thread.interrupt();
            }
        }
    }

    /** Blocks until the job thread has ended, however long its run in progress takes. */
    void awaitEnd() throws InterruptedException {
        thread.join();
    }

    @Override
    public void run() {
        long index = 0;
        while (true) {
            try {
                clock.sleepUntil(firstTick.plus(period.multipliedBy(index)));
            } catch (InterruptedException e) {
                // stop() sets `stopped` before it interrupts; any other interrupt is not ours to
                // obey, so
                // the job keeps its schedule (SCHEDULER-MODULE-4: only stopping() ends a job
                // thread).
                synchronized (lock) {
                    if (stopped) {
                        return;
                    }
                }
                continue;
            }
            synchronized (lock) {
                if (stopped) {
                    return;
                }
                running = true;
            }
            Instant started = clock.now();
            boolean ok = true;
            try {
                body.run();
            } catch (Exception e) {
                ok = false;
                LOG.warn("Job '" + id + "' failed: " + e);
            }
            clearInterruptFlag();
            Instant ended = clock.now();
            Duration took = Duration.between(started, ended);
            timer.record(took.isNegative() ? Duration.ZERO : took);
            (ok ? success : failure).increment();
            synchronized (lock) {
                running = false;
                if (stopped) {
                    return;
                }
            }
            long next = Math.max(index + 1, firstTickNotBefore(ended));
            if (next > index + 1) {
                skipped.increment(next - index - 1);
            }
            index = next;
        }
    }

    // stop() never interrupts a running job, so a flag set here is the job's own (the
    // catch-and-reinterrupt idiom); clearing it keeps the next wait from ending the schedule.
    // The returned flag value is deliberately unused: only the clearing side effect is wanted.
    @SuppressWarnings("ResultOfMethodCallIgnored")
    private static void clearInterruptFlag() {
        Thread.interrupted();
    }

    /** The smallest tick index whose tick is not before {@code instant}. */
    private long firstTickNotBefore(@NotNull Instant instant) {
        Duration elapsed = Duration.between(firstTick, instant);
        if (elapsed.isNegative() || elapsed.isZero()) {
            return 0;
        }
        long whole = elapsed.dividedBy(period);
        return elapsed.equals(period.multipliedBy(whole)) ? whole : whole + 1;
    }
}

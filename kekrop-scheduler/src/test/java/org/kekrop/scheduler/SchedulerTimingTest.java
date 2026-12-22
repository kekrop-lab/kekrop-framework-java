package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Scheduler timing, skipping and metrics over a hand-driven clock")
class SchedulerTimingTest extends SchedulerTestBase {

    // Pins: SCHEDULER-TIMING-1 SCHEDULER-MODULE-3
    @Test
    @DisplayName(
            "an unanchored job runs at once, then at a fixed rate independent of how long a run takes")
    void unanchoredJobRunsAtOnceThenAtAFixedRate() {
        FakeClock clock = new FakeClock(T0);
        AtomicInteger runs = new AtomicInteger();
        start(
                clock,
                jobs ->
                        jobs.job(
                                jobId("a"),
                                0,
                                0,
                                10,
                                -1,
                                -1,
                                () -> {
                                    runs.incrementAndGet();
                                    // Every run lasts three minutes: the ticks must stay on start +
                                    // N * period regardless.
                                    clock.advanceBy(Duration.ofMinutes(3));
                                }));

        await("the immediate first run", () -> runs.get() == 1);
        await(
                "the wait for tick 1",
                () ->
                        clock.pendingDeadlines()
                                .equals(java.util.List.of(T0.plus(Duration.ofMinutes(10)))));

        clock.advanceTo(T0.plus(Duration.ofMinutes(10)));
        await("tick 1", () -> runs.get() == 2);
        await(
                "the wait for tick 2",
                () ->
                        clock.pendingDeadlines()
                                .equals(java.util.List.of(T0.plus(Duration.ofMinutes(20)))));
    }

    // Pins: SCHEDULER-TIMING-2 SCHEDULER-TIMING-3 SCHEDULER-ANNOTATION-2
    @Test
    @DisplayName(
            "an anchored job first runs at the next UTC anchor, not at start, then every period")
    void anchoredJobWaitsForTheNextAnchor() {
        FakeClock clock = new FakeClock(T0); // 10:00 UTC, the anchor 03:30 has passed today
        AtomicInteger runs = new AtomicInteger();
        start(clock, jobs -> jobs.job(jobId("a"), 1, 0, 0, 3, 30, runs::incrementAndGet));

        Instant tomorrow = Instant.parse("2030-01-02T03:30:00Z");
        await(
                "the wait for the first anchored tick",
                () -> clock.pendingDeadlines().equals(java.util.List.of(tomorrow)));
        assertThat(runs).hasValue(0);

        clock.advanceTo(tomorrow);
        await("the first anchored run", () -> runs.get() == 1);
        await(
                "the wait for the next day",
                () ->
                        clock.pendingDeadlines()
                                .equals(java.util.List.of(tomorrow.plus(Duration.ofDays(1)))));
    }

    // Pins: SCHEDULER-TIMING-2
    @Test
    @DisplayName(
            "an anchor still ahead today runs today, an anchor equal to the start runs at once")
    void anchorAheadTodayAndAnchorEqualToStart() {
        FakeClock ahead = new FakeClock(Instant.parse("2030-01-01T02:00:00Z"));
        start(ahead, jobs -> jobs.job(jobId("ahead"), 1, 0, 0, 3, 30, () -> {}));
        await(
                "today's anchor",
                () ->
                        ahead.pendingDeadlines()
                                .equals(java.util.List.of(Instant.parse("2030-01-01T03:30:00Z"))));

        FakeClock equal = new FakeClock(Instant.parse("2030-01-01T03:30:00Z"));
        AtomicInteger runs = new AtomicInteger();
        start(equal, jobs -> jobs.job(jobId("equal"), 1, 0, 0, 3, 30, runs::incrementAndGet));
        await("the run at the start instant", () -> runs.get() == 1);
    }

    // Pins: SCHEDULER-TIMING-2 SCHEDULER-ANNOTATION-2
    @Test
    @DisplayName(
            "an unset anchor minute reads as minute 0 and the first tick is a pure function of the start")
    void unsetAnchorMinuteIsMinuteZero() {
        Instant start = Instant.parse("2030-01-01T03:59:59Z");
        assertThat(JobRunner.firstAnchoredTick(start, 4, -1))
                .isEqualTo(Instant.parse("2030-01-01T04:00:00Z"));
        assertThat(JobRunner.firstAnchoredTick(start, 3, -1))
                .isEqualTo(Instant.parse("2030-01-02T03:00:00Z"));
        assertThat(JobRunner.firstAnchoredTick(start, 3, 59))
                .isEqualTo(Instant.parse("2030-01-02T03:59:00Z"));
    }

    // Pins: SCHEDULER-TIMING-3
    @Test
    @DisplayName(
            "with days above 1 the first tick is the next anchor and the step is the whole period")
    void multiDayAnchoredPeriodAndMixedStep() {
        FakeClock clock = new FakeClock(T0);
        start(
                clock,
                jobs -> {
                    jobs.job(jobId("three-days"), 3, 0, 0, 12, -1, () -> {});
                    jobs.job(jobId("day-and-two-hours"), 1, 2, 0, 12, -1, () -> {});
                });
        Instant first = Instant.parse("2030-01-01T12:00:00Z");
        await(
                "both first anchored ticks",
                () -> clock.pendingDeadlines().equals(java.util.List.of(first, first)));

        clock.advanceTo(first);
        // The first tick is the same instant; afterwards the steps are 3 days and 26 hours.
        await(
                "the steps after the first tick",
                () ->
                        clock.pendingDeadlines()
                                .equals(
                                        java.util.List.of(
                                                first.plus(Duration.ofHours(26)),
                                                first.plus(Duration.ofDays(3)))));
    }

    // Pins: SCHEDULER-TIMING-4 SCHEDULER-METRICS-1 SCHEDULER-METRICS-2
    @Test
    @DisplayName(
            "ticks that fall during a long run are skipped and counted, never queued or run in parallel")
    void longRunSkipsTicks() {
        FakeClock clock = new FakeClock(T0);
        String id = jobId("a");
        AtomicInteger inRun = new AtomicInteger();
        AtomicInteger maxParallel = new AtomicInteger();
        AtomicInteger runs = new AtomicInteger();
        start(
                clock,
                jobs ->
                        jobs.job(
                                id,
                                0,
                                0,
                                10,
                                -1,
                                -1,
                                () -> {
                                    int now = inRun.incrementAndGet();
                                    maxParallel.accumulateAndGet(now, Math::max);
                                    if (runs.incrementAndGet() == 1) {
                                        // Ticks 1 and 2 (T0+10m, T0+20m) fall inside this 25-minute
                                        // run.
                                        clock.advanceBy(Duration.ofMinutes(25));
                                    }
                                    inRun.decrementAndGet();
                                }));

        await(
                "the wait after the long run",
                () ->
                        clock.pendingDeadlines()
                                .equals(java.util.List.of(T0.plus(Duration.ofMinutes(30)))));
        assertThat(runs).hasValue(1);
        assertThat(MetricsView.runs(id, "skipped")).isEqualTo(2);
        assertThat(MetricsView.runs(id, "success")).isEqualTo(1);
        // Skipped ticks record no duration; only the one run did.
        assertThat(MetricsView.recordedRuns(id)).isEqualTo(1);

        clock.advanceTo(T0.plus(Duration.ofMinutes(30)));
        await("the following tick", () -> runs.get() == 2);
        assertThat(maxParallel).hasValue(1);
    }

    // Pins: SCHEDULER-FAILURE-1 SCHEDULER-METRICS-1 SCHEDULER-METRICS-2
    @Test
    @DisplayName(
            "a throwing run is logged at warning with the job id, counted as failure, and the next tick still runs")
    void throwingRunIsLoggedCountedAndTheNextTickRuns() {
        FakeClock clock = new FakeClock(T0);
        String id = jobId("a");
        AtomicInteger runs = new AtomicInteger();
        try (CapturingLog log = new CapturingLog()) {
            start(
                    clock,
                    jobs ->
                            jobs.job(
                                    id,
                                    0,
                                    0,
                                    10,
                                    -1,
                                    -1,
                                    () -> {
                                        if (runs.incrementAndGet() == 1) {
                                            throw new IllegalStateException("boom-" + id);
                                        }
                                    }));
            await(
                    "the failing run and the wait for tick 1",
                    () ->
                            runs.get() == 1
                                    && clock.pendingDeadlines()
                                            .equals(
                                                    java.util.List.of(
                                                            T0.plus(Duration.ofMinutes(10)))));

            assertThat(log.lines)
                    .anySatisfy(line ->
                            assertThat(line)
                                    .startsWith("WARNING")
                                    .contains(id)
                                    .contains("IllegalStateException")
                                    .contains("boom-" + id));
            assertThat(MetricsView.runs(id, "failure")).isEqualTo(1);

            clock.advanceTo(T0.plus(Duration.ofMinutes(10)));
            await("the next tick after the failure", () -> runs.get() == 2);
            await("its success", () -> MetricsView.runs(id, "success") == 1);
            // The timer records failures and successes alike.
            assertThat(MetricsView.recordedRuns(id)).isEqualTo(2);
        }
    }

    // Pins: SCHEDULER-FAILURE-1 SCHEDULER-MODULE-4
    @Test
    @DisplayName(
            "a run that leaves the thread's interrupt flag set does not end the job: the next tick still runs")
    void reassertedInterruptFlagDoesNotEndTheJob() {
        FakeClock clock = new FakeClock(T0);
        String id = jobId("a");
        AtomicInteger runs = new AtomicInteger();
        start(
                clock,
                jobs ->
                        jobs.job(
                                id,
                                0,
                                0,
                                10,
                                -1,
                                -1,
                                () -> {
                                    runs.incrementAndGet();
                                    // The catch-InterruptedException-and-reinterrupt idiom, as the
                                    // job's own code would leave it.
                                    Thread.currentThread().interrupt();
                                }));
        await(
                "the first run and the wait for tick 1",
                () ->
                        runs.get() == 1
                                && clock.pendingDeadlines()
                                        .equals(
                                                java.util.List.of(
                                                        T0.plus(Duration.ofMinutes(10)))));

        clock.advanceTo(T0.plus(Duration.ofMinutes(10)));
        await("tick 1", () -> runs.get() == 2);
        await(
                "the wait for tick 2",
                () ->
                        clock.pendingDeadlines()
                                .equals(java.util.List.of(T0.plus(Duration.ofMinutes(20)))));
        assertThat(MetricsView.runs(id, "success")).isEqualTo(2);
    }

    // Pins: SCHEDULER-FAILURE-2 SCHEDULER-MODULE-3
    @Test
    @DisplayName(
            "one job failing, or blocking in a long run, leaves another job's timing and outcome untouched")
    void oneJobDoesNotAffectAnother() throws Exception {
        FakeClock clock = new FakeClock(T0);
        String failing = jobId("failing");
        String steady = jobId("steady");
        AtomicInteger steadyRuns = new AtomicInteger();
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        AtomicInteger blockedRuns = new AtomicInteger();
        String blocked = jobId("blocked");
        start(
                clock,
                jobs -> {
                    jobs.job(
                            failing,
                            0,
                            0,
                            10,
                            -1,
                            -1,
                            () -> {
                                throw new IllegalStateException("always");
                            });
                    jobs.job(
                            blocked,
                            0,
                            0,
                            10,
                            -1,
                            -1,
                            () -> {
                                blockedRuns.incrementAndGet();
                                try {
                                    release.await();
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                            });
                    jobs.job(steady, 0, 0, 10, -1, -1, steadyRuns::incrementAndGet);
                });
        try {
            await(
                    "the first runs",
                    () ->
                            steadyRuns.get() == 1
                                    && blockedRuns.get() == 1
                                    && MetricsView.runs(failing, "failure") == 1);

            Instant tick = T0.plus(Duration.ofMinutes(10));
            clock.advanceTo(tick);
            await(
                    "the steady job's next tick while one job fails and another blocks",
                    () -> steadyRuns.get() == 2 && MetricsView.runs(failing, "failure") == 2);
            assertThat(blockedRuns).hasValue(1);
            assertThat(MetricsView.runs(steady, "failure")).isZero();
            assertThat(MetricsView.runs(steady, "success")).isEqualTo(2);
        } finally {
            release.countDown();
        }
    }

    // Pins: SCHEDULER-FAILURE-3 SCHEDULER-MODULE-4
    @Test
    @DisplayName(
            "an Error ends only that job's thread: it never runs again, other jobs continue, stopping() does not wait for it")
    void errorEndsOnlyThatJob() {
        FakeClock clock = new FakeClock(T0);
        AtomicInteger dying = new AtomicInteger();
        AtomicInteger steady = new AtomicInteger();
        try (CapturingLog log = new CapturingLog()) {
            KekropSchedulerModule module =
                    start(
                            clock,
                            jobs -> {
                                jobs.job(
                                        jobId("dying"),
                                        0,
                                        0,
                                        10,
                                        -1,
                                        -1,
                                        () -> {
                                            dying.incrementAndGet();
                                            throw new AssertionError("fatal");
                                        });
                                jobs.job(
                                        jobId("steady"), 0, 0, 10, -1, -1, steady::incrementAndGet);
                            });
            // Only the steady job is still waiting for a tick: the dying thread has ended.
            await(
                    "the dying job to end",
                    () ->
                            dying.get() == 1
                                    && steady.get() == 1
                                    && clock.pendingDeadlines().size() == 1);

            clock.advanceTo(T0.plus(Duration.ofMinutes(10)));
            await("the steady job's next tick", () -> steady.get() == 2);
            await("the steady job's next wait", () -> clock.pendingDeadlines().size() == 1);
            assertThat(dying).hasValue(1);
            assertThat(MetricsView.runs(jobId("dying"), "failure")).isZero();
            assertThat(log.lines)
                    .anySatisfy(line ->
                            assertThat(line).contains(jobId("dying")).contains("AssertionError"));

            module.stopping();
            assertThat(module.ready()).isFalse();
        }
    }
}

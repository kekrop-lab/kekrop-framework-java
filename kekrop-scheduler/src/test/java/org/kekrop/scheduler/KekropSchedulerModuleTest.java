package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.lifecycle.KekropLifecycleException;
import org.kekrop.lifecycle.KekropModule;

@DisplayName("KekropSchedulerModule lifecycle contract")
class KekropSchedulerModuleTest extends SchedulerTestBase {

    // Pins: SCHEDULER-MODULE-1
    @Test
    @DisplayName("the module is a KekropModule with id kekrop-scheduler and no ordering constraint")
    void idAndNoOrdering() {
        KekropSchedulerModule module = new KekropSchedulerModule();
        assertThat(module).isInstanceOf(KekropModule.class);
        assertThat(module.id()).isEqualTo("kekrop-scheduler");
        assertThat(module.after()).isEmpty();
    }

    // Pins: SCHEDULER-REGISTRAR-1 SCHEDULER-REGISTRAR-2
    @Test
    @DisplayName(
            "providers of two registrars contribute to one builder and each descriptor keeps its schedule")
    void twoRegistrarsShareOneBuilder() {
        FakeClock clock = new FakeClock(T0);
        try (CapturingLog log = new CapturingLog()) {
            init(
                    clock,
                    jobs -> jobs.job(jobId("first"), 1, 2, 30, 3, 5, () -> {}),
                    jobs -> jobs.job(jobId("second"), 0, 0, 15, -1, -1, () -> {}));

            assertThat(log.lines)
                    .anySatisfy(line ->
                            assertThat(line)
                                    .contains(jobId("first"))
                                    .contains("1d 2h 30m")
                                    .contains("03:05 UTC"));
            assertThat(log.lines)
                    .anySatisfy(line -> assertThat(line).contains(jobId("second")).contains("15m"));
        }
    }

    // Pins: SCHEDULER-MODULE-2
    @Test
    @DisplayName("init logs one line per job, starts no thread and runs nothing")
    void initLogsAndStartsNothing() {
        FakeClock clock = new FakeClock(T0);
        AtomicInteger runs = new AtomicInteger();
        try (CapturingLog log = new CapturingLog()) {
            KekropSchedulerModule module =
                    init(
                            clock,
                            jobs -> {
                                jobs.job(jobId("a"), 0, 1, 0, -1, -1, runs::incrementAndGet);
                                jobs.job(jobId("b"), 2, 0, 0, 4, -1, runs::incrementAndGet);
                            });

            assertThat(
                            log.lines.stream()
                                    .filter(line ->
                                            line.startsWith("INFO")
                                                    && line.contains("#" + testName))
                                    .count())
                    .isEqualTo(2);
            assertThat(runs).hasValue(0);
            assertThat(clock.pendingDeadlines()).isEmpty();
            assertThat(module.ready()).isFalse();
        }
    }

    // Pins: SCHEDULER-MODULE-2 SCHEDULER-MODULE-6
    @Test
    @DisplayName(
            "zero jobs is fine: init logs that there are none and the module is ready after started()")
    void zeroJobsStartsCleanly() {
        FakeClock clock = new FakeClock(T0);
        try (CapturingLog log = new CapturingLog()) {
            KekropSchedulerModule module = init(clock, jobs -> {});
            assertThat(log.lines)
                    .anySatisfy(line ->
                            assertThat(line).startsWith("INFO").contains("no scheduled jobs"));
            assertThat(module.ready()).isFalse();

            module.started();
            assertThat(module.ready()).isTrue();

            module.stopping();
            assertThat(module.ready()).isFalse();
        }
    }

    // Pins: SCHEDULER-MODULE-3
    @Test
    @DisplayName("each job runs on its own virtual thread")
    void eachJobHasItsOwnVirtualThread() {
        FakeClock clock = new FakeClock(T0);
        AtomicReference<Thread> first = new AtomicReference<>();
        AtomicReference<Thread> second = new AtomicReference<>();
        start(
                clock,
                jobs -> {
                    jobs.job(jobId("a"), 0, 0, 10, -1, -1, () -> first.set(Thread.currentThread()));
                    jobs.job(
                            jobId("b"), 0, 0, 10, -1, -1, () -> second.set(Thread.currentThread()));
                });
        await("both first runs", () -> first.get() != null && second.get() != null);

        assertThat(first.get().isVirtual()).isTrue();
        assertThat(second.get().isVirtual()).isTrue();
        assertThat(first.get()).isNotSameAs(second.get());
    }

    // Pins: SCHEDULER-MODULE-6
    @Test
    @DisplayName(
            "ready() is false before started(), true after it and false again once stopping() begins")
    void readyFollowsTheLifecycle() throws Exception {
        FakeClock clock = new FakeClock(T0);
        CountDownLatch inRun = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        KekropSchedulerModule module =
                init(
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
                                            inRun.countDown();
                                            await(release);
                                        }));
        assertThat(module.ready()).isFalse();

        module.started();
        assertThat(module.ready()).isTrue();

        inRun.await();
        CompletableFuture<Void> stopping = CompletableFuture.runAsync(module::stopping);
        await("ready() to turn false as stopping() begins", () -> !module.ready());
        assertThat(stopping).isNotDone();
        release.countDown();
        stopping.get(20, TimeUnit.SECONDS);
        assertThat(module.ready()).isFalse();
    }

    // Pins: SCHEDULER-MODULE-4
    @Test
    @DisplayName(
            "stopping() waits for a run in progress without interrupting it and no run starts after it returns")
    void stoppingWaitsForARunInProgress() throws Exception {
        FakeClock clock = new FakeClock(T0);
        CountDownLatch inRun = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();
        AtomicInteger interrupts = new AtomicInteger();
        KekropSchedulerModule module =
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
                                            inRun.countDown();
                                            if (!await(release)) {
                                                interrupts.incrementAndGet();
                                            }
                                        }));
        inRun.await();

        CompletableFuture<Void> stopping = CompletableFuture.runAsync(module::stopping);
        // A stopping() that did not wait would be done by now; the bounded get is the only wait on
        // the clock.
        assertThatThrownBy(() -> stopping.get(300, TimeUnit.MILLISECONDS))
                .isInstanceOf(TimeoutException.class);

        release.countDown();
        stopping.get(20, TimeUnit.SECONDS);
        assertThat(interrupts).hasValue(0);

        clock.advanceBy(Duration.ofMinutes(60));
        assertThat(runs).hasValue(1);
        assertThat(clock.pendingDeadlines()).isEmpty();
    }

    // Pins: SCHEDULER-MODULE-4
    @Test
    @DisplayName(
            "a job waiting for its next tick ends at once on stopping(), which can be repeated")
    void stoppingEndsWaitingJobsAndRepeats() {
        FakeClock clock = new FakeClock(T0);
        AtomicInteger runs = new AtomicInteger();
        KekropSchedulerModule module =
                start(clock, jobs -> jobs.job(jobId("a"), 0, 0, 10, -1, -1, runs::incrementAndGet));
        await(
                "the job to wait for its next tick",
                () -> runs.get() == 1 && clock.pendingDeadlines().size() == 1);

        module.stopping();
        assertThat(clock.pendingDeadlines()).isEmpty();
        assertThatCode(module::stopping).doesNotThrowAnyException();
        clock.advanceBy(Duration.ofMinutes(60));
        assertThat(runs).hasValue(1);
    }

    // Pins: SCHEDULER-MODULE-4 SCHEDULER-MODULE-5
    @Test
    @DisplayName(
            "stopping() and shutdown() return at once when started() never ran and throw nothing, repeatedly")
    void stoppingAndShutdownAreSafeAtEveryPoint() {
        KekropSchedulerModule fresh = new KekropSchedulerModule();
        assertThatCode(fresh::shutdown).doesNotThrowAnyException();
        assertThatCode(fresh::stopping).doesNotThrowAnyException();
        assertThatCode(fresh::shutdown).doesNotThrowAnyException();

        FakeClock clock = new FakeClock(T0);
        KekropSchedulerModule initialized =
                init(clock, jobs -> jobs.job(jobId("a"), 0, 0, 10, -1, -1, () -> {}));
        assertThatCode(initialized::stopping).doesNotThrowAnyException();
        assertThatCode(initialized::shutdown).doesNotThrowAnyException();

        KekropSchedulerModule running =
                start(clock, jobs -> jobs.job(jobId("b"), 0, 0, 10, -1, -1, () -> {}));
        running.stopping();
        assertThatCode(running::shutdown).doesNotThrowAnyException();
        assertThatCode(running::shutdown).doesNotThrowAnyException();
        assertThatCode(running::stopping).doesNotThrowAnyException();
    }

    // Pins: SCHEDULER-MODULE-4 SCHEDULER-MODULE-6
    @Test
    @DisplayName(
            "stopping() is terminal: a started() after it starts no job and leaves ready() false")
    void startedAfterStoppingStartsNothing() {
        FakeClock clock = new FakeClock(T0);
        AtomicInteger runs = new AtomicInteger();
        KekropSchedulerModule module =
                init(clock, jobs -> jobs.job(jobId("a"), 0, 0, 10, -1, -1, runs::incrementAndGet));

        module.stopping();
        assertThatCode(module::started).doesNotThrowAnyException();

        assertThat(module.ready()).isFalse();
        assertThat(clock.pendingDeadlines()).isEmpty();
        assertThat(runs).hasValue(0);
    }

    // Pins: SCHEDULER-VALIDATION-1 SCHEDULER-VALIDATION-2
    @Test
    @DisplayName(
            "every broken rule of a descriptor fails init with a KekropLifecycleException naming the job and the rule")
    void invalidDescriptorsFailInit() {
        record Case(
                String name,
                int days,
                int hours,
                int minutes,
                int atHour,
                int atMinute,
                String rule) {}
        List<Case> cases =
                List.of(
                        new Case(
                                "no-period",
                                0,
                                0,
                                0,
                                -1,
                                -1,
                                "at least one of days, hours and minutes"),
                        new Case("negative-days", -1, 5, 0, -1, -1, "must not be negative"),
                        new Case("negative-hours", 1, -1, 0, -1, -1, "must not be negative"),
                        new Case("negative-minutes", 1, 0, -2, -1, -1, "must not be negative"),
                        new Case(
                                "at-hour-without-days",
                                0,
                                5,
                                0,
                                3,
                                -1,
                                "atHour is allowed only with days > 0"),
                        new Case("at-hour-too-big", 1, 0, 0, 24, -1, "atHour must be 0-23"),
                        new Case("at-hour-below-unset", 1, 0, 0, -2, -1, "atHour must be 0-23"),
                        new Case(
                                "at-minute-without-hour",
                                1,
                                0,
                                0,
                                -1,
                                5,
                                "atMinute is allowed only with atHour set"),
                        new Case("at-minute-too-big", 1, 0, 0, 3, 60, "atMinute must be 0-59"),
                        new Case("at-minute-below-unset", 1, 0, 0, 3, -2, "atMinute must be 0-59"));

        for (Case c : cases) {
            String id = jobId(c.name());
            FakeClock clock = new FakeClock(T0);
            assertThatThrownBy(() ->
                            init(
                                    clock,
                                    jobs ->
                                            jobs.job(
                                                    id,
                                                    c.days(),
                                                    c.hours(),
                                                    c.minutes(),
                                                    c.atHour(),
                                                    c.atMinute(),
                                                    () -> {})))
                    .as(c.name())
                    .isInstanceOf(KekropLifecycleException.class)
                    .hasMessageContaining(id)
                    .hasMessageContaining(c.rule());
            assertThat(clock.pendingDeadlines()).isEmpty();
        }
    }

    // Pins: SCHEDULER-VALIDATION-1 SCHEDULER-VALIDATION-2
    @Test
    @DisplayName(
            "a blank job id and a missing Runnable fail init too, and a valid anchor combination passes")
    void blankIdAndMissingRunnableFailInit() {
        FakeClock clock = new FakeClock(T0);
        assertThatThrownBy(() -> init(clock, jobs -> jobs.job(" ", 0, 0, 5, -1, -1, () -> {})))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("job id is blank");
        assertThatThrownBy(() -> init(clock, jobs -> jobs.job(null, 0, 0, 5, -1, -1, () -> {})))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining("job id is blank");
        String id = jobId("no-run");
        assertThatThrownBy(() -> init(clock, jobs -> jobs.job(id, 0, 0, 5, -1, -1, null)))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(id)
                .hasMessageContaining("Runnable");

        assertThatCode(() -> init(clock, jobs -> jobs.job(jobId("ok"), 1, 0, 0, 23, 59, () -> {})))
                .doesNotThrowAnyException();
    }

    // Pins: SCHEDULER-VALIDATION-3
    @Test
    @DisplayName("a duplicate job id fails init naming it, within one registrar and across two")
    void duplicateJobIdFailsInit() {
        String id = jobId("dup");
        FakeClock clock = new FakeClock(T0);
        assertThatThrownBy(() ->
                        init(
                                clock,
                                jobs -> {
                                    jobs.job(id, 0, 0, 5, -1, -1, () -> {});
                                    jobs.job(id, 0, 0, 7, -1, -1, () -> {});
                                }))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(id);

        assertThatThrownBy(() ->
                        init(
                                clock,
                                jobs -> jobs.job(id, 0, 0, 5, -1, -1, () -> {}),
                                jobs -> jobs.job(id, 0, 0, 5, -1, -1, () -> {})))
                .isInstanceOf(KekropLifecycleException.class)
                .hasMessageContaining(id)
                .hasMessageContaining(FirstTestRegistrar.class.getName())
                .hasMessageContaining(SecondTestRegistrar.class.getName());
        assertThat(clock.pendingDeadlines()).isEmpty();
    }

    // Pins: SCHEDULER-REGISTRAR-1
    @Test
    @DisplayName("discovery reads the context class loader: no registrar visible means zero jobs")
    void discoveryUsesTheContextClassLoader() {
        KekropSchedulerModule module = new KekropSchedulerModule(new FakeClock(T0));
        Thread.currentThread()
                .setContextClassLoader(
                        new ServicesClassLoader(
                                java.util.Map.of(KekropJobRegistrar.class, List.of())));
        try (CapturingLog log = new CapturingLog()) {
            module.init(org.kekrop.lifecycle.KekropModuleRegistry.builder().build());
            assertThat(log.lines)
                    .anySatisfy(line -> assertThat(line).contains("no scheduled jobs"));
        } finally {
            module.stopping();
        }
    }

    /** Waits for the latch; {@code false} when the thread was interrupted instead. */
    private static boolean await(CountDownLatch latch) {
        try {
            latch.await();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}

package org.kekrop.it.scheduler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.kekrop.it.scheduler.RunRecord.Event;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.metrics.KekropMetrics;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One application of the built sandbox, started once with {@link KekropLifecycle#start()} and shut down by the
 * last test, which does it while the slow job's run is in progress. The jobs declare {@code @Every(minutes = 1)}:
 * every assertion rests on the immediate first run and on recorded events, never on a second tick and never on a
 * sleep that "proves" an absence (SCHEDULER-E2E-MECHANISM-6, SCHEDULER-E2E-TESTING-2).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SchedulerLifecycleIT {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final String SCHEDULER_ID = "kekrop-scheduler";

    private final List<TimedLog> logs = new CopyOnWriteArrayList<>();
    private final Handler logHandler = new Handler() {
        @Override
        public void publish(LogRecord logRecord) {
            logs.add(new TimedLog(logRecord.getLevel(), logRecord.getMessage(), System.nanoTime()));
        }

        @Override
        public void flush() {
            // Nothing buffered.
        }

        @Override
        public void close() {
            // Nothing to release.
        }
    };

    private KekropLifecycleHandle handle;

    @BeforeAll
    void startApplication() {
        // The sandbox has neither SLF4J nor Log4j2, so the KekropLogger facade writes to java.util.logging
        // (LOGGER-FACADE-3); a handler on the root logger sees every record.
        Logger.getLogger("").addHandler(logHandler);
        handle = KekropLifecycle.start();
        awaitEvent(Jobs.HEALTHY, RunRecord.RUN_END);
        awaitEvent(Jobs.FAILING, RunRecord.RUN_END);
        awaitEvent(Jobs.SLOW, RunRecord.RUN_START);
    }

    @AfterAll
    void releaseResources() {
        // A failed test must not leave the slow run blocked or the handler installed.
        RunRecord.slowGate().countDown();
        Logger.getLogger("").removeHandler(logHandler);
    }

    // SCHEDULER-E2E-DISCOVERY-1
    @Test
    @Order(1)
    @DisplayName("SCHEDULER-E2E-DISCOVERY-1: the built jobs are found with no hand-written services file and ran at start")
    void jobsAreDiscoveredAndRunImmediately() throws IOException {
        // The sandbox source tree holds no registrar services file; the plugin wrote one to the output.
        assertThat(Path.of("src/main/resources/META-INF/services/org.kekrop.scheduler.KekropJobRegistrar")).doesNotExist();
        Path generated = Path.of("target/classes/META-INF/services/org.kekrop.scheduler.KekropJobRegistrar");
        assertThat(generated).exists();
        List<String> registrars = Files.readAllLines(generated, StandardCharsets.UTF_8).stream()
                .map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
        assertThat(registrars).hasSize(1);
        assertThat(Path.of("target/classes", registrars.get(0).replace('.', '/') + ".class")).exists();

        // The jobs ran straight after start, recorded by the jobs themselves, long before one period passed.
        for (String job : List.of(Jobs.HEALTHY, Jobs.FAILING, Jobs.SLOW)) {
            assertThat(find(job, RunRecord.RUN_START)).as("first run of %s", job).isNotNull();
        }
        // The job id is <declaring class binary name>#<method name> (SCHEDULER-REGISTRAR-2).
        assertThat(Jobs.HEALTHY).isEqualTo("org.kekrop.it.scheduler.Jobs#healthy");
        assertThat(logs).anySatisfy(log -> assertThat(log.message())
                .contains("Scheduler: job '" + Jobs.HEALTHY + "'"));
    }

    // SCHEDULER-E2E-LIFECYCLE-1
    @Test
    @Order(2)
    @DisplayName("SCHEDULER-E2E-LIFECYCLE-1: no job run starts before every module's init has completed")
    void noRunBeforeEveryInitCompleted() {
        // The only discovered modules are the test module and the scheduler, so no other init is unaccounted for.
        List<String> order = handle.startupOrder().stream().map(SchedulerLifecycleIT::idOf).toList();
        assertThat(order).containsExactly(RecorderModule.ID, SCHEDULER_ID);

        long recorderInit = find(RecorderModule.ID, RunRecord.INIT).nanos();
        // The scheduler logs one line per job at the end of its init.
        long schedulerInit = logs.stream()
                .filter(log -> log.message().startsWith("Scheduler: job '"))
                .mapToLong(TimedLog::nanos).max().orElseThrow();
        for (String job : List.of(Jobs.HEALTHY, Jobs.FAILING, Jobs.SLOW)) {
            long firstStart = find(job, RunRecord.RUN_START).nanos();
            assertThat(firstStart).as("first run of %s vs test module init", job).isGreaterThanOrEqualTo(recorderInit);
            assertThat(firstStart).as("first run of %s vs scheduler init", job).isGreaterThanOrEqualTo(schedulerInit);
        }
    }

    // SCHEDULER-E2E-FAILURE-1
    @Test
    @Order(3)
    @DisplayName("SCHEDULER-E2E-FAILURE-1: a throwing job is logged with its id and the application keeps running")
    void throwingJobIsLoggedAndTheApplicationKeepsRunning() {
        await("warning for the failing job", () -> logs.stream().anyMatch(SchedulerLifecycleIT::isFailingJobWarning));
        TimedLog warning = logs.stream().filter(SchedulerLifecycleIT::isFailingJobWarning).findFirst().orElseThrow();
        assertThat(warning.message()).contains("e2e job failure");

        KekropModule scheduler = handle.startupOrder().stream()
                .filter(module -> SCHEDULER_ID.equals(idOf(module))).findFirst().orElseThrow();
        assertThat(scheduler.ready()).isTrue();
        // The job that does not throw has its recorded run.
        assertThat(find(Jobs.HEALTHY, RunRecord.RUN_END)).isNotNull();
    }

    // SCHEDULER-E2E-FAILURE-2
    @Test
    @Order(4)
    @DisplayName("SCHEDULER-E2E-FAILURE-2: scheduler_runs_total with outcome=failure for the throwing job is scraped")
    void failureCounterIsScraped() {
        // A counter is registered at 0 when the job starts and incremented when its run ends, so wait for the value.
        await("failure counter", () -> counterAtLeastOne(Jobs.FAILING, "failure"));
        await("success counter", () -> counterAtLeastOne(Jobs.HEALTHY, "success"));
        // The job that does not throw never counted a failure (its failure series, if exposed, stays at 0).
        String healthyFailure = counterLine(Jobs.HEALTHY, "failure");
        assertThat(healthyFailure == null ? 0.0 : counterValue(healthyFailure)).isZero();
    }

    private static boolean counterAtLeastOne(String job, String outcome) {
        String line = counterLine(job, outcome);
        return line != null && counterValue(line) >= 1.0;
    }

    // SCHEDULER-E2E-LIFECYCLE-2
    @Test
    @Order(5)
    @DisplayName("SCHEDULER-E2E-LIFECYCLE-2: shutdown waits for the run in progress and no run overlaps shutdown()")
    void shutdownWaitsForTheRunInProgress() throws InterruptedException {
        // The slow run is in progress right now: it started in startApplication() and the gate is closed.
        assertThat(find(Jobs.SLOW, RunRecord.RUN_END)).isNull();

        Thread shutdown = new Thread(handle::shutdown, "e2e-shutdown");
        shutdown.start();
        // stopping() of the scheduler must be blocked on the run in progress: the shutdown thread stays alive.
        await("shutdown thread blocked on the run in progress",
                () -> !shutdown.isAlive() || shutdown.getState() == Thread.State.WAITING
                        || shutdown.getState() == Thread.State.TIMED_WAITING);
        assertThat(shutdown.isAlive()).as("shutdown returned while a run was still in progress").isTrue();
        assertThat(find(RecorderModule.ID, RunRecord.SHUTDOWN)).isNull();

        // Let the run end normally; shutdown must then complete.
        RunRecord.slowGate().countDown();
        shutdown.join(WAIT.toMillis());
        assertThat(shutdown.isAlive()).isFalse();

        long slowEnd = find(Jobs.SLOW, RunRecord.RUN_END).nanos();
        long stopping = find(RecorderModule.ID, RunRecord.STOPPING).nanos();
        long recorderShutdown = find(RecorderModule.ID, RunRecord.SHUTDOWN).nanos();
        // The recorder is first(): it stops after the scheduler, so its stopping() moment is later than the
        // scheduler's stopping() return. Every run ended before that, and none started after it.
        assertThat(slowEnd).isLessThanOrEqualTo(stopping);
        List<Event> events = RunRecord.events();
        for (Event event : events) {
            if (RunRecord.RUN_END.equals(event.kind())) {
                assertThat(event.nanos()).as("end of %s", event.subject()).isLessThanOrEqualTo(stopping);
            }
            if (RunRecord.RUN_START.equals(event.kind())) {
                assertThat(event.nanos()).as("start of %s", event.subject()).isLessThanOrEqualTo(stopping);
            }
        }
        // The shutdown() moment is later than the end of every run, and the run ended normally (recorded).
        assertThat(recorderShutdown).isGreaterThanOrEqualTo(slowEnd);
        // After the application has stopped the record holds no further run start or end.
        assertThat(lastRunMoment(RunRecord.events())).isLessThanOrEqualTo(recorderShutdown);
    }

    private static long lastRunMoment(List<Event> events) {
        return events.stream()
                .filter(e -> RunRecord.RUN_START.equals(e.kind()) || RunRecord.RUN_END.equals(e.kind()))
                .mapToLong(Event::nanos).max().orElseThrow();
    }

    private static String idOf(KekropModule module) {
        return module.id();
    }

    private static boolean isFailingJobWarning(TimedLog log) {
        return log.level().equals(Level.WARNING) && log.message().contains(Jobs.FAILING);
    }

    /** The first recorded event of this kind for this subject, or {@code null}. */
    private static Event find(String subject, String kind) {
        return RunRecord.events().stream()
                .filter(e -> e.subject().equals(subject) && e.kind().equals(kind)).findFirst().orElse(null);
    }

    private static void awaitEvent(String subject, String kind) {
        await(kind + " of " + subject, () -> find(subject, kind) != null);
    }

    /** The scrape line of scheduler_runs_total for this job and outcome, or {@code null}. */
    private static String counterLine(String job, String outcome) {
        List<String> matches = new ArrayList<>();
        for (String line : KekropMetrics.scrape().split("\n")) {
            if (line.startsWith("scheduler_runs_total{") && line.contains("job=\"" + job + "\"")
                    && line.contains("outcome=\"" + outcome + "\"")) {
                matches.add(line);
            }
        }
        return matches.isEmpty() ? null : matches.get(0);
    }

    private static double counterValue(String line) {
        return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1).strip());
    }

    /** Polls a recorded fact with a bounded timeout; never a fixed sleep that stands for an absence. */
    private static void await(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Timed out after " + WAIT + " waiting for: " + what);
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for: " + what, e);
            }
        }
    }

    private record TimedLog(Level level, String message, long nanos) {
    }
}

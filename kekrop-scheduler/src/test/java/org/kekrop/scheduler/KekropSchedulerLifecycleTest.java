package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * The scheduler module inside a real {@link KekropLifecycle} next to a recording module that is
 * initialised after it. This one test uses the real clock: its job runs once at start and its next tick is a
 * day away, so no run depends on elapsed time.
 */
@Timeout(60)
@DisplayName("KekropSchedulerModule inside KekropLifecycle")
class KekropSchedulerLifecycleTest {

    private static final List<String> TIMELINE = new CopyOnWriteArrayList<>();
    private static final AtomicInteger ACTIVE_RUNS = new AtomicInteger();
    private static volatile CountDownLatch inRun = new CountDownLatch(1);
    private static volatile CountDownLatch releaseRun = new CountDownLatch(1);

    private ClassLoader savedLoader;

    /** Initialised after the scheduler, so "no run before every init" is observable at its own init. */
    public static final class RecordingModule implements KekropModule {

        public RecordingModule() {
            // ServiceLoader needs a public no-argument constructor.
        }

        @Override
        public @NotNull String id() {
            return "test-recorder";
        }

        @Override
        public @NotNull Set<Class<? extends KekropModule>> after() {
            return Set.of(KekropSchedulerModule.class);
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            TIMELINE.add("recorder.init");
        }

        @Override
        public void started() {
            TIMELINE.add("recorder.started");
        }

        @Override
        public void stopping() {
            TIMELINE.add("recorder.stopping");
        }

        @Override
        public void shutdown() {
            TIMELINE.add("recorder.shutdown active=" + ACTIVE_RUNS.get());
        }
    }

    public static final class LifecycleRegistrar implements KekropJobRegistrar {

        public LifecycleRegistrar() {
            // ServiceLoader needs a public no-argument constructor.
        }

        @Override
        public void register(@NotNull KekropJobBuilder jobs) {
            jobs.job(
                    "org.example.Lifecycle#job",
                    1,
                    0,
                    0,
                    -1,
                    -1,
                    () -> {
                        ACTIVE_RUNS.incrementAndGet();
                        TIMELINE.add("run-start");
                        inRun.countDown();
                        try {
                            releaseRun.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        TIMELINE.add("run-end");
                        ACTIVE_RUNS.decrementAndGet();
                    });
        }
    }

    @BeforeEach
    void reset() {
        TIMELINE.clear();
        ACTIVE_RUNS.set(0);
        inRun = new CountDownLatch(1);
        releaseRun = new CountDownLatch(1);
        savedLoader = Thread.currentThread().getContextClassLoader();
    }

    @AfterEach
    void restore() {
        releaseRun.countDown();
        Thread.currentThread().setContextClassLoader(savedLoader);
    }

    // Pins: SCHEDULER-MODULE-7 SCHEDULER-MODULE-4
    @Test
    @DisplayName(
            "no run before every init is done; none in progress or starting once stopping() returned, before any shutdown()")
    void jobsLiveBetweenEveryInitAndEveryShutdown() throws Exception {
        ClassLoader loader =
                new ServicesClassLoader(
                        Map.of(
                                KekropModule.class,
                                        List.of(KekropSchedulerModule.class, RecordingModule.class),
                                KekropJobRegistrar.class, List.of(LifecycleRegistrar.class)));
        Thread.currentThread().setContextClassLoader(loader);

        KekropLifecycleHandle handle =
                KekropLifecycle.start(loader, KekropModuleRegistry.builder().build());
        assertThat(inRun.await(20, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<Void> shutdown = CompletableFuture.runAsync(handle::shutdown);
        assertThatThrownBy(() -> shutdown.get(300, TimeUnit.MILLISECONDS))
                .isInstanceOf(TimeoutException.class);
        // stopping() of the scheduler is waiting for the run, so no shutdown() has happened yet.
        assertThat(TIMELINE).doesNotContain("recorder.shutdown active=1");
        assertThat(TIMELINE.stream().noneMatch(line -> line.startsWith("recorder.shutdown")))
                .isTrue();

        releaseRun.countDown();
        shutdown.get(20, TimeUnit.SECONDS);

        assertThat(TIMELINE.indexOf("recorder.init"))
                .isNotNegative()
                .isLessThan(TIMELINE.indexOf("run-start"));
        assertThat(TIMELINE.indexOf("run-end"))
                .isNotNegative()
                .isLessThan(TIMELINE.indexOf("recorder.shutdown active=0"));
        assertThat(TIMELINE.stream().filter("run-start"::equals).count()).isEqualTo(1);
        assertThat(ACTIVE_RUNS).hasValue(0);
    }
}

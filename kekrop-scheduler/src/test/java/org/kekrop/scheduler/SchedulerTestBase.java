package org.kekrop.scheduler;

import static org.assertj.core.api.Assertions.fail;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Timeout;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * Shared harness: starts a {@link KekropSchedulerModule} over a {@link FakeClock} with hand-written
 * registrars the test supplies, and cleans up whatever a test left running. No test waits a period of
 * wall-clock time; the polling below only waits for another thread to reach a state a test already forced.
 */
@Timeout(60)
abstract class SchedulerTestBase {

    static final Instant T0 = Instant.parse("2030-01-01T10:00:00Z");

    private final List<KekropSchedulerModule> modules = new ArrayList<>();
    private ClassLoader savedLoader;
    String testName;

    @BeforeEach
    void rememberContext(TestInfo info) {
        testName = info.getTestMethod().orElseThrow().getName();
        savedLoader = Thread.currentThread().getContextClassLoader();
    }

    @AfterEach
    void releaseEverything() {
        FirstTestRegistrar.SCRIPT.remove();
        SecondTestRegistrar.SCRIPT.remove();
        for (KekropSchedulerModule module : modules) {
            module.stopping();
        }
        Thread.currentThread().setContextClassLoader(savedLoader);
    }

    /** A job id unique to this test method, so the shared metrics registry never mixes tests. */
    String jobId(String suffix) {
        return "org.example.Jobs#" + testName + "-" + suffix;
    }

    /** Runs {@code init} only, with {@code script} registering through the first registrar. */
    KekropSchedulerModule init(FakeClock clock, Consumer<KekropJobBuilder> script) {
        return init(clock, script, null);
    }

    KekropSchedulerModule init(
            FakeClock clock, Consumer<KekropJobBuilder> first, Consumer<KekropJobBuilder> second) {
        KekropSchedulerModule module = new KekropSchedulerModule(clock);
        modules.add(module);
        FirstTestRegistrar.SCRIPT.set(first);
        SecondTestRegistrar.SCRIPT.set(second);
        Thread.currentThread()
                .setContextClassLoader(
                        new ServicesClassLoader(
                                Map.of(
                                        KekropJobRegistrar.class,
                                        List.of(
                                                FirstTestRegistrar.class,
                                                SecondTestRegistrar.class))));
        module.init(KekropModuleRegistry.builder().build());
        return module;
    }

    KekropSchedulerModule start(FakeClock clock, Consumer<KekropJobBuilder> script) {
        KekropSchedulerModule module = init(clock, script);
        module.started();
        return module;
    }

    // Intentional poll: the awaited condition is another thread's own progress, with no signal to
    // wait on.
    @SuppressWarnings("BusyWait")
    static void await(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("Timed out waiting for " + what);
            }
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("Interrupted waiting for " + what);
            }
        }
    }
}

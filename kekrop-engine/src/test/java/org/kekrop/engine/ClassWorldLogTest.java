package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The oracle for {@link ClassWorld#log()}, pinned directly at the
 * package-private {@code ClassWorld} level (this test lives in {@code org.kekrop.engine} to reach it —
 * the same reason {@code RunScopedClassWorldTest} does), ahead of and independent from any real
 * {@link KekropEngine} run:
 * <ul>
 *   <li>the single-arg {@code ClassWorld(Path)} constructor (used by every call site that predates the log) logs to
 *       the console default, {@link EngineLog#console()};</li>
 *   <li>the {@code ClassWorld(Path, EngineLog)} constructor — the one {@link KekropEngine} now wires every
 *       run through — returns the EXACT injected instance from {@code log()}: a same-instance assertion,
 *       not merely an equal one, since {@link EngineLog} carries no {@code equals} contract.</li>
 * </ul>
 */
@DisplayName("ClassWorld.log() returns the injected EngineLog, or the console default")
class ClassWorldLogTest {

    // Pins ENGINE-LOGGING-4.
    @Test
    @DisplayName("the single-arg ClassWorld(Path) constructor logs to the console default")
    void singleArgConstructorLogsToConsoleDefault() {
        ClassWorld world = new ClassWorld(Path.of("classes"));

        assertThat(world.log()).isSameAs(EngineLog.console());
    }

    // Pins ENGINE-LOGGING-5.
    @Test
    @DisplayName("ClassWorld(Path, EngineLog) returns the EXACT injected instance from log()")
    void twoArgConstructorReturnsTheExactInjectedInstance() {
        EngineLog injected = new StubEngineLog();
        ClassWorld world = new ClassWorld(Path.of("classes"), injected);

        assertThat(world.log()).isSameAs(injected);
    }

    /**
     * A minimal, real (non-mock) {@link EngineLog}: its ONLY purpose here is to be an instance distinct
     * from {@link EngineLog#console()} so the same-instance assertion above is meaningful — neither
     * {@code info} nor {@code warn} is ever called in this test, so both bodies are intentionally empty.
     */
    private static final class StubEngineLog implements EngineLog {
        @Override
        public void info(@NotNull String message) {
            // unused by this identity-only oracle
        }

        @Override
        public void warn(@NotNull String message) {
            // unused by this identity-only oracle
        }
    }
}

package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins LOGGER-FACADE-8: the SLF4J / Log4j2 delegate resolves each level method once and reuses it,
 * and every level still reaches the backend method of the same name (LOGGER-LEVEL-3).
 * <p>
 * A recording stand-in with the SLF4J method shape is used because neither library is on this module's
 * test classpath.
 */
class ReflectiveLevelDelegateTest {

    /**
     * Stand-in backend logger: one {@code String} method per backend level, recording its calls. The level
     * methods are reached only through {@code ReflectiveLevelDelegate}'s reflection, which is the path under
     * test, so the static "never used" inspection cannot see the calls.
     */
    @SuppressWarnings("unused")
    public static final class FakeBackend {
        final List<String> calls = new ArrayList<>();

        public void error(String msg) {
            calls.add("error:" + msg);
        }

        public void warn(String msg) {
            calls.add("warn:" + msg);
        }

        public void info(String msg) {
            calls.add("info:" + msg);
        }

        public void debug(String msg) {
            calls.add("debug:" + msg);
        }

        public void trace(String msg) {
            calls.add("trace:" + msg);
        }
    }

    @Test
    @DisplayName("repeated calls at one level resolve the level method once")
    void repeatedCallsResolveOnce() {
        FakeBackend backend = new FakeBackend();
        KekropLogger.ReflectiveLevelDelegate delegate =
                new KekropLogger.ReflectiveLevelDelegate(backend);

        for (int i = 0; i < 50; i++) {
            delegate.accept(LogLevel.INFO, "m" + i);
        }

        assertThat(delegate.lookupCount()).isEqualTo(1);
        assertThat(backend.calls).hasSize(50).first().isEqualTo("info:m0");
    }

    @Test
    @DisplayName("every level reaches the backend method of the LOGGER-LEVEL-3 mapping")
    void everyLevelReachesMatchingMethod() {
        FakeBackend backend = new FakeBackend();
        KekropLogger.ReflectiveLevelDelegate delegate =
                new KekropLogger.ReflectiveLevelDelegate(backend);

        for (int round = 0; round < 2; round++) {
            for (LogLevel level : LogLevel.values()) {
                delegate.accept(level, level.name());
            }
        }

        List<String> expected = new ArrayList<>();
        for (int round = 0; round < 2; round++) {
            for (LogLevel level : LogLevel.values()) {
                expected.add(KekropLogger.levelToMethodName(level) + ":" + level.name());
            }
        }
        assertThat(backend.calls).containsExactlyElementsOf(expected);
        assertThat(delegate.lookupCount()).isEqualTo(LogLevel.values().length);
    }

    @Test
    @DisplayName("a backend without the level method never propagates a failure")
    void missingMethodIsSwallowed() {
        KekropLogger.ReflectiveLevelDelegate delegate =
                new KekropLogger.ReflectiveLevelDelegate(new Object());

        assertThatCode(() -> delegate.accept(LogLevel.INFO, "x")).doesNotThrowAnyException();
    }
}

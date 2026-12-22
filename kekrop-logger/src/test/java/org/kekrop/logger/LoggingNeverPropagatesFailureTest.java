package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.util.Arrays;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for the load-bearing invariant of {@link KekropLogger}:
 * <p>
 * <b>A logging call must never propagate a failure to the caller.</b>
 * <p>
 * {@code KekropLogger.createLogDelegate(String)} builds the logging delegate via one of three
 * resolution paths (SLF4J, Log4j2, or the JUL fallback). The SLF4J and Log4j2 lambdas already wrap
 * their body in {@code try { ... } catch (Exception ignored) {}}; the JUL fallback path must uphold
 * the same guarantee even when the underlying {@link java.util.logging.Handler} throws.
 * <p>
 * <b>Path coverage.</b> This module's test classpath contains neither SLF4J nor Log4j2, so
 * {@link KekropLogger#getLogger(Class)} always resolves to the JUL fallback delegate — that is the
 * only path reachable here, and it is exactly the path whose swallowing behavior is under test.
 * The SLF4J and Log4j2 paths cannot be exercised without adding those libraries to the test
 * classpath, which is prohibited (no new production/test dependencies); their swallowing is already
 * expressed structurally by their {@code catch (Exception ignored)} blocks. This test therefore
 * closes the invariant permanently as a Bucket-A guard for the JUL path (AGENTS Part 3 §2).
 * <p>
 * Each test attaches a {@link Handler} whose {@code publish} throws to the JUL {@link Logger} named
 * after {@link SampleService}, drives a log call through {@link KekropLogger}, and asserts that no
 * exception escapes to the caller. All state attached to the shared JUL logger is restored in
 * teardown so tests do not leak into each other.
 * <p>
 * Pins LOGGER-FACADE-6.
 */
class LoggingNeverPropagatesFailureTest {

    /** Marker class whose name is used as the JUL logger name; it carries no behavior. */
    private static final class SampleService {}

    /** Handler whose {@link #publish(LogRecord)} always throws, simulating a broken underlying logger. */
    private static final class ThrowingHandler extends Handler {
        @Override
        public void publish(LogRecord record) {
            throw new RuntimeException("simulated logging backend failure");
        }

        @Override
        public void flush() {
            // No buffering: nothing to flush.
        }

        @Override
        public void close() {
            // No resources to release.
        }
    }

    private Logger julLogger;
    private ThrowingHandler throwingHandler;
    private Level originalLevel;
    private boolean originalUseParentHandlers;

    @BeforeEach
    void attachThrowingHandler() {
        julLogger = Logger.getLogger(SampleService.class.getName());
        originalLevel = julLogger.getLevel();
        originalUseParentHandlers = julLogger.getUseParentHandlers();

        throwingHandler = new ThrowingHandler();
        throwingHandler.setLevel(Level.ALL);

        // ALL so no record is filtered by level; detach from parent handlers to avoid console
        // noise.
        julLogger.setLevel(Level.ALL);
        julLogger.setUseParentHandlers(false);
        julLogger.addHandler(throwingHandler);
    }

    @AfterEach
    void detachThrowingHandler() {
        julLogger.removeHandler(throwingHandler);
        julLogger.setLevel(originalLevel);
        julLogger.setUseParentHandlers(originalUseParentHandlers);
    }

    @Test
    @DisplayName(
            "log(level, msg) never propagates a throwing JUL handler failure to the caller, for every LogLevel")
    void logNeverPropagatesUnderlyingFailureForEveryLevel() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When / Then (asserted for every LogLevel constant so the invariant is closed
        // exhaustively)
        assertSoftly(softly ->
                Arrays.stream(LogLevel.values())
                        .forEach(level ->
                                softly.assertThatCode(
                                                () -> logger.log(level, "message for " + level))
                                        .as(
                                                "log(%s, ...) must swallow the throwing handler's failure",
                                                level)
                                        .doesNotThrowAnyException()));
    }

    @Test
    @DisplayName("info() never propagates a throwing JUL handler failure to the caller")
    void infoNeverPropagatesUnderlyingFailure() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When / Then
        assertThatCode(() -> logger.info("hello info")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("debug() never propagates a throwing JUL handler failure to the caller")
    void debugNeverPropagatesUnderlyingFailure() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When / Then
        assertThatCode(() -> logger.debug("hello debug")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("warn() never propagates a throwing JUL handler failure to the caller")
    void warnNeverPropagatesUnderlyingFailure() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When / Then
        assertThatCode(() -> logger.warn("hello warn")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("error() never propagates a throwing JUL handler failure to the caller")
    void errorNeverPropagatesUnderlyingFailure() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When / Then
        assertThatCode(() -> logger.error("hello error")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "logEntry() never throws when argValues is shorter than argNames (LOGGER-FACADE-6)")
    void logEntryNeverThrowsWhenArgValuesShorterThanArgNames() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When / Then
        assertThatCode(() ->
                        logger.logEntry(
                                LogLevel.INFO,
                                "Owner.foo()",
                                new String[] {"a", "b"},
                                new Object[] {1}))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("logEntry() never throws when an argument's toString() throws (LOGGER-FACADE-6)")
    void logEntryNeverThrowsWhenArgumentToStringThrows() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);
        Object hostile =
                new Object() {
                    @Override
                    public String toString() {
                        throw new IllegalStateException("simulated toString failure");
                    }
                };

        // When / Then
        assertThatCode(() ->
                        logger.logEntry(
                                LogLevel.INFO,
                                "Owner.foo()",
                                new String[] {"a"},
                                new Object[] {hostile}))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("logExit() never throws when the result's toString() throws (LOGGER-FACADE-6)")
    void logExitNeverThrowsWhenResultToStringThrows() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);
        Object hostile =
                new Object() {
                    @Override
                    public String toString() {
                        throw new IllegalStateException("simulated toString failure");
                    }
                };

        // When / Then
        assertThatCode(() -> logger.logExit(LogLevel.INFO, "Owner.foo()", false, 0L, true, hostile))
                .doesNotThrowAnyException();
    }
}

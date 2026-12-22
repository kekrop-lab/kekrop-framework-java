package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Behavioral tests for the java.util.logging (JUL) fallback delegate.
 * <p>
 * In this module's test classpath neither SLF4J nor Log4j2 is present, so
 * {@link KekropLogger#getLogger(Class)} always resolves to the JUL delegate. Each test attaches a
 * capturing {@link Handler} to the JUL {@link Logger} named after {@link SampleService}, drives a
 * log call through {@link KekropLogger}, and asserts the captured {@link LogRecord}'s level and
 * message. State attached to the shared JUL logger is fully restored in teardown so tests do not
 * leak into each other.
 * <p>
 * Pins LOGGER-FACADE-1 (logger named after the class), LOGGER-FACADE-3 (JUL fallback), LOGGER-FACADE-4 (shortcut
 * levels), LOGGER-FACADE-5 (message passed unchanged) and, with {@code MapToJulLevelTest}, LOGGER-LEVEL-2.
 */
class JulFallbackBehaviorTest {

    /** Marker class whose name is used as the JUL logger name; it carries no behavior. */
    private static final class SampleService {}

    private static final class BundledService {}

    private static final class InheritingService {}

    private static final String BUNDLE_NAME = "org.kekrop.logger.jul-fallback-messages";

    /** Handler that records every {@link LogRecord} it publishes for later assertion. */
    private static final class CapturingHandler extends Handler {
        private final List<LogRecord> records = new ArrayList<>();
        private final List<String> sourceClassNames = new ArrayList<>();
        private final List<String> lines = new ArrayList<>();

        @Override
        public void publish(LogRecord record) {
            records.add(record);
            // Like ConsoleHandler, read the source class and format inside the logging call: a
            // record
            // without an explicit source class infers its caller from the live stack, which is gone
            // once the call has returned. The source class is read before the format so that the
            // formatter's own read of the source method cannot decide what is asserted about it.
            sourceClassNames.add(record.getSourceClassName());
            lines.add(new SimpleFormatter().format(record));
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
    private CapturingHandler capturingHandler;
    private Level originalLevel;
    private boolean originalUseParentHandlers;

    @BeforeEach
    void attachCapturingHandler() {
        julLogger = Logger.getLogger(SampleService.class.getName());
        originalLevel = julLogger.getLevel();
        originalUseParentHandlers = julLogger.getUseParentHandlers();

        capturingHandler = new CapturingHandler();
        capturingHandler.setLevel(Level.ALL);

        // ALL so no record is filtered by level; detach from parent handlers to avoid console
        // noise.
        julLogger.setLevel(Level.ALL);
        julLogger.setUseParentHandlers(false);
        julLogger.addHandler(capturingHandler);
    }

    @AfterEach
    void detachCapturingHandler() {
        julLogger.removeHandler(capturingHandler);
        julLogger.setLevel(originalLevel);
        julLogger.setUseParentHandlers(originalUseParentHandlers);
    }

    @Test
    @DisplayName(
            "log(level, msg) emits one JUL record with the mapped level and the given message, for every LogLevel")
    void logEmitsRecordWithMappedLevelAndMessageForEveryLevel() {
        // Given (the expected JUL level for each LogLevel)
        Map<LogLevel, Level> expectedJulLevelByLevel = new LinkedHashMap<>();
        expectedJulLevelByLevel.put(LogLevel.SEVERE, Level.SEVERE);
        expectedJulLevelByLevel.put(LogLevel.WARNING, Level.WARNING);
        expectedJulLevelByLevel.put(LogLevel.INFO, Level.INFO);
        expectedJulLevelByLevel.put(LogLevel.CONFIG, Level.CONFIG);
        expectedJulLevelByLevel.put(LogLevel.FINE, Level.FINE);
        expectedJulLevelByLevel.put(LogLevel.FINER, Level.FINER);
        expectedJulLevelByLevel.put(LogLevel.FINEST, Level.FINEST);

        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // Then (the spread covers every LogLevel constant)
        assertThat(expectedJulLevelByLevel.keySet()).containsExactlyInAnyOrder(LogLevel.values());

        // When / Then (each level is driven through the facade and its captured record verified)
        assertSoftly(softly ->
                expectedJulLevelByLevel.forEach((level, expectedJulLevel) -> {
                    capturingHandler.records.clear();
                    String message = "message for " + level;

                    logger.log(level, message);

                    softly.assertThat(capturingHandler.records)
                            .as("records emitted for %s", level)
                            .hasSize(1);
                    LogRecord record = capturingHandler.records.getFirst();
                    softly.assertThat(record.getLevel())
                            .as("JUL level for %s", level)
                            .isEqualTo(expectedJulLevel);
                    softly.assertThat(record.getMessage())
                            .as("message for %s", level)
                            .isEqualTo(message);
                }));
    }

    @Test
    @DisplayName(
            "getLogger returns a new instance per call (no cache) of a final class with a private constructor")
    void getLoggerReturnsNewInstanceOfFinalClassWithPrivateConstructor() {
        // Given / When
        KekropLogger first = KekropLogger.getLogger(SampleService.class);
        KekropLogger second = KekropLogger.getLogger(SampleService.class);

        // Then
        assertThat(first).isNotSameAs(second);
        assertThat(Modifier.isFinal(KekropLogger.class.getModifiers())).isTrue();
        assertThat(KekropLogger.class.getDeclaredConstructors())
                .allSatisfy(constructor ->
                        assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue());
    }

    @Test
    @DisplayName("info() emits a JUL record at Level.INFO")
    void infoEmitsRecordAtInfoLevel() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.info("hello info");

        // Then
        assertThat(capturingHandler.records).hasSize(1);
        LogRecord record = capturingHandler.records.getFirst();
        assertThat(record.getLevel()).isEqualTo(Level.INFO);
        assertThat(record.getMessage()).isEqualTo("hello info");
    }

    @Test
    @DisplayName("debug() emits a JUL record at Level.FINE")
    void debugEmitsRecordAtFineLevel() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.debug("hello debug");

        // Then
        assertThat(capturingHandler.records).hasSize(1);
        LogRecord record = capturingHandler.records.getFirst();
        assertThat(record.getLevel()).isEqualTo(Level.FINE);
        assertThat(record.getMessage()).isEqualTo("hello debug");
    }

    @Test
    @DisplayName("warn() emits a JUL record at Level.WARNING")
    void warnEmitsRecordAtWarningLevel() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.warn("hello warn");

        // Then
        assertThat(capturingHandler.records).hasSize(1);
        LogRecord record = capturingHandler.records.getFirst();
        assertThat(record.getLevel()).isEqualTo(Level.WARNING);
        assertThat(record.getMessage()).isEqualTo("hello warn");
    }

    @Test
    @DisplayName("error() emits a JUL record at Level.SEVERE")
    void errorEmitsRecordAtSevereLevel() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.error("hello error");

        // Then
        assertThat(capturingHandler.records).hasSize(1);
        LogRecord record = capturingHandler.records.getFirst();
        assertThat(record.getLevel()).isEqualTo(Level.SEVERE);
        assertThat(record.getMessage()).isEqualTo("hello error");
    }

    @Test
    @DisplayName(
            "log() sets the logger name as the record's source class, with no caller inference")
    void logSetsLoggerNameAsRecordSourceClass() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.info("hello source");

        // Then
        assertThat(capturingHandler.sourceClassNames)
                .containsExactly(SampleService.class.getName());
    }

    @Test
    @DisplayName(
            "the SimpleFormatter line names the logging class and holds neither KekropLogger nor a lambda")
    void simpleFormatterLineNamesLoggingClassWithoutFacadeOrLambda() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.info("hello line");

        // Then
        assertThat(capturingHandler.lines).hasSize(1);
        assertThat(capturingHandler.lines.getFirst())
                .contains(SampleService.class.getName())
                .contains("hello line")
                .doesNotContain("KekropLogger")
                .doesNotContain("lambda");
    }

    @Test
    @DisplayName("log() sets the logger name on the record")
    void logSetsLoggerNameOnRecord() {
        // Given
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.info("hello name");

        // Then
        assertThat(capturingHandler.records).hasSize(1);
        assertThat(capturingHandler.records.getFirst().getLoggerName())
                .isEqualTo(SampleService.class.getName());
    }

    @Test
    @DisplayName("a level the JUL logger has disabled publishes no record")
    void disabledLevelPublishesNothing() {
        // Given
        julLogger.setLevel(Level.WARNING);
        KekropLogger logger = KekropLogger.getLogger(SampleService.class);

        // When
        logger.info("hello disabled");

        // Then
        assertThat(capturingHandler.records).isEmpty();
    }

    @Test
    @DisplayName("the record carries the resource bundle set on the logger itself")
    void recordCarriesLoggersOwnResourceBundle() {
        // Given
        Logger bundled = Logger.getLogger(BundledService.class.getName(), BUNDLE_NAME);
        CapturingHandler handler = attach(bundled);
        try {
            // When
            KekropLogger.getLogger(BundledService.class).info("greeting");

            // Then
            assertThat(handler.records).hasSize(1);
            LogRecord record = handler.records.getFirst();
            assertThat(record.getResourceBundleName()).isEqualTo(BUNDLE_NAME);
            assertThat(record.getResourceBundle()).isSameAs(bundled.getResourceBundle());
            assertThat(handler.lines.getFirst()).contains("hello from bundle");
        } finally {
            bundled.removeHandler(handler);
        }
    }

    @Test
    @DisplayName("the record carries the resource bundle inherited from a parent logger")
    void recordCarriesParentInheritedResourceBundle() {
        // Given
        Logger parent = Logger.getLogger(BundledService.class.getName() + ".parent", BUNDLE_NAME);
        Logger child = Logger.getLogger(InheritingService.class.getName());
        Logger originalParent = child.getParent();
        child.setParent(parent);
        CapturingHandler handler = attach(child);
        try {
            // When
            KekropLogger.getLogger(InheritingService.class).info("greeting");

            // Then
            assertThat(child.getResourceBundle()).isNull();
            assertThat(handler.records).hasSize(1);
            LogRecord record = handler.records.getFirst();
            assertThat(record.getResourceBundleName()).isEqualTo(BUNDLE_NAME);
            assertThat(record.getResourceBundle()).isSameAs(parent.getResourceBundle());
            assertThat(handler.lines.getFirst()).contains("hello from bundle");
        } finally {
            child.removeHandler(handler);
            child.setParent(originalParent);
        }
    }

    /** Attaches a capturing handler to {@code target}, cut off from the console handlers. */
    private static CapturingHandler attach(Logger target) {
        CapturingHandler handler = new CapturingHandler();
        handler.setLevel(Level.ALL);
        target.setLevel(Level.ALL);
        target.setUseParentHandlers(false);
        target.addHandler(handler);
        return handler;
    }
}

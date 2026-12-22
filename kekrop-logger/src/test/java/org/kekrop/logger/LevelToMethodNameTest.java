package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Table tests for {@link KekropLogger#levelToMethodName(LogLevel)} — the mapping from a
 * {@link LogLevel} to the SLF4J / Log4j2 level method name. The method is package-private on
 * purpose, so no logging library is required on the classpath to verify the mapping directly.
 * <p>
 * The table is expressed as an ordered {@code LogLevel -> expected method name} map and every row
 * is checked in one pass with soft assertions, so a mismatch on one level does not mask the others.
 */
// Pins LOGGER-LEVEL-3.
class LevelToMethodNameTest {

    @Test
    @DisplayName("levelToMethodName maps every LogLevel to the expected SLF4J/Log4j2 method name")
    void mapsEachLevelToItsMethodName() {
        // Given
        Map<LogLevel, String> expectedByLevel = new LinkedHashMap<>();
        expectedByLevel.put(LogLevel.SEVERE, "error");
        expectedByLevel.put(LogLevel.WARNING, "warn");
        expectedByLevel.put(LogLevel.INFO, "info");
        expectedByLevel.put(LogLevel.CONFIG, "info");
        expectedByLevel.put(LogLevel.FINE, "debug");
        expectedByLevel.put(LogLevel.FINER, "trace");
        expectedByLevel.put(LogLevel.FINEST, "trace");

        // Then (every LogLevel constant is covered by the table)
        assertThat(expectedByLevel.keySet()).containsExactlyInAnyOrder(LogLevel.values());

        // When / Then (each row verified in a single pass)
        assertSoftly(softly ->
                expectedByLevel.forEach((level, expectedMethodName) ->
                        softly.assertThat(KekropLogger.levelToMethodName(level))
                                .as("levelToMethodName(%s)", level)
                                .isEqualTo(expectedMethodName)));
    }
}

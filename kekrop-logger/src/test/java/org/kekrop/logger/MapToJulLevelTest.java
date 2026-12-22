package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Table tests for {@link KekropLogger#mapToJulLevel(LogLevel)} — the mapping from a
 * {@link LogLevel} to the corresponding {@link java.util.logging.Level}. The method is
 * package-private on purpose, so the mapping is verified directly with real {@code Level}
 * instances (no mocking of the JDK type).
 * <p>
 * The table is expressed as an ordered {@code LogLevel -> expected Level} map and every row is
 * checked in one pass with soft assertions, so a mismatch on one level does not mask the others.
 * <p>
 * Pins LOGGER-LEVEL-2.
 */
class MapToJulLevelTest {

    @Test
    @DisplayName("mapToJulLevel maps every LogLevel to the matching java.util.logging.Level")
    void mapsEachLevelToItsJulLevel() {
        // Given
        Map<LogLevel, Level> expectedByLevel = new LinkedHashMap<>();
        expectedByLevel.put(LogLevel.SEVERE, Level.SEVERE);
        expectedByLevel.put(LogLevel.WARNING, Level.WARNING);
        expectedByLevel.put(LogLevel.INFO, Level.INFO);
        expectedByLevel.put(LogLevel.CONFIG, Level.CONFIG);
        expectedByLevel.put(LogLevel.FINE, Level.FINE);
        expectedByLevel.put(LogLevel.FINER, Level.FINER);
        expectedByLevel.put(LogLevel.FINEST, Level.FINEST);

        // Then (every LogLevel constant is covered by the table)
        assertThat(expectedByLevel.keySet()).containsExactlyInAnyOrder(LogLevel.values());

        // When / Then (each row verified in a single pass)
        assertSoftly(softly ->
                expectedByLevel.forEach((level, expectedJulLevel) ->
                        softly.assertThat(KekropLogger.mapToJulLevel(level))
                                .as("mapToJulLevel(%s)", level)
                                .isEqualTo(expectedJulLevel)));
    }
}

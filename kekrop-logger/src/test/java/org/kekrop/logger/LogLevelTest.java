package org.kekrop.logger;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins LOGGER-LEVEL-1. */
class LogLevelTest {

    @Test
    @DisplayName(
            "LogLevel declares the seven levels from most verbose to most severe, in that order")
    void declaresSevenLevelsInVerbosityOrder() {
        LogLevel[] levels = LogLevel.values();

        assertThat(levels)
                .containsExactly(
                        LogLevel.FINEST,
                        LogLevel.FINER,
                        LogLevel.FINE,
                        LogLevel.CONFIG,
                        LogLevel.INFO,
                        LogLevel.WARNING,
                        LogLevel.SEVERE);
    }
}

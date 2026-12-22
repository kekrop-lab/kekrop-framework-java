package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Happy-path oracle for the default {@link EngineLog#console()} implementation: {@code info} must
 * land on {@code stdout} and {@code warn} on {@code stderr}, with the two streams kept separate.
 * <p>
 * The global {@code System.out}/{@code System.err} are swapped for capturing buffers and restored in
 * a {@code finally}, so the test observes real routing without mocking (a sink this trivial is better
 * verified against the real streams than a mock).
 */
class ConsoleEngineLogTest {

    // Pins ENGINE-LOGGING-2.
    @Test
    void routesInfoToStdoutAndWarnToStderr() {
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
            System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));

            EngineLog log = EngineLog.console();
            log.info("info-line");
            log.warn("warn-line");
        } finally {
            System.setOut(originalOut);
            System.setErr(originalErr);
        }

        assertThat(out.toString(StandardCharsets.UTF_8))
                .contains("info-line")
                .doesNotContain("warn-line");
        assertThat(err.toString(StandardCharsets.UTF_8))
                .contains("warn-line")
                .doesNotContain("info-line");
    }

    // Pins ENGINE-LOGGING-2.
    @Test
    void consoleReturnsTheSharedInstance() {
        assertThat(EngineLog.console()).isSameAs(EngineLog.console());
    }
}

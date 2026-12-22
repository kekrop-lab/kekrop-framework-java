package org.kekrop.lifecycle;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A real (non-mock) capture of what this module logs through {@code KekropLogger}.
 * <p>
 * This module's test classpath holds neither SLF4J nor Log4j2, so {@code KekropLogger} resolves to
 * {@code java.util.logging}; the capture is a {@link Handler} on the JUL logger of the module's package,
 * which every class-named logger of the module propagates to. Lines at {@code INFO} land in
 * {@link #infos}, lines at {@code WARNING} in {@link #warns}.
 * <p>
 * Only the newest capture is attached: constructing one detaches the previous one, so a test that
 * builds several captures one after another gets each scenario's lines in its own capture and no handler
 * accumulates across tests.
 */
final class CapturingLog {

    private static final Logger MODULE_LOGGER = Logger.getLogger("org.kekrop.lifecycle");

    @Nullable private static CapturingLog active;

    @NotNull final List<String> infos = new ArrayList<>();
    @NotNull final List<String> warns = new ArrayList<>();

    @NotNull private final Handler handler;

    /** Captures into {@link #infos} and {@link #warns} only. */
    CapturingLog() {
        this(null);
    }

    /**
     * Captures like the no-argument form and also appends every line to {@code timeline}, prefixed
     * {@code "log:"} for an info line and {@code "warn:"} for a warning, so log lines and other recorded
     * events share one ordered timeline.
     */
    CapturingLog(@Nullable List<String> timeline) {
        handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        String message = record.getMessage();
                        if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                            warns.add(message);
                            if (timeline != null) {
                                timeline.add("warn:" + message);
                            }
                        } else if (record.getLevel().intValue() >= Level.INFO.intValue()) {
                            infos.add(message);
                            if (timeline != null) {
                                timeline.add("log:" + message);
                            }
                        }
                    }

                    @Override
                    public void flush() {
                        // Nothing buffered.
                    }

                    @Override
                    public void close() {
                        // Nothing to release.
                    }
                };
        attach();
    }

    private void attach() {
        synchronized (CapturingLog.class) {
            if (active != null) {
                MODULE_LOGGER.removeHandler(active.handler);
            }
            MODULE_LOGGER.setUseParentHandlers(false);
            MODULE_LOGGER.addHandler(handler);
            active = this;
        }
    }
}

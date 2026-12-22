package org.kekrop.scheduler;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * A real capture of what the module logs through {@code KekropLogger}. The test classpath has no SLF4J or
 * Log4j2, so the facade falls back to {@code java.util.logging}; this is a handler on the JUL logger of the
 * module's package. Lines are kept as {@code "<LEVEL> <message>"}.
 */
final class CapturingLog implements AutoCloseable {

    private static final Logger MODULE_LOGGER = Logger.getLogger("org.kekrop.scheduler");

    @NotNull final List<String> lines = new CopyOnWriteArrayList<>();

    private final Handler handler =
            new Handler() {
                @Override
                public void publish(LogRecord record) {
                    lines.add(record.getLevel() + " " + record.getMessage());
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

    private final boolean parentHandlers;

    CapturingLog() {
        parentHandlers = MODULE_LOGGER.getUseParentHandlers();
        MODULE_LOGGER.setUseParentHandlers(false);
        MODULE_LOGGER.setLevel(Level.ALL);
        MODULE_LOGGER.addHandler(handler);
    }

    @Override
    public void close() {
        MODULE_LOGGER.removeHandler(handler);
        MODULE_LOGGER.setUseParentHandlers(parentHandlers);
    }
}

package org.kekrop.it.loader.app;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A recording logging backend: it captures every line the framework logs through {@code KekropLogger}
 * rather than printing it, so this sandbox's own {@code *IT} suite can assert directly on what {@link
 * org.kekrop.lifecycle.KekropLifecycle} logs ("assert the log names both modules and their derived
 * order") instead of trusting that a console line was printed somewhere.
 * <p>
 * This sandbox's classpath holds neither SLF4J nor Log4j2, so {@code KekropLogger} resolves to {@code
 * java.util.logging}; the recorder is a {@link Handler} on the {@code org.kekrop} logger, which every
 * class-named framework logger propagates to. Lines at {@code INFO} are recorded as info lines, lines at
 * {@code WARNING} or above as warn lines. Only the newest recorder is attached: constructing one detaches
 * the previous one, so a test gets exactly the lines logged after it built its recorder. The lines of the
 * shutdown (logged by {@link org.kekrop.lifecycle.KekropLifecycleHandle#shutdown}) are captured by the
 * same recorder.
 */
final class RecordingLog {

    private static final Logger FRAMEWORK_LOGGER = Logger.getLogger("org.kekrop");

    private static @Nullable RecordingLog active;

    private final @NotNull List<String> infoLines = new CopyOnWriteArrayList<>();
    private final @NotNull List<String> warnLines = new CopyOnWriteArrayList<>();

    private final @NotNull Handler handler = new Handler() {
        @Override
        public void publish(LogRecord record) {
            int level = record.getLevel().intValue();
            if (level >= Level.WARNING.intValue()) {
                warnLines.add(record.getMessage());
            } else if (level >= Level.INFO.intValue()) {
                infoLines.add(record.getMessage());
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

    RecordingLog() {
        synchronized (RecordingLog.class) {
            if (active != null) {
                FRAMEWORK_LOGGER.removeHandler(active.handler);
            }
            FRAMEWORK_LOGGER.addHandler(handler);
            active = this;
        }
    }

    @NotNull
    List<String> infoLines() {
        return Collections.unmodifiableList(infoLines);
    }

    @NotNull
    List<String> warnLines() {
        return Collections.unmodifiableList(warnLines);
    }
}

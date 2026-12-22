package org.kekrop.web.core.server;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A real (non-mock) capture of what this module logs through {@code KekropLogger}.
 * <p>
 * Jetty brings {@code slf4j-api} onto the classpath, so {@code KekropLogger} resolves to SLF4J; the test
 * classpath adds {@code slf4j-jdk14}, which hands every SLF4J line to {@code java.util.logging}. The
 * capture is a {@link Handler} on the JUL logger of the module's package, which every class-named logger
 * of the module propagates to. Lines at {@code INFO} land in {@link #infos}, lines at {@code WARNING} in
 * {@link #warnings}; both lists are thread-safe because the server thread appends to them.
 * <p>
 * Only the newest capture is attached: constructing one detaches the previous one, so a test (or a test
 * instance) that builds a capture gets exactly the lines logged after it, and no handler accumulates
 * across tests.
 */
final class CapturingLog {

    private static final Logger MODULE_LOGGER = Logger.getLogger("org.kekrop.web.core");

    @Nullable private static CapturingLog active;

    @NotNull final List<String> infos = new CopyOnWriteArrayList<>();
    @NotNull final List<String> warnings = new CopyOnWriteArrayList<>();

    @NotNull
    private final Handler handler =
            new Handler() {
                @Override
                public void publish(LogRecord record) {
                    int level = record.getLevel().intValue();
                    if (level >= Level.WARNING.intValue()) {
                        warnings.add(record.getMessage());
                    } else if (level >= Level.INFO.intValue()) {
                        infos.add(record.getMessage());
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

    CapturingLog() {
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

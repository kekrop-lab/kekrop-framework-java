package org.kekrop.mail;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.mail.config.KekropMailSettings;

/**
 * The process-wide "the mail module is started" state (MAIL-MODULE-2): the settings of the module whose
 * {@code init} succeeded, or nothing. {@link KekropMail#enqueue} and the message builder read it, the
 * lifecycle module writes it. A static holder because both entry points are static API of the
 * application, not objects handed out by the lifecycle.
 *
 * <p>The field is {@code volatile}: {@code ready()} and the application's own threads read it while the
 * lifecycle thread writes it.
 */
final class KekropMailState {

    private static volatile @Nullable KekropMailSettings settings;

    private KekropMailState() {}

    /** Marks the module started with {@code started}. */
    static void start(@NotNull KekropMailSettings started) {
        settings = started;
    }

    /** Marks the module not started. */
    static void stop() {
        settings = null;
    }

    /** Whether the module is started. */
    static boolean isStarted() {
        return settings != null;
    }

    /**
     * The settings of the started module.
     *
     * @return the settings, never {@code null}
     * @throws IllegalStateException if the module is not started (MAIL-ENQUEUE-3)
     */
    static @NotNull KekropMailSettings requireStarted() {
        KekropMailSettings current = settings;
        if (current == null) {
            throw new IllegalStateException(
                    "The mail module is not started: its lifecycle module has not "
                            + "completed init, or has been shut down. Start the application's modules first.");
        }
        return current;
    }
}

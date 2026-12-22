package org.kekrop.engine;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The default {@link EngineLog}: {@code info} to {@code stdout}, {@code warn} to {@code stderr}.
 * <p>
 * Stateless and shared as a single {@link #INSTANCE}. Package-private — callers obtain it through
 * {@link EngineLog#console()}, so it stays off the public surface and can be swapped (e.g. for the
 * future Maven log bridge) without a contract change.
 */
final class ConsoleEngineLog implements EngineLog {

    static final ConsoleEngineLog INSTANCE = new ConsoleEngineLog();

    private ConsoleEngineLog() {}

    @Override
    public void info(@NotNull String message) {
        System.out.println(Objects.requireNonNull(message, "message"));
    }

    @Override
    public void warn(@NotNull String message) {
        System.err.println(Objects.requireNonNull(message, "message"));
    }
}

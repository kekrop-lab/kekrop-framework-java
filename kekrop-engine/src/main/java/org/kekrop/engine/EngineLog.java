package org.kekrop.engine;

import org.jetbrains.annotations.NotNull;

/**
 * The framework's own build-time operational log: a minimal {@code info}/{@code warn} sink.
 * <p>
 * It deliberately starts tiny. Its first caller needs exactly one thing from it — a home for the
 * "dropped {@code after()} target" warning {@link HandlerChain} emits when an ordering constraint
 * names an annotation no loaded handler owns. Routing that through a log (rather than {@code stderr}
 * directly or an exception) keeps a partial feature set working while still surfacing the dropped
 * constraint.
 * <p>
 * The engine routes its per-handler elapsed-timing lines and the changed-class run summary
 * through {@link #info(String)} — no new method was added; the existing sink carries them. A typed or
 * structured channel and the Maven log route ({@code MavenLogBridge}) stay intentionally absent until a
 * structured consumer exists (such as the Maven plugin). The same interface grows; it is not rewritten.
 * There is no SLF4J or other external dependency by design — the framework's build-time log must not
 * drag a logging facade into the engine.
 */
public interface EngineLog {

    /**
     * Records an informational message about the engine's progress.
     *
     * @param message the message to record, never {@code null}
     */
    void info(@NotNull String message);

    /**
     * Records a warning: something the build should know about but that does not abort it (e.g. an
     * {@code after()} ordering target owned by no loaded handler).
     *
     * @param message the message to record, never {@code null}
     */
    void warn(@NotNull String message);

    /**
     * Returns the default console log: {@code info} to {@code stdout}, {@code warn} to {@code stderr}.
     *
     * @return the shared console-backed log, never {@code null}
     */
    @NotNull
    static EngineLog console() {
        return ConsoleEngineLog.INSTANCE;
    }
}

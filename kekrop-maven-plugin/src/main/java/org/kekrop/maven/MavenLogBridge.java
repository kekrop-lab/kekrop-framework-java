package org.kekrop.maven;

import java.util.Objects;
import org.apache.maven.plugin.logging.Log;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.EngineLog;

/**
 * Routes the engine's build-time {@link EngineLog} through the Maven build log.
 * <p>
 * The engine is Maven-agnostic — it logs through the {@link EngineLog} sink and knows nothing about
 * Maven. This bridge is the plugin-side adapter: {@link KekropMojo} injects it into the engine so the
 * engine's {@code info}/{@code warn} lines surface as normal Maven build output (respecting the build's
 * verbosity), rather than the engine's default console fallback. It is a thin, behavior-free forwarder;
 * it adds no formatting of its own.
 */
public final class MavenLogBridge implements EngineLog {

    @NotNull private final Log mavenLog;

    /**
     * Creates a bridge forwarding to the given Maven log.
     *
     * @param mavenLog the Mojo's Maven log (from {@code AbstractMojo#getLog()}), never {@code null}
     * @throws NullPointerException if {@code mavenLog} is {@code null} (fail-fast: a missing log is a
     *                              wiring error, not a recoverable runtime condition)
     */
    public MavenLogBridge(@NotNull Log mavenLog) {
        this.mavenLog = Objects.requireNonNull(mavenLog, "mavenLog");
    }

    @Override
    public void info(@NotNull String message) {
        mavenLog.info(message);
    }

    @Override
    public void warn(@NotNull String message) {
        mavenLog.warn(message);
    }
}

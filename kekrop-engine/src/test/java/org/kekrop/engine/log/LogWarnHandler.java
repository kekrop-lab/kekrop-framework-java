package org.kekrop.engine.log;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * A read-only handler for the engine-run wiring oracle: it owns
 * {@link LogWarnFeature} and, when invoked, calls {@code ctx.log().warn(WARN_MESSAGE)} and nothing else
 * — never {@code editClass()} — so the matched class stays unchanged. The point is exclusively the
 * {@link Context#log()} seam: whichever {@link org.kekrop.engine.EngineLog} the running {@link
 * org.kekrop.engine.KekropEngine} was constructed with must be the SAME instance this handler observes
 * through {@code ctx.log()} — the seam the build-time WARN ({@code TableHandler}, kekrop-database-
 * handler) rides. Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class LogWarnHandler implements Handler {

    /** The exact line this handler logs; the oracle asserts it lands in the injected log's warns. */
    public static final String WARN_MESSAGE = "LogWarnHandler observed ctx.log()";

    public LogWarnHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return LogWarnFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        ctx.log().warn(WARN_MESSAGE);
    }
}

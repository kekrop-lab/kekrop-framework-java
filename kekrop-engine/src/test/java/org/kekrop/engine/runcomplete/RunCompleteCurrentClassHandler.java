package org.kekrop.engine.runcomplete;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * The "no current class during {@code runComplete}" oracle: calls {@link Context#currentClass()}
 * from inside {@link #runComplete(Context)}, where — unlike an ordinary {@link #handle(Context)} dispatch —
 * there is no "current" class at all (the single per-class pass has already finished). The production
 * {@code Context} implementation ({@code ClassWorld}) fails fast there instead of silently returning a class
 * left over from the pass; this handler exists to prove that failure actually propagates out of
 * {@code KekropEngine#run(EngineInput)}.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RunCompleteCurrentClassHandler implements Handler {

    public RunCompleteCurrentClassHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Never reached — this scenario's classesDir carries no class at all.
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        ctx.currentClass();
    }
}

package org.kekrop.engine.runstate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * Handler B: asks {@code ctx.runState} for the shared {@link RunStateHolder} from
 * {@code handle} and from {@code runComplete} and records the identity it saw.
 */
public final class RunStateHandlerB implements Handler {

    public RunStateHandlerB() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RunStateFeatureB.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        RunStateRecorder.record("handleB", ctx.runState(RunStateHolder.class, RunStateHolder::new));
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        RunStateRecorder.record(
                "completeB", ctx.runState(RunStateHolder.class, RunStateHolder::new));
    }
}

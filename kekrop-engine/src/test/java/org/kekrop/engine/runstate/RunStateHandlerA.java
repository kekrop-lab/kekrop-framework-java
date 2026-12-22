package org.kekrop.engine.runstate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * Handler A: asks {@code ctx.runState} for the shared {@link RunStateHolder} from
 * {@code handle} and from {@code runComplete} and records the identity it saw.
 */
public final class RunStateHandlerA implements Handler {

    public RunStateHandlerA() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RunStateFeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        RunStateRecorder.record("handleA", ctx.runState(RunStateHolder.class, RunStateHolder::new));
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        RunStateRecorder.record(
                "completeA", ctx.runState(RunStateHolder.class, RunStateHolder::new));
    }
}

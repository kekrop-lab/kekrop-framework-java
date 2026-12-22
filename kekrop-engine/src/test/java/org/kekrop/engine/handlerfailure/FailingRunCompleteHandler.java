package org.kekrop.engine.handlerfailure;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * Registers a resource, a build artifact and a new class from {@link #handle(Context)}, then throws a
 * {@link RuntimeException} from {@link #runComplete(Context)}. Public with a public no-arg constructor so
 * {@code ServiceLoader} can instantiate it.
 */
public final class FailingRunCompleteHandler implements Handler {

    @NotNull public static final String MESSAGE = "runComplete failure of the fixture handler";

    public FailingRunCompleteHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        HandlerFailureWrites.register(ctx);
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        throw new IllegalStateException(MESSAGE);
    }
}

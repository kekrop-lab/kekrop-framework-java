package org.kekrop.engine.e4;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * A request-and-decline handler for the end-to-end oracle: it owns {@link ReadOnlyFeature} and,
 * on the handled class, <b>requests a builder</b> through {@code editClass()} but never calls a mutator on
 * it. The engine must therefore leave the class file untouched. Public with a public no-arg constructor so
 * {@code ServiceLoader} can instantiate it.
 */
public final class RequestWithoutMutatingHandler implements Handler {

    public RequestWithoutMutatingHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return ReadOnlyFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Request the builder, look at it, and walk away without a mutator call.
        ctx.editClass();
    }
}

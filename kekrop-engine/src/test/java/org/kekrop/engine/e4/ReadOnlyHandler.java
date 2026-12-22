package org.kekrop.engine.e4;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;

/**
 * A read-only handler for the run-scoped oracle: it owns {@link ReadOnlyFeature} and, when invoked,
 * <b>only reads</b> the class model via {@code currentClass()} — it never calls {@code editClass()}.
 * <p>
 * The point is the change-tracking invariant under a run-scoped {@code ClassWorld}: a class this handler
 * matches is <i>selected</i> (the handler runs against it) yet <b>not changed</b>, so the engine must
 * leave its file byte-for-byte identical even when OTHER classes in the same run were changed and written
 * back. It touches {@code currentClass()} so the read path is genuinely exercised, then returns. Public
 * with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ReadOnlyHandler implements Handler {

    public ReadOnlyHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return ReadOnlyFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Read only: touch the model but never request a builder, so this class stays unchanged.
        ctx.currentClass();
    }
}

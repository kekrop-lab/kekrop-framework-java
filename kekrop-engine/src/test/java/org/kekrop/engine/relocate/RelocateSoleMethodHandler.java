package org.kekrop.engine.relocate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Asks to relocate the only declared method of the handled class.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RelocateSoleMethodHandler implements Handler {

    public RelocateSoleMethodHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RelocateFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainMethod method =
                ((KekropPlainClass) ctx.currentClass()).getDeclaredMethods().iterator().next();
        ctx.relocateBodyToHelper(method, method.getName() + "$original");
    }
}

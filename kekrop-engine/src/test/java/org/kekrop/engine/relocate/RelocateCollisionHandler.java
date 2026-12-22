package org.kekrop.engine.relocate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The collision-guard handler: it asks to relocate {@code m}'s opaque body into the
 * helper name {@code m$original}, which {@link RelocateCollisionTarget} already declares with the same
 * {@code ()I} descriptor. The new {@link Context#relocateBodyToHelper(KekropPlainMethod, String)}
 * operation MUST fail fast with a clear diagnostic naming the colliding helper key — never silently
 * overwrite or shadow the pre-existing method.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RelocateCollisionHandler implements Handler {

    /** The method whose body the handler tries (and fails) to relocate. */
    public static final String METHOD_NAME = "m";

    /** The already-taken helper name that must trigger the collision guard. */
    public static final String HELPER_NAME = "m$original";

    public RelocateCollisionHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RelocateFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainMethod original = findMethod(ctx.currentClass(), METHOD_NAME);
        // m$original already exists on the class with the same descriptor: the op must fail fast
        // here.
        ctx.relocateBodyToHelper(original, HELPER_NAME);
    }

    @NotNull
    private static KekropPlainMethod findMethod(
            @NotNull KekropClass<?> clazz, @NotNull String name) {
        for (KekropPlainMethod method : ((KekropPlainClass) clazz).getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new IllegalStateException(
                "test fixture invariant: no method '" + name + "' on " + clazz.getQName());
    }
}

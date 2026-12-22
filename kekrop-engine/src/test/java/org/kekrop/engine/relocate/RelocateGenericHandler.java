package org.kekrop.engine.relocate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The non-generic-only v1 caveat handler: it tries to relocate the generic
 * {@code identity} method of {@link RelocateGenericTarget}, whose parameter/return types are
 * {@code KekropTypeVariable} nodes. Deriving the {@code name + descriptor} remap key via the public
 * {@code TypeMapper.toDescriptor} throws on a type variable, so the new
 * {@link Context#relocateBodyToHelper(KekropPlainMethod, String)} operation MUST reject it fail-fast with
 * a clear diagnostic (v1 supports non-generic signatures only) — never silently produce a wrong key.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RelocateGenericHandler implements Handler {

    /** The generic method the handler tries (and fails) to relocate. */
    public static final String METHOD_NAME = "identity";

    /** The helper name requested; the rejection fires before it could matter. */
    public static final String HELPER_NAME = "identity$original";

    public RelocateGenericHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RelocateFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainMethod generic = findMethod(ctx.currentClass(), METHOD_NAME);
        // identity's signature carries a type variable: deriving its descriptor key must fail fast.
        ctx.relocateBodyToHelper(generic, HELPER_NAME);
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

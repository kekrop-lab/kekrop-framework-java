package org.kekrop.engine.relocate;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The <b>non-plain fail-fast</b> handler: it asks to relocate the body of an interface's
 * {@code m()} into a helper via
 * {@link Context#relocateBodyToHelper(KekropPlainMethod, String)}. The handled class is a
 * {@link KekropInterface}, a non-plain kind whose declared methods are nonetheless {@link KekropPlainMethod}
 * — so the operation is reachable — but the bytecode write side carries a verbatim opaque body for a plain class
 * only. The engine must therefore reject this relocation <b>fail-fast</b> with a clear {@code EngineException}
 * rather than let the internal builder cast blow up with a raw {@code ClassCastException}.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RelocateNonPlainHandler implements Handler {

    /** The interface method the handler tries (and is refused) to relocate. */
    public static final String METHOD_NAME = "m";

    /** The helper name requested for the (refused) relocation. */
    public static final String HELPER_NAME = "m$original";

    public RelocateNonPlainHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RelocateFeature.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // The handled class is an interface: its m() is a KekropPlainMethod, so this call
        // type-checks, but the
        // engine's plain-only guard must reject it fail-fast (relocation on a non-plain kind is
        // unsupported).
        KekropInterface target = (KekropInterface) ctx.currentClass();
        ctx.relocateBodyToHelper(findMethod(target, METHOD_NAME), HELPER_NAME);
    }

    @NotNull
    private static KekropPlainMethod findMethod(
            @NotNull KekropInterface clazz, @NotNull String name) {
        for (KekropPlainMethod method : clazz.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new IllegalStateException(
                "test fixture invariant: no method '" + name + "' on " + clazz.getQName());
    }
}

package org.kekrop.engine.e4.read;

import java.lang.annotation.Annotation;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The change-tracking-guard handler of the oracle: it owns {@link FeatureReadAfter} and declares
 * {@code after(}{@link FeatureA}{@code )}, so on a class carrying both it runs <b>after</b>
 * {@link AddAlphaHandler} and <b>reads the accumulated state</b> via {@link Context#currentClass()} — but it
 * <b>never</b> requests a builder.
 * <p>
 * Even if {@code currentClass()} now reflects {@code alpha()} (the read semantics), reading it must not
 * mark the class changed: only actually calling a mutator on the builder returned by {@code editClass()}
 * does — and this handler never calls {@code editClass()} at all. The guard test asserts that
 * the regenerated class carries exactly {@code alpha()} (the editing handler's contribution) and nothing
 * this read added.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ReadAccumulatedHandler implements Handler {

    public ReadAccumulatedHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureReadAfter.class;
    }

    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        // Run after AddAlphaHandler so the read genuinely observes the accumulated (post-alpha)
        // state.
        return Set.of(FeatureA.class);
    }

    @Override
    // The getName() result is deliberately discarded: the call only exercises the accumulated-read
    // path
    // without requesting a builder, proving this class stays "changed only by AddAlphaHandler".
    @SuppressWarnings("ResultOfMethodCallIgnored")
    public void handle(@NotNull Context ctx) {
        // Read-only: walk the accumulated declared methods but never request a builder, so this
        // class must
        // stay "changed only by AddAlphaHandler". Touching getName() exercises the read path
        // genuinely.
        for (KekropMethod method : ctx.currentClass().getDeclaredMethods()) {
            if (method instanceof KekropPlainMethod plainMethod) {
                plainMethod.getName();
            }
        }
    }
}

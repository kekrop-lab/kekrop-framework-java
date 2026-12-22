package org.kekrop.engine.runcomplete;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/**
 * The {@code runComplete} ordering oracle's first handler: owns {@link FeatureA}, declares no
 * {@code after()} constraint, so {@link SecondOrderHandler} (which declares {@code after(FeatureA.class)})
 * is ordered strictly after it in the chain — {@code runComplete} must fire in that SAME order.
 * <p>
 * {@link #handle(Context)} is never actually reached in the oracle's own scenario (the test's
 * {@code classesDir} carries no class at all, so the single per-class pass matches nothing) — proving
 * {@code runComplete} fires for EVERY loaded handler regardless of whether it ever matched a class this run.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class FirstOrderHandler implements Handler {

    public FirstOrderHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Never reached — see this class's own Javadoc.
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        RunCompleteOrderRecorder.record("first");
    }
}

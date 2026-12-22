package org.kekrop.engine.runcomplete;

import java.lang.annotation.Annotation;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.engine.e4.FeatureB;

/**
 * The {@code runComplete} ordering oracle's second handler: owns {@link FeatureB} and declares
 * {@code after(FeatureA.class)}, so the chain orders it strictly after {@link FirstOrderHandler} —
 * {@code runComplete} must fire in that SAME order (never handler-discovery/{@code ServiceLoader} order).
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class SecondOrderHandler implements Handler {

    public SecondOrderHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureB.class;
    }

    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        return Set.of(FeatureA.class);
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Never reached — mirrors FirstOrderHandler's own Javadoc.
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        RunCompleteOrderRecorder.record("second");
    }
}

package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * Fixture handler for the <b>compound-assignment-to-a-captured-variable</b> (rejected) branch: it creates an
 * outer class whose generated {@code make()} places an anonymous body that executes {@code x += 1;} on the
 * captured enclosing local {@code x}. The desugar must reject it fast with a located {@code EngineException}.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class CaptureCompoundWriteRejectedHandler implements Handler {

    /** The brand-new outer class this handler creates. */
    @NotNull
    public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.CaptureCompoundWriteOuter";

    @NotNull private static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    public CaptureCompoundWriteRejectedHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainClassBuilder outer = ctx.createClass(OUTER_QNAME);
        outer.withMethod(
                Gap3bCaptureBodies.capturingBodyCompoundAssigningEnclosingLocal(
                        outer.build(), SUPERTYPE_QNAME, 1));
    }
}

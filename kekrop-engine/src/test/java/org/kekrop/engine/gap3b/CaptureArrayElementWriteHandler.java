package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * Fixture handler for the <b>array-element-write-on-a-captured-array</b> (supported) branch: it creates an
 * outer class whose generated {@code make()} places an anonymous body that executes {@code a[0] = VALUE;
 * return a[0];} on the captured enclosing array local {@code a}. Only the captured reference is read, so the
 * desugar must accept it and the satellite must return {@link #VALUE}.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class CaptureArrayElementWriteHandler implements Handler {

    /** The brand-new outer class this handler creates. */
    @NotNull
    public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.CaptureArrayElementOuter";

    /** The anonymous class's declared supertype. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The value stored into, and read back from, the captured array's element. */
    public static final int VALUE = 77;

    public CaptureArrayElementWriteHandler() {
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
                Gap3bCaptureBodies.capturingBodyWritingToCapturedArrayElement(
                        outer.build(), SUPERTYPE_QNAME, VALUE));
    }
}

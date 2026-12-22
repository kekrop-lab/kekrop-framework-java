package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * Capture-verify fixture handler for the <b>enclosing instance-field capture</b> (rejected) branch
 * it fires on the handled trigger ({@link FeatureA}) and creates a brand-new outer class
 * ({@link #OUTER_QNAME}) whose generated {@code make()} returns a {@code new IntProducer(){ int produce(){
 * return this.enclosingField; } }} — the anonymous body reads an enclosing instance field through a
 * {@code FieldAccessorExpression} on a {@code this} receiver.
 * <p>
 * An enclosing-instance field access is a capture of the enclosing instance, which the model cannot denote
 * distinct from the satellite's own {@code this}, so the engine's capture analysis must reject it
 * fast with a located {@code EngineException}, never capture it or emit a miscompiled class.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class EnclosingFieldCaptureHandler implements Handler {

    /** The brand-new outer class this handler creates; no satellite must be written for it (rejected). */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.EnclosingFieldOuter";

    /** The anonymous class's declared supertype {@code T} — the {@code gap3a} interface, resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    public EnclosingFieldCaptureHandler() {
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
                Gap3bCaptureVerifyBodies.enclosingFieldCaptureFactory(
                        outer.build(), SUPERTYPE_QNAME));
    }
}

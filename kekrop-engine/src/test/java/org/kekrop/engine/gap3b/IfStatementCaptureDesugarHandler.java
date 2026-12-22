package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * Capture-verify fixture handler for the <b>capture-nested-in-an-if-branch</b> branch: it fires on
 * the handled trigger ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME}) whose
 * generated {@code public static IntProducer make() { int x = LOCAL_VALUE; return new IntProducer(){ int
 * produce(){ if (x > 0) { return x; } return -1; } }; }} places an anonymous body whose capture of {@code x}
 * sits inside an {@code IfStatement} branch (a nested block), not a flat return.
 * <p>
 * The engine must synthesize {@code val$x} + a synthetic constructor and rewrite the nested reference to a field
 * read on the satellite's own {@code this}, rebuilding the {@code if} and its block bottom-up. With a positive
 * {@code LOCAL_VALUE} the then-branch returns {@code x}, so the reload oracle observes
 * {@code produce() == LOCAL_VALUE}.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class IfStatementCaptureDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull
    public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.IfStatementCaptureOuter";

    /** The anonymous class's declared supertype {@code T} — the {@code gap3a} interface, resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The value assigned to the captured local {@code x}; positive, so the then-branch returns it. */
    public static final int LOCAL_VALUE = 4242;

    public IfStatementCaptureDesugarHandler() {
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
                Gap3bCaptureVerifyBodies.ifStatementCaptureFactory(
                        outer.build(), SUPERTYPE_QNAME, LOCAL_VALUE));
    }
}

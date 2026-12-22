package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * Capture-verify fixture handler for the <b>two-capture</b> branch: it fires on the handled trigger
 * ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME}) whose generated
 * {@code public static IntProducer make(int p) { int x = LOCAL_VALUE; return new IntProducer(){ int produce(){
 * return x - p; } }; }} places an anonymous body capturing <b>two</b> enclosing values — a local {@code x} and
 * a parameter {@code p}.
 * <p>
 * The engine must synthesize {@code val$x} and {@code val$p} (first-seen order), a two-parameter synthetic
 * constructor, rewrite {@code x - p} to {@code this.val$x - this.val$p}, and pass {@code (x, p)} at the
 * {@code new} site. The reload oracle invokes {@code make(int)} with an argument and asserts {@code produce()}
 * yields {@code LOCAL_VALUE - argument} — subtraction is order-sensitive, so a swap of the two synthetic
 * constructor parameters would flip the sign.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class TwoCaptureDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.TwoCaptureOuter";

    /** The anonymous class's declared supertype {@code T} — the {@code gap3a} interface, resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The value assigned to the captured local {@code x}; {@code produce()} yields {@code x - argument}. */
    public static final int LOCAL_VALUE = 5000;

    public TwoCaptureDesugarHandler() {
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
                Gap3bCaptureVerifyBodies.twoCaptureSubtractionFactory(
                        outer.build(), SUPERTYPE_QNAME, LOCAL_VALUE));
    }
}

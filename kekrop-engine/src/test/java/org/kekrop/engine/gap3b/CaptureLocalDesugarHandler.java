package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>enclosing-local capture</b> branch: it fires on the
 * handled trigger ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME}) whose
 * generated {@code public static IntProducer make() { int x = 4242; return new IntProducer(){ int produce(){
 * return x; } }; }} places a <b>capturing</b> anonymous body — {@code produce()} reads the enclosing local
 * {@code x} — over the interface {@code IntProducer}.
 * <p>
 * Capture is exactly the capture desugar's job: the engine must synthesize a {@code val$x} field + a synthetic
 * constructor, rewrite {@code return x} to {@code return this.val$x}, and pass the local at
 * {@code new Outer$anonN(x)}. Without the capture desugar, the non-capturing desugar rejects the capturing body fast with a
 * located {@code EngineException} naming {@code x}; the end-to-end oracle checks that the capture desugar
 * handles it instead.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class CaptureLocalDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.CaptureLocalOuter";

    /** The anonymous class's declared supertype {@code T} — the {@code gap3a} interface, resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The value assigned to the captured local {@code x}; the reload oracle asserts {@code produce()} yields it. */
    public static final int CAPTURED_VALUE = 4242;

    public CaptureLocalDesugarHandler() {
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
                Gap3bCaptureBodies.capturingEnclosingLocalFactory(
                        outer.build(), SUPERTYPE_QNAME, CAPTURED_VALUE));
    }
}

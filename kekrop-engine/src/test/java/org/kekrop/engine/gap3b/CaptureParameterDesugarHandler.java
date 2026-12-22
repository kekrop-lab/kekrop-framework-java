package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>enclosing-parameter capture</b> branch: it fires on the
 * handled trigger ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME}) whose
 * generated {@code public static IntProducer make(int p) { return new IntProducer(){ int produce(){ return p;
 * } }; }} places a <b>capturing</b> anonymous body — {@code produce()} reads the enclosing parameter
 * {@code p} — over the interface {@code IntProducer}.
 * <p>
 * The engine must synthesize a {@code val$p} field + a synthetic constructor, rewrite {@code return p} to
 * {@code return this.val$p}, and pass the parameter at {@code new Outer$anonN(p)}. Without the capture desugar, the
 * non-capturing desugar rejects the capturing body fast with a located {@code EngineException} naming {@code p};
 * the end-to-end oracle checks that the capture desugar handles it instead. Because the
 * factory takes a parameter, the reload oracle invokes {@code make(int)} with an argument and observes
 * {@code produce()} yield exactly that argument (the parameter flowed through the capture).
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class CaptureParameterDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull
    public static final String OUTER_QNAME = "org.kekrop.engine.gap3b.CaptureParameterOuter";

    /** The anonymous class's declared supertype {@code T} — the {@code gap3a} interface, resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    public CaptureParameterDesugarHandler() {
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
                Gap3bCaptureBodies.capturingEnclosingParameterFactory(
                        outer.build(), SUPERTYPE_QNAME));
    }
}

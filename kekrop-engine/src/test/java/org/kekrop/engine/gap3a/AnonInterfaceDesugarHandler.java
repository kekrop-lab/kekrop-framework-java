package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>interface</b> supertype branch: it fires on the handled trigger
 * ({@link FeatureA}) but, instead of editing that class, creates a brand-new outer class
 * ({@link #OUTER_QNAME}) via {@link Context#createClass(String)} and builds on it a generated
 * {@code public static IntProducer make() { return new IntProducer(){ int produce(){ return 4242; } }; }} —
 * a non-capturing anonymous class over the <i>interface</i> {@link IntProducer}.
 * <p>
 * Without the non-capturing desugar, lowering this generated body would reach the
 * {@code kekrop-bytecode} {@code emitNew} fail-fast (a {@code NewExpression} with a body is rejected), so the
 * end-to-end run would throw. With the desugar, the engine hoists the body into a
 * named nested satellite {@code Outer$anonN extends Object implements IntProducer} and repoints the
 * {@code new} to {@code new Outer$anonN()}.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonInterfaceDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.Outer";

    /** The anonymous class's declared supertype {@code T} — an <b>interface</b> resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The constant the hoisted {@code produce()} body returns; the reload oracle asserts exactly this. */
    public static final int PRODUCED_VALUE = 4242;

    public AnonInterfaceDesugarHandler() {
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
                AnonDesugarBodies.anonProducerFactory(
                        outer.build(), SUPERTYPE_QNAME, PRODUCED_VALUE));
    }
}

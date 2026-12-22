package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>capture-nested-in-a-binary-operation</b> branch: it fires on the handled
 * trigger ({@link FeatureA}) and creates a new outer class ({@link #OUTER_QNAME}) whose generated
 * {@code make()} returns a {@code new IntProducer(){ int produce(){ return enclosingLocal + 1; } }} — an
 * anonymous body that <b>captures</b> the enclosing local {@code enclosingLocal}, buried inside a
 * {@code BinaryOperationExpression}.
 * <p>
 * This capture is not handled by the non-capturing desugar and is <b>implemented by the capture desugar</b>: the engine
 * synthesizes a {@code val$enclosingLocal} field + a synthetic constructor, rewrites the nested reference to a
 * field read on the satellite's own {@code this} (rebuilding the binary operation bottom-up), and passes the
 * local at the {@code new} site — so {@code produce()} observes {@code enclosingLocal + 1} at runtime.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonCapturingDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.CapturingOuter";

    /** The anonymous class's declared supertype {@code T} — an interface resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The value assigned to the captured local {@code enclosingLocal}. */
    public static final int CAPTURED_VALUE = 41;

    /** The value {@code produce()} must yield: the captured local plus one ({@code enclosingLocal + 1}). */
    public static final int PRODUCED_VALUE = CAPTURED_VALUE + 1;

    public AnonCapturingDesugarHandler() {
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
                AnonDesugarBodies.capturingProducerFactory(
                        outer.build(), SUPERTYPE_QNAME, CAPTURED_VALUE));
    }
}

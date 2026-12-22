package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>local-variable-initializer</b> call-site position: it fires on the
 * handled trigger ({@link FeatureA}) and creates a new outer class ({@link #OUTER_QNAME}) whose generated
 * {@code public static IntProducer make() { IntProducer local = new IntProducer(){ int produce(){ return
 * 5151; } }; return local; }} places the non-capturing anonymous creation in a
 * {@code VariableDefinitionStatement} initializer rather than a {@code return}.
 * <p>
 * Where {@link AnonInterfaceDesugarHandler} pins the desugar's {@code (T) new Outer$anonN()} CHECKCAST device
 * in a {@code return} position, this pins it in a local-variable initializer — the second expression position
 * {@code AnonymousClassDesugar} rewrites. The oracle asserts the same executable satellite outcome.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonLocalVariableDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.LocalVarOuter";

    /** The anonymous class's declared supertype {@code T} — an <b>interface</b> resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The constant the hoisted {@code produce()} body returns; the reload oracle asserts exactly this. */
    public static final int PRODUCED_VALUE = 5151;

    public AnonLocalVariableDesugarHandler() {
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
                AnonDesugarBodies.anonInLocalVariableFactory(
                        outer.build(), SUPERTYPE_QNAME, PRODUCED_VALUE));
    }
}

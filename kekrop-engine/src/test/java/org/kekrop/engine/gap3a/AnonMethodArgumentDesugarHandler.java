package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * The fixture handler for the <b>method-call argument</b> call-site position: it fires on the handled
 * trigger ({@link FeatureA}) and creates a new outer class ({@link #OUTER_QNAME}) carrying two generated
 * static methods —
 * {@code public static IntProducer identity(IntProducer p) { return p; }} and
 * {@code public static IntProducer make() { return identity(new IntProducer(){ int produce(){ return 6161; }
 * }); }} — so the non-capturing anonymous creation sits as the sole argument of an internal
 * {@code MethodInvocationExpression}, not directly as a {@code return} value.
 * <p>
 * This pins the desugar's {@code (T) new Outer$anonN()} CHECKCAST device inside a method-invocation argument
 * (the third expression position {@code AnonymousClassDesugar} recurses into). Because {@code identity} returns
 * its argument unchanged, {@code make()}'s result is exactly the hoisted satellite, so the oracle asserts the
 * same executable-satellite outcome as the {@code return}-position case.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonMethodArgumentDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.ArgOuter";

    /** The anonymous class's declared supertype {@code T} — an <b>interface</b> resolved via the Class-File API. */
    @NotNull public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.IntProducer";

    /** The constant the hoisted {@code produce()} body returns; the reload oracle asserts exactly this. */
    public static final int PRODUCED_VALUE = 6161;

    public AnonMethodArgumentDesugarHandler() {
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
        KekropPlainMethod identity =
                AnonDesugarBodies.identityFactory(outer.build(), SUPERTYPE_QNAME);
        outer.withMethod(identity);
        outer.withMethod(
                AnonDesugarBodies.anonAsMethodArgumentFactory(
                        outer.build(), SUPERTYPE_QNAME, PRODUCED_VALUE, identity));
    }
}

package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for the <b>class</b> supertype branch: it fires on the handled trigger
 * ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME}) via
 * {@link Context#createClass(String)} carrying a generated {@code public static AbstractIntProducer make()
 * { return new AbstractIntProducer(){ int produce(){ return 7373; } }; }} — a non-capturing anonymous
 * class over the abstract <i>class</i> {@link AbstractIntProducer}.
 * <p>
 * Where {@link AnonInterfaceDesugarHandler} exercises {@code implements T} (interface), this exercises
 * {@code extends T} (class) whose synthetic constructor calls {@code super()}. Without the desugar,
 * the generated body would reach the {@code kekrop-bytecode} {@code emitNew} body fail-fast.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonClassDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code ClassOuter$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.ClassOuter";

    /** The anonymous class's declared supertype {@code T} — an abstract <b>class</b> resolved via the Class-File API. */
    @NotNull
    public static final String SUPERTYPE_QNAME = "org.kekrop.engine.gap3a.AbstractIntProducer";

    /** The constant the hoisted {@code produce()} body returns; the reload oracle asserts exactly this. */
    public static final int PRODUCED_VALUE = 7373;

    public AnonClassDesugarHandler() {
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

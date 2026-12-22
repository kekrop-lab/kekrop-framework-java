package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler for a <b>JDK boot-classpath interface</b> supertype: it fires on the handled
 * trigger ({@link FeatureA}) and creates a new outer class ({@link #OUTER_QNAME}) whose generated
 * {@code public static IntSupplier make() { return new java.util.function.IntSupplier(){ int getAsInt(){
 * return 8181; } }; }} is a non-capturing anonymous class over the <i>JDK</i> functional interface
 * {@link java.util.function.IntSupplier}.
 * <p>
 * Unlike the in-project supertype fixtures, {@code IntSupplier}'s {@code .class} is <b>not</b> copied into the
 * compiled-classes directory — the desugar must resolve it off the boot classpath through the run class
 * loader's {@code getResourceAsStream("java/util/function/IntSupplier.class")}, exercising the Class-File API T-kind
 * resolver against a {@code java.base} type it never classloads. The satellite is
 * {@code extends Object implements java.util.function.IntSupplier} with {@code getAsInt()} — the interface's
 * single abstract method — so it links against the platform loader at reload time and runs.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonJdkInterfaceDesugarHandler implements Handler {

    /** The brand-new outer class this handler creates; the satellite nests under it as {@code Outer$anonN}. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.JdkOuter";

    /** The anonymous class's declared supertype {@code T} — a JDK boot-classpath <b>interface</b>. */
    @NotNull public static final String SUPERTYPE_QNAME = "java.util.function.IntSupplier";

    /** The single abstract method of {@link java.util.function.IntSupplier}; the hoisted body overrides it. */
    @NotNull public static final String SAM_NAME = "getAsInt";

    /** The constant the hoisted {@code getAsInt()} body returns; the reload oracle asserts exactly this. */
    public static final int PRODUCED_VALUE = 8181;

    public AnonJdkInterfaceDesugarHandler() {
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
                        outer.build(), SUPERTYPE_QNAME, PRODUCED_VALUE, SAM_NAME));
    }
}

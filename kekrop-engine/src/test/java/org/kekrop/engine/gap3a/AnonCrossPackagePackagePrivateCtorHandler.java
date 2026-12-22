package org.kekrop.engine.gap3a;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * The fixture handler pinning finding <b>NEW-1</b>: it fires on the handled trigger
 * ({@link FeatureA}) and creates a brand-new outer class ({@link #OUTER_QNAME}, in
 * {@code org.kekrop.engine.gap3a}) whose generated {@code make()} returns a non-capturing
 * {@code new PackagePrivateCtorProducer(){ int produce(){ return 9191; } }}.
 * <p>
 * The supertype {@code T} ({@link #SUPERTYPE_QNAME}) is a {@code public} class in a <b>different package</b>
 * ({@code org.kekrop.engine.gap3a.other}) exposing only a <b>package-private</b> no-arg constructor. The
 * satellite {@code Outer$anonN} would be synthesized in the outer's package, so its {@code super()} cannot
 * legally reach that constructor: the desugar must fail fast with a located {@code EngineException} instead
 * of letting an {@code IllegalAccessError} surface at load time.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AnonCrossPackagePackagePrivateCtorHandler implements Handler {

    /** The brand-new outer class this handler creates, in the desugar-fixtures package. */
    @NotNull public static final String OUTER_QNAME = "org.kekrop.engine.gap3a.CrossPkgCtorOuter";

    /** The supertype {@code T}: a public CLASS in a DIFFERENT package with a package-private no-arg ctor. */
    @NotNull
    public static final String SUPERTYPE_QNAME =
            "org.kekrop.engine.gap3a.other.PackagePrivateCtorProducer";

    /** The constant the (never-hoisted) body was modeled to return. */
    public static final int PRODUCED_VALUE = 9191;

    public AnonCrossPackagePackagePrivateCtorHandler() {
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

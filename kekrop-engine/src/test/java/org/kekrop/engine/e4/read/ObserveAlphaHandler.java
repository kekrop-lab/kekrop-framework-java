package org.kekrop.engine.e4.read;

import java.lang.annotation.Annotation;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.AddAlphaHandler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The B-after-A handler of the accumulated-read oracle: it owns {@link FeatureSawAlpha} and declares
 * {@code after(}{@link FeatureA}{@code )}, so on a class carrying both it runs <b>after</b>
 * {@link AddAlphaHandler} against the same shared {@code Context}.
 * <p>
 * It reads {@link Context#currentClass()} and adds {@code public int sawAlpha() { return 1; }} <b>only if</b>
 * it observes {@link AddAlphaHandler}'s added {@code alpha()} method in what {@code currentClass()} returns.
 * If {@code currentClass()} still reflects the original model (the earlier behavior), it sees no
 * {@code alpha()} and adds <b>nothing</b> — so the presence of {@code sawAlpha()} on the regenerated class is
 * a direct, executable proof that {@code currentClass()} reflected the earlier handler's accumulated edit.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class ObserveAlphaHandler implements Handler {

    /**
     * The name of the method this handler adds, but <b>only</b> when it observes {@code alpha()} via
     * {@code currentClass()}; the oracle asserts both its presence and its returned value.
     */
    public static final String METHOD_NAME = "sawAlpha";

    /** The constant the {@code sawAlpha()} method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 1;

    public ObserveAlphaHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureSawAlpha.class;
    }

    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        // Run strictly after AddAlphaHandler (owner of FeatureA), so by the time this handler reads
        // currentClass(), AddAlphaHandler has already requested a builder and appended alpha().
        return Set.of(FeatureA.class);
    }

    @Override
    public void handle(@NotNull Context ctx) {
        if (!observesAlpha(ctx)) {
            // currentClass() did NOT reflect the earlier handler's edit: add nothing, so sawAlpha()
            // is
            // absent from the regenerated class. This is exactly the outcome the test must detect.
            return;
        }

        KekropPlainMethod method =
                new KekropPlainMethodBuilder(
                                METHOD_NAME,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(ctx.currentClass())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(VALUE)
                                                        .build())
                                        .build())
                        .build();

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(method);
    }

    /**
     * Returns whether {@code currentClass()} currently exposes a declared method named
     * {@link AddAlphaHandler#METHOD_NAME} — i.e. whether the read reflects the earlier handler's
     * accumulated addition. Read-only: it never requests a builder.
     */
    private static boolean observesAlpha(@NotNull Context ctx) {
        // currentClass() is KekropClass<?>, so its declared-method elements are plain KekropMethod;
        // only KekropPlainMethod carries a name, mirroring KekropClass.getMethod's instanceof
        // guard.
        for (KekropMethod method : ctx.currentClass().getDeclaredMethods()) {
            if (method instanceof KekropPlainMethod plainMethod
                    && AddAlphaHandler.METHOD_NAME.equals(plainMethod.getName())) {
                return true;
            }
        }
        return false;
    }
}

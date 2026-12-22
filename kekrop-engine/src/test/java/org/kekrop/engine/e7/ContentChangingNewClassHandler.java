package org.kekrop.engine.e7;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Fixture: a variant of {@link NewClassHandler} whose generated constant is read from a
 * mutable static field ({@link #currentValue}) at the moment {@link #handle(Context)} runs, rather than
 * being fixed at compile time. It exists to prove that a SECOND unclean run whose handler set produces
 * genuinely DIFFERENT content at the SAME {@code createClass}-derived path is not silently served the
 * FIRST run's stale bytes: {@code org.kekrop.engine.GeneratedOutputManifest} recognition is checked
 * against what is already on disk (the first run's own output) at collision time, never against what the
 * SECOND run is about to write, so the second run's own new content must still land.
 * <p>
 * The two engine runs in a single test share this class's static state because {@code isolatedHandlers}
 * only overrides the {@code META-INF/services} lookup — the {@link Handler} class itself is loaded once,
 * by the real test class loader, and reused by both runs in the same JVM.
 */
public final class ContentChangingNewClassHandler implements Handler {

    /** Same derived path as {@link NewClassHandler}, deliberately reused so both fixtures collide identically. */
    @NotNull public static final String GENERATED_QNAME = "org.kekrop.engine.e7.Generated";

    @NotNull public static final String METHOD_NAME = "generated";

    /** Read fresh on every {@link #handle(Context)} call — set by the test before each engine run. */
    public static volatile int currentValue = 1;

    public ContentChangingNewClassHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainClassBuilder builder = ctx.createClass(GENERATED_QNAME);

        KekropPlainMethod method =
                new KekropPlainMethodBuilder(
                                METHOD_NAME,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(builder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(currentValue)
                                                        .build())
                                        .build())
                        .build();

        builder.withMethod(method);
    }
}

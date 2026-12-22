package org.kekrop.engine.e4;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * A second editing handler for the run-scoped oracle: it owns {@link FeatureB} and adds
 * {@code public int beta() { return 2; }} to the matched class, built entirely as model AST.
 * <p>
 * It exists so a <b>different</b> class than {@link AddAlphaHandler}'s target is edited in the same run,
 * proving the run-scoped entry map accumulates more than one changed entry, each written back correctly.
 * On a class carrying both {@link FeatureA} and {@link FeatureB} it also accumulates onto the SAME shared
 * builder as {@link AddAlphaHandler} (within-class accumulation, preserved by the run-scoped world). Public with a
 * public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AddBetaHandler implements Handler {

    /** The name of the method this handler adds; the oracle asserts both its presence and its value. */
    public static final String METHOD_NAME = "beta";

    /** The constant the generated method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 2;

    public AddBetaHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureB.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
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
}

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
 * An editing handler for the run-scoped oracle: it owns {@link FeatureA} and adds
 * {@code public int alpha() { return 1; }} to the matched class, built entirely as model AST.
 * <p>
 * Requesting the builder via {@code editClass()} does not, by itself, mark the class changed
 * — only an actual mutator call on it does. This handler calls {@code withMethod(...)} on the
 * returned builder right away, so the class genuinely becomes one of the run's changed entries the
 * engine writes back at the end of the pass. Public with a public no-arg constructor so
 * {@code ServiceLoader} can instantiate it.
 */
public final class AddAlphaHandler implements Handler {

    /** The name of the method this handler adds; the oracle asserts both its presence and its value. */
    public static final String METHOD_NAME = "alpha";

    /** The constant the generated method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 1;

    public AddAlphaHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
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

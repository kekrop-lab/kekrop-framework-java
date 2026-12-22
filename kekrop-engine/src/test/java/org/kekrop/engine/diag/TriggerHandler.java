package org.kekrop.engine.diag;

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
 * A test handler that owns {@link TriggerMarked}. When a handler for the trigger annotation IS loaded, the
 * the unhandled-trigger diagnostic must stay silent (the class goes to the model path, never the cheap-path diagnostic
 * site) — and the existing probe-first pre-filter / chain behaviour must not regress. To exercise the full
 * model path (so "no regression" is a real assertion, not a vacuous one) it edits the matched class by
 * adding {@code public int triggerAnswer() { return 7; }}, built entirely as model AST.
 * <p>
 * It is {@code public} with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class TriggerHandler implements Handler {

    /** The constant the generated method returns. */
    public static final int VALUE = 7;

    /** The name of the method this handler generates onto the matched class. */
    public static final String METHOD_NAME = "triggerAnswer";

    public TriggerHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return TriggerMarked.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainMethod answer =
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

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(answer);
    }
}

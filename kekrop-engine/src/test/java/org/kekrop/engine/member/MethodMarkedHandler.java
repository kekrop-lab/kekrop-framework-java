package org.kekrop.engine.member;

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
 * The editing handler for the member-level dispatch oracle: it owns {@link MethodMarked} and, when
 * invoked, adds {@code public int kekropTouched() { return 7; }} to the matched class, built entirely as
 * model AST (the same idiom as {@code NailHandler} / {@code AddAlphaHandler}).
 * <p>
 * Requesting the builder via {@link Context#editClass()} does not, by itself, mark the class changed
 * — only an actual mutator call on it does, which this handler performs right away; the
 * added method's presence (and value) is the observable proof that {@link #handle(Context)} actually
 * fired. Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class MethodMarkedHandler implements Handler {

    /** The name of the method this handler adds; the oracle asserts both its presence and its value. */
    public static final String METHOD_NAME = "kekropTouched";

    /** The constant the generated method returns; the reload oracle asserts exactly this value. */
    public static final int VALUE = 7;

    public MethodMarkedHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return MethodMarked.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Build "public int kekropTouched() { return 7; }" as model AST, owned by the current
        // class.
        KekropPlainMethod touched =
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

        // editClass() alone does not mark the class changed — the withMethod(...) call
        // right below does; narrow to the concrete builder to edit.
        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(touched);
    }
}

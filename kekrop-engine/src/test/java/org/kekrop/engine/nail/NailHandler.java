package org.kekrop.engine.nail;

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
 * The test handler driving the nail: it owns {@link NailMarked} and, when invoked, edits the
 * matched class by adding one trivial public instance method built entirely as <b>model AST</b> —
 * {@code public int kekropAnswer() { return 42; }}. Requesting the builder via {@link Context#editClass()}
 * does not, by itself, mark the class changed — only the mutator call this handler performs
 * on it does, so the engine writes it back; the reload oracle then proves the added method executes and
 * returns {@code 42}, exercising the whole discover&rarr;read&rarr;handle&rarr;write&rarr;reload pipe.
 * <p>
 * It is {@code public} with a public no-arg constructor so {@code ServiceLoader} can instantiate it from
 * the classpath provider mechanism (registered in {@code META-INF/services/org.kekrop.engine.Handler}).
 */
public final class NailHandler implements Handler {

    /**
     * The constant the generated method returns; the reload oracle asserts exactly this value.
     */
    public static final int ANSWER = 42;

    /**
     * The name of the method this handler generates onto the matched class.
     */
    public static final String METHOD_NAME = "kekropAnswer";

    public NailHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return NailMarked.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Build "public int kekropAnswer() { return 42; }" as model AST, owned by the current
        // class.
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
                                                        .withValue(ANSWER)
                                                        .build())
                                        .build())
                        .build();

        // editClass() alone does not mark the class changed — the withMethod(...) call
        // right below does; narrow to the concrete builder to edit.
        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(answer);
    }
}

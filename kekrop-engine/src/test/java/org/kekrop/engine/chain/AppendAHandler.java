package org.kekrop.engine.chain;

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
 * The first handler in the ordered chain: it owns {@link OrderZ} and adds
 * {@code public int markZ() { return 11; }} to the matched class, built entirely as model AST.
 * <p>
 * It declares no {@code after()}, so it has no predecessor; the relative order against
 * {@link AppendBHandler} comes from <b>that</b> handler declaring {@code after(}{@link OrderZ}{@code )}.
 * It deliberately owns the high-sorting {@link OrderZ} and adds the high-sorting {@code markZ} even
 * though it runs <b>first</b>, so the chain order diverges from the FQN tie-break and the alphabetical
 * method order — that divergence is what makes the headline oracle discriminating (see {@link OrderZ}).
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AppendAHandler implements Handler {

    /**
     * The name of the method this handler adds; the oracle asserts both its presence and its position
     * (before {@link AppendBHandler#METHOD_NAME}) in the regenerated class.
     */
    public static final String METHOD_NAME = "markZ";

    /**
     * The constant the generated method returns; the reload oracle asserts exactly this value.
     */
    public static final int VALUE = 11;

    public AppendAHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return OrderZ.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainMethod mark =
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

        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(mark);
    }
}

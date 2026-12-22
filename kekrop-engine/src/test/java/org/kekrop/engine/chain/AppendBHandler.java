package org.kekrop.engine.chain;

import java.lang.annotation.Annotation;
import java.util.Set;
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
 * The second handler in the ordered chain: it owns {@link OrderB}, declares
 * {@code after(}{@link OrderZ}{@code )}, and adds {@code public int markB() { return 22; }} to the
 * matched class, built entirely as model AST.
 * <p>
 * Because it must run after {@link AppendAHandler}, on a class carrying both annotations its method is
 * appended to the <b>same</b> accumulating builder <i>after</i> {@code markZ}, so the regenerated class
 * carries {@code markZ} before {@code markB}. Note this is the <b>reverse</b> of both the FQN tie-break
 * ({@link OrderB} sorts before {@link OrderZ}) and the alphabetical method order ({@code markB} sorts
 * before {@code markZ}): the chain order is driven purely by the {@code after()} edge. The ordering is
 * asserted from that accumulated output, not from this handler reading {@code markZ} via
 * {@code currentClass()} (which still returns the original model — reading it back is not supported).
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class AppendBHandler implements Handler {

    /**
     * The name of the method this handler adds; the oracle asserts both its presence and its position
     * (after {@link AppendAHandler#METHOD_NAME}) in the regenerated class.
     */
    public static final String METHOD_NAME = "markB";

    /**
     * The constant the generated method returns; the reload oracle asserts exactly this value.
     */
    public static final int VALUE = 22;

    public AppendBHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return OrderB.class;
    }

    @NotNull
    @Override
    public Set<Class<? extends Annotation>> after() {
        return Set.of(OrderZ.class);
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

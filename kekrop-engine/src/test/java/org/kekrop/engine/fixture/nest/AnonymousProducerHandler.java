package org.kekrop.engine.fixture.nest;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Adds {@code public static IntProducer make()} returning an anonymous {@code IntProducer} whose body
 * returns a constant.
 */
public final class AnonymousProducerHandler implements Handler {

    /** The constant {@code produce()} returns. */
    public static final int PRODUCED = 11;

    public AnonymousProducerHandler() {}

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropClass<?> outer = ctx.currentClass();
        KekropPlainClassBuilder body =
                new KekropPlainClassBuilder()
                        .withQName("org.kekrop.engine.fixture.nest.AnonymousBodyPlaceholder")
                        .withAccessLevel(AccessLevel.PUBLIC);
        body.withMethod(
                NestModels.intMethod(
                        body.build(),
                        "produce",
                        false,
                        new IntLiteralExpressionBuilder().withValue(PRODUCED).build()));
        String producer = "org.kekrop.engine.gap3a.IntProducer";
        KekropExpression creation =
                new NewExpressionBuilder()
                        .withType(new KekropComplexTypeBuilder().withQName(producer).build())
                        .withBody(body.build())
                        .build();

        ((KekropPlainClassBuilder) ctx.editClass())
                .withMethod(
                        new KekropPlainMethodBuilder(
                                        "make",
                                        new KekropReturnTypeBuilder(
                                                        new KekropComplexTypeBuilder()
                                                                .withQName(producer)
                                                                .build())
                                                .build())
                                .withOwnClass(outer)
                                .withAccessLevel(AccessLevel.PUBLIC)
                                .withModifier(KekropModifier.STATIC)
                                .withStatement(
                                        new ReturnStatementBuilder()
                                                .withExpression(creation)
                                                .build())
                                .build());
    }
}

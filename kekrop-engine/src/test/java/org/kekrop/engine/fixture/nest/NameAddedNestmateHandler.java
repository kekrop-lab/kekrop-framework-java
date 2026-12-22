package org.kekrop.engine.fixture.nest;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;

/**
 * Creates {@code ClassHost$Member$Added} and adds to the handled class a method that calls it, so that
 * a class outside the nest names the created class.
 */
public final class NameAddedNestmateHandler implements Handler {

    private static final String DECLARING = "org.kekrop.engine.fixture.nest.ClassHost$Member";

    public NameAddedNestmateHandler() {}

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropPlainClassBuilder added = ctx.createClass(DECLARING + "$Added");
        added.withDeclaringClass(NestModels.stub(DECLARING));
        KekropPlainMethod read =
                NestModels.intMethod(
                        added.build(),
                        "read",
                        true,
                        new IntLiteralExpressionBuilder().withValue(1).build());
        added.withMethod(read);

        ((KekropPlainClassBuilder) ctx.editClass())
                .withMethod(
                        NestModels.intMethod(
                                ctx.currentClass(),
                                "callAdded",
                                true,
                                new MethodInvocationExpressionBuilder().withMethod(read).build()));
    }
}

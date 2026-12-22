package org.kekrop.engine.fixture.nest;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.modifier.KekropModifier;

/** Adds {@code final} to the member of the handled class and a method to the handled class itself. */
public final class SealMemberHandler implements Handler {

    public SealMemberHandler() {}

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        ctx.editNeighbor(ctx.currentClass().getQName() + "$Member")
                .withModifier(KekropModifier.FINAL);
        ((KekropPlainClassBuilder) ctx.editClass())
                .withMethod(
                        NestModels.intMethod(
                                ctx.currentClass(),
                                "added",
                                true,
                                new IntLiteralExpressionBuilder().withValue(1).build()));
    }
}

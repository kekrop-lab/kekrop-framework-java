package org.kekrop.engine.fixture.nest;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/** Removes the parameterless {@code doomed()} of the handled class. */
public final class RemoveDoomedHandler implements Handler {

    public RemoveDoomedHandler() {}

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        ((KekropPlainClassBuilder) ctx.editClass())
                .withoutMethod(NestModels.declared(ctx.currentClass(), "doomed"));
    }
}

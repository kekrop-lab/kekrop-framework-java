package org.kekrop.engine.fixture.nest;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;

/** Creates a class declaring {@link ClasspathOnlyHost}, whose class file the run does not have. */
public final class AddToClasspathOnlyHostHandler implements Handler {

    public AddToClasspathOnlyHostHandler() {}

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        ctx.createClass("org.kekrop.engine.fixture.nest.ClasspathOnlyHost$Added")
                .withDeclaringClass(
                        NestModels.stub("org.kekrop.engine.fixture.nest.ClasspathOnlyHost"));
    }
}

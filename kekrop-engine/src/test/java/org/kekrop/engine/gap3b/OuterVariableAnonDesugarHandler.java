package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * Adds to the triggering inner class {@code makeInterface()} and {@code makeClass()}, returning an anonymous
 * {@code Supplier<List<T>>} and {@code GenericSource<List<T>>}, where {@code T} belongs to the class around it.
 */
public final class OuterVariableAnonDesugarHandler implements Handler {

    public OuterVariableAnonDesugarHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropClass<?> outer = ctx.currentClass();
        KekropPlainClassBuilder edited = (KekropPlainClassBuilder) ctx.editClass();
        edited.withMethod(
                GenericSupertypeModels.factory(
                        outer,
                        "makeInterface",
                        "java.util.function.Supplier",
                        GenericSupertypeModels.listOf(GenericSupertypeModels.variable("T"))));
        edited.withMethod(
                GenericSupertypeModels.factory(
                        outer,
                        "makeClass",
                        GenericSource.class.getName(),
                        GenericSupertypeModels.listOf(GenericSupertypeModels.variable("T"))));
    }
}

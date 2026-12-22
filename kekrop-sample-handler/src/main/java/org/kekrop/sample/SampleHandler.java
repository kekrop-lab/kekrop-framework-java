package org.kekrop.sample;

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
 * The minimal test-support handler behind the {@code kekrop-maven-plugin} acceptance build. It owns
 * {@link Sample} and, on a matched class, adds one trivial public instance method built entirely as
 * <b>model AST</b> — {@code public int kekropSampleMarker() { return 1; }}.
 * <p>
 * Mutating the builder returned by {@link Context#editClass()} — adding the marker method below — is what
 * marks the class changed, so the engine writes it back at the end of the run. The acceptance sandbox then
 * asserts the rewritten class carries {@link #MARKER_METHOD}, proving the whole
 * discover&rarr;read&rarr;handle&rarr;write pipe ran under a real Maven build.
 * <p>
 * It is {@code public} with a public no-arg constructor so {@code ServiceLoader} can instantiate it from
 * the {@code META-INF/services/org.kekrop.engine.Handler} registration.
 */
public final class SampleHandler implements Handler {

    /** The name of the marker method this handler adds; the acceptance oracle asserts its presence. */
    public static final String MARKER_METHOD = "kekropSampleMarker";

    /** The constant the marker method returns; asserted by the acceptance oracle. */
    public static final int MARKER_VALUE = 1;

    public SampleHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return Sample.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Build "public int kekropSampleMarker() { return 1; }" as model AST, owned by the current
        // class.
        KekropPlainMethod marker =
                new KekropPlainMethodBuilder(
                                MARKER_METHOD,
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
                                                        .withValue(MARKER_VALUE)
                                                        .build())
                                        .build())
                        .build();

        // Narrow to the concrete builder to edit; withMethod() below is the mutation that marks the
        // class changed (requesting the builder alone no longer does).
        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(marker);
    }
}

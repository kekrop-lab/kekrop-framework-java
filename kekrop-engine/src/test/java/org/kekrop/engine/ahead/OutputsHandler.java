package org.kekrop.engine.ahead;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Creates one class, registers one resource and one build artifact. The class returns, and the resource
 * holds, the text of {@link #INPUT}.
 */
public final class OutputsHandler implements Handler {

    public static final String INPUT = "ahead/input.txt";

    public static final String RESOURCE = "ahead/output.txt";

    public static final String ARTIFACT = "ahead-artifact.txt";

    public static final String COMPANION_SUFFIX = "Generated";

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return OutputsTrigger.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        byte[] input = ctx.readResource(INPUT);
        if (input == null) {
            return;
        }
        KekropPlainClassBuilder companion =
                ctx.createClass(ctx.currentClass().getQName() + COMPANION_SUFFIX);
        companion.withMethod(
                new KekropPlainMethodBuilder(
                                "value",
                                new KekropReturnTypeBuilder(
                                                new KekropComplexTypeBuilder()
                                                        .withQName(String.class.getName())
                                                        .build())
                                        .build())
                        .withOwnClass(companion.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new StringLiteralExpressionBuilder()
                                                        .withValue(
                                                                new String(
                                                                        input,
                                                                        StandardCharsets.UTF_8))
                                                        .build())
                                        .build())
                        .build());
        ctx.registerResource(RESOURCE, input);
        ctx.registerBuildArtifact(ARTIFACT, input);
    }
}

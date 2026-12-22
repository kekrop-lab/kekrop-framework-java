package org.kekrop.maven.fixture.failedrun;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Produces only what the engine itself owns, each on request of an input file in the classes folder:
 * a created class returning the number in {@link #CLASS_INPUT}, and the resource {@link
 * #OUTPUT_RESOURCE} holding the text of {@link #RESOURCE_INPUT}. It also registers the build artifact of
 * {@link FailedRunHandler}, written after both, so a directory at its path fails the run once they are on
 * disk.
 */
public final class OutputsHandler implements Handler {

    /** Present: create the companion class returning this number. */
    public static final String CLASS_INPUT = "outputs/class-input.txt";

    /** Present: register the resource with this text. */
    public static final String RESOURCE_INPUT = "outputs/resource-input.txt";

    /** The registered resource. */
    public static final String OUTPUT_RESOURCE = "META-INF/failedrun/outputs.txt";

    /** The suffix of the created class's name. */
    public static final String COMPANION_SUFFIX = "Generated";

    public OutputsHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return OutputsTrigger.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        byte[] classInput = ctx.readResource(CLASS_INPUT);
        if (classInput != null) {
            KekropPlainClassBuilder companion =
                    ctx.createClass(ctx.currentClass().getQName() + COMPANION_SUFFIX);
            int value = Integer.parseInt(new String(classInput, StandardCharsets.UTF_8));
            companion.withMethod(
                    new KekropPlainMethodBuilder(
                                    "value",
                                    new KekropReturnTypeBuilder(
                                                    new KekropSimpleTypeBuilder()
                                                            .withType(SimpleTypeEnum.INT)
                                                            .build())
                                            .build())
                            .withOwnClass(companion.build())
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withModifier(KekropModifier.STATIC)
                            .withStatement(
                                    new ReturnStatementBuilder()
                                            .withExpression(
                                                    new IntLiteralExpressionBuilder()
                                                            .withValue(value)
                                                            .build())
                                            .build())
                            .build());
        }
        byte[] resourceInput = ctx.readResource(RESOURCE_INPUT);
        if (resourceInput != null) {
            ctx.registerResource(OUTPUT_RESOURCE, resourceInput);
        }
        ctx.registerBuildArtifact(FailedRunHandler.ARTIFACT, new byte[] {1});
    }
}

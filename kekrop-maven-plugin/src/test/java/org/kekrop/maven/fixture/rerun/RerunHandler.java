package org.kekrop.maven.fixture.rerun;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The test handler behind the rebuild-without-clean oracle. It reacts to {@link RerunTrigger} and works
 * from two "source" files the oracle puts into the compiled-output folder, so a changed source is a
 * changed file and the handler holds no state:
 * <ul>
 *   <li>{@link #CLASS_INPUT} holds an integer; the created companion class
 *       {@code <Handled>Generated} returns it from {@code public static int value()};</li>
 *   <li>{@link #RESOURCE_INPUT} holds a text; it is registered as the resource {@link #OUTPUT_RESOURCE};</li>
 *   <li>the handled class itself gets the marker method {@link #EDIT_METHOD}, a rewrite of an existing
 *       class that stays with the pristine store.</li>
 * </ul>
 */
public final class RerunHandler implements Handler {

    /** The compiled-output-relative file the companion class's value is read from. */
    public static final String CLASS_INPUT = "rerun/class-input.txt";

    /** The compiled-output-relative file the registered resource's text is read from. */
    public static final String RESOURCE_INPUT = "rerun/resource-input.txt";

    /** The compiled-output-relative path of the registered resource. */
    public static final String OUTPUT_RESOURCE = "META-INF/kekrop/rerun/output.txt";

    /** The suffix of the created companion class's qualified name. */
    public static final String COMPANION_SUFFIX = "Generated";

    /** The method of the companion class that returns the value read from {@link #CLASS_INPUT}. */
    public static final String VALUE_METHOD = "value";

    /** The marker method added to the handled class. */
    public static final String EDIT_METHOD = "rerunEdited";

    public RerunHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return RerunTrigger.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        int value = Integer.parseInt(readInput(ctx, CLASS_INPUT));
        String resourceText = readInput(ctx, RESOURCE_INPUT);

        KekropPlainClassBuilder companion =
                ctx.createClass(ctx.currentClass().getQName() + COMPANION_SUFFIX);
        companion.withMethod(
                intMethod(VALUE_METHOD, companion.build(), value, KekropModifier.STATIC));

        ctx.registerResource(OUTPUT_RESOURCE, resourceText.getBytes(StandardCharsets.UTF_8));

        ((KekropPlainClassBuilder) ctx.editClass())
                .withMethod(intMethod(EDIT_METHOD, ctx.currentClass(), 1, null));
    }

    @NotNull
    private static String readInput(@NotNull Context ctx, @NotNull String path) {
        byte[] bytes = ctx.readResource(path);
        if (bytes == null) {
            throw new IllegalStateException("the oracle did not provide the input " + path);
        }
        return new String(bytes, StandardCharsets.UTF_8).trim();
    }

    @NotNull
    private static KekropPlainMethod intMethod(
            @NotNull String name,
            @NotNull KekropClass<?> owner,
            int value,
            @Nullable KekropModifier modifier) {
        KekropPlainMethodBuilder method =
                new KekropPlainMethodBuilder(
                                name,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(owner)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(value)
                                                        .build())
                                        .build());
        if (modifier != null) {
            method.withModifier(modifier);
        }
        return method.build();
    }
}

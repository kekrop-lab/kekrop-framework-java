package org.kekrop.engine.runcomplete;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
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
 * The {@code runComplete} write-back end-to-end oracle: from inside {@link
 * #runComplete(Context)} — never {@link #handle(Context)}, which this scenario's {@code classesDir} never
 * triggers (no class carries {@link FeatureA}) — this handler both registers a non-class resource
 * ({@link Context#registerResource(String, byte[])}) and creates a brand-new class
 * from scratch ({@link Context#createClass(String)}, new-class precedent, mirroring
 * {@code org.kekrop.engine.e7.NewClassHandler}'s own shape). Both must be materialized at the SAME
 * end-of-run write-back point as everything else — proving {@code runComplete} shares that write-back path,
 * not a second one of its own.
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it.
 */
public final class RunCompleteWritesHandler implements Handler {

    @NotNull public static final String RESOURCE_PATH = "META-INF/kekrop/run-complete-resource.txt";

    public static final byte @NotNull [] CONTENT =
            "hello from runComplete".getBytes(StandardCharsets.UTF_8);

    @NotNull
    public static final String GENERATED_QNAME =
            "org.kekrop.engine.runcomplete.RunCompleteGenerated";

    @NotNull public static final String METHOD_NAME = "generated";

    public static final int VALUE = 533;

    public RunCompleteWritesHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        // Never reached — see this class's own Javadoc.
    }

    @Override
    public void runComplete(@NotNull Context ctx) {
        ctx.registerResource(RESOURCE_PATH, CONTENT);

        KekropPlainClassBuilder builder = ctx.createClass(GENERATED_QNAME);
        KekropPlainMethod method =
                new KekropPlainMethodBuilder(
                                METHOD_NAME,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(builder.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new IntLiteralExpressionBuilder()
                                                        .withValue(VALUE)
                                                        .build())
                                        .build())
                        .build();
        builder.withMethod(method);
    }
}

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
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * The test-support handler behind the {@code unclean-rerun-create-class} acceptance sandbox. It
 * owns {@link SampleCreate} and, on a matched class, creates a brand-new <b>companion</b> class from
 * scratch through {@link Context#createClass(String)} — mirroring the real-world shape
 * {@code kekrop-database-handler}'s {@code TableHandler} follows for its generated
 * {@code <Entity>KekropAccess}/{@code <Entity>KekropRegistrar} shells (one handler-derived companion class
 * per handled class), rather than editing the handled class itself.
 * <p>
 * The companion's qualified name is derived from the handled class's own qualified name
 * ({@code <Handled>KekropSampleCreated}), so a second {@code generate} pass over the SAME handled class
 * derives the SAME companion qName again — the exact on-disk collision {@code ClassWorld.createClass}
 * otherwise rejects unconditionally on an unclean re-run, since the companion is a
 * from-scratch artifact {@code kekrop-maven-plugin}'s own {@code PristineStore} never protects
 * (it has no compiler-original bytes to restore).
 * <p>
 * Public with a public no-arg constructor so {@code ServiceLoader} can instantiate it from the
 * {@code META-INF/services/org.kekrop.engine.Handler} registration (a second line, alongside
 * {@link SampleHandler}'s own — two handlers, each owning its own annotation exclusively).
 */
public final class SampleCreateHandler implements Handler {

    /** The suffix appended to the handled class's own qualified name to derive the companion's. */
    public static final String COMPANION_SUFFIX = "KekropSampleCreated";

    /** The name of the method built on the companion class; the acceptance oracle asserts its presence. */
    public static final String MARKER_METHOD = "kekropSampleCreatedMarker";

    /** The constant the companion's marker method returns; asserted by the acceptance oracle. */
    public static final int MARKER_VALUE = 2;

    public SampleCreateHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return SampleCreate.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        String companionQName = ctx.currentClass().getQName() + COMPANION_SUFFIX;

        // Create the brand-new companion class from scratch; the returned builder IS its builder.
        KekropPlainClassBuilder builder = ctx.createClass(companionQName);

        // Build "public static int kekropSampleCreatedMarker() { return 2; }" as model AST,
        // entirely owned
        // by the new companion class.
        KekropPlainMethod marker =
                new KekropPlainMethodBuilder(
                                MARKER_METHOD,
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
                                                        .withValue(MARKER_VALUE)
                                                        .build())
                                        .build())
                        .build();

        builder.withMethod(marker);
    }
}

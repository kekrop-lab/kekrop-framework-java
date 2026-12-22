package org.kekrop.maven.fixture.failedrun;

import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * The test handler behind the failed-run oracle. For every annotated class it
 * <ul>
 *   <li>adds a method {@code woven<n>}, {@code n} being the number of such methods the class already
 *       has, so a class processed twice silently differs from a class processed once;</li>
 *   <li>creates a companion class in the sub-package {@link #GENERATED_PACKAGE}, so a regular file at
 *       that package's folder makes the write of the companion fail after the annotated class is
 *       written;</li>
 *   <li>registers the build artifact {@link #ARTIFACT}, written after every class, so a directory at its
 *       path makes the run fail after all classes are written.</li>
 * </ul>
 */
public final class FailedRunHandler implements Handler {

    /** The sub-package of the companion classes. */
    public static final String GENERATED_PACKAGE = "generated";

    /** The build artifact, relative to the {@code kekrop} folder beside the classes folder. */
    public static final String ARTIFACT = "failedrun/report.txt";

    /** The prefix of the method added to each annotated class. */
    public static final String EDIT_PREFIX = "woven";

    public FailedRunHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FailedRunTrigger.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        KekropClass<?> current = ctx.currentClass();
        String qName = current.getQName();
        int lastDot = qName.lastIndexOf('.');
        KekropPlainClassBuilder companion =
                ctx.createClass(
                        qName.substring(0, lastDot)
                                + "."
                                + GENERATED_PACKAGE
                                + "."
                                + qName.substring(lastDot + 1)
                                + "Companion");
        companion.withMethod(killPointFactory(companion.build()));

        ctx.registerBuildArtifact(ARTIFACT, qName.getBytes(StandardCharsets.UTF_8));

        int applied = 0;
        for (var method : current.getDeclaredMethods()) {
            if (method instanceof KekropPlainMethod plain
                    && plain.getName().startsWith(EDIT_PREFIX)) {
                applied++;
            }
        }
        ((KekropPlainClassBuilder) ctx.editClass())
                .withMethod(marker(EDIT_PREFIX + applied, current));
    }

    @NotNull
    private static KekropPlainMethod killPointFactory(@NotNull KekropClass<?> owner) {
        KekropComplexType killPoint =
                new KekropComplexTypeBuilder().withQName(KillPoint.class.getName()).build();
        return new KekropPlainMethodBuilder(
                        "create", new KekropReturnTypeBuilder(killPoint).build())
                .withOwnClass(owner)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new NewExpressionBuilder().withType(killPoint).build())
                                .build())
                .build();
    }

    @NotNull
    private static KekropPlainMethod marker(@NotNull String name, @NotNull KekropClass<?> owner) {
        KekropComplexType string =
                new KekropComplexTypeBuilder().withQName(String.class.getName()).build();
        return new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(string).build())
                .withOwnClass(owner)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC)
                .withStatement(
                        new ReturnStatementBuilder()
                                .withExpression(
                                        new StringLiteralExpressionBuilder()
                                                .withValue(name)
                                                .build())
                                .build())
                .build();
    }
}

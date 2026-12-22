package org.kekrop.engine.fixture.nest;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/** Model fragments shared by the nest fixture handlers. */
final class NestModels {

    private NestModels() {}

    @NotNull
    static KekropClass<?> stub(@NotNull String qName) {
        return new KekropPlainClassBuilder(qName).withAccessLevel(AccessLevel.PUBLIC).build();
    }

    /** {@code public [static] int <name>() { return <result>; }} on {@code owner}. */
    @NotNull
    static KekropPlainMethod intMethod(
            @NotNull KekropClass<?> owner,
            @NotNull String name,
            boolean isStatic,
            @NotNull KekropExpression result) {
        KekropPlainMethodBuilder builder =
                new KekropPlainMethodBuilder(
                                name,
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(owner)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new ReturnStatementBuilder().withExpression(result).build());
        if (isStatic) {
            builder.withModifier(KekropModifier.STATIC);
        }
        return builder.build();
    }

    /** The declared method of {@code owner} with that name and no parameters. */
    @NotNull
    static KekropPlainMethod declared(@NotNull KekropClass<?> owner, @NotNull String name) {
        for (Object method : owner.getDeclaredMethods()) {
            if (method instanceof KekropPlainMethod plain
                    && plain.getName().equals(name)
                    && plain.getParameterList().isEmpty()) {
                return plain;
            }
        }
        throw new IllegalStateException(
                "test fixture invariant: no method '" + name + "' on " + owner.getQName());
    }
}

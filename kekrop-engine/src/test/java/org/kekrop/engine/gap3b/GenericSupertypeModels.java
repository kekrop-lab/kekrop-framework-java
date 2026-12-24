package org.kekrop.engine.gap3b;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/** The model pieces shared by the handlers that generate an anonymous class of a generic supertype. */
final class GenericSupertypeModels {

    /** What {@code get()} returns when its declared type is not a type variable. */
    @NotNull static final String PRODUCED = "produced";

    private GenericSupertypeModels() {}

    /**
     * A method {@code name()} returning {@code new supertype<argument>(){ public Object get() }}: the body names no
     * type variable, so only the supertype does.
     */
    @NotNull
    static KekropPlainMethod factory(
            @NotNull KekropClass<?> outer,
            @NotNull String name,
            @NotNull String supertype,
            @NotNull KekropType argument) {
        KekropPlainClassBuilder body = body();
        body.withMethod(get(body, complex("java.lang.Object"), produced()));
        return new KekropPlainMethodBuilder(
                        name, new KekropReturnTypeBuilder(complex(supertype)).build())
                .withOwnClass(outer)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(returning(creation(supertype, argument, body)))
                .build();
    }

    @NotNull
    static KekropPlainClassBuilder body() {
        return new KekropPlainClassBuilder()
                .withQName("org.kekrop.engine.gap3b.AnonymousBodyPlaceholder");
    }

    /** A public {@code get()} of {@code returnType} returning {@code result}, or null without one. */
    @NotNull
    static KekropPlainMethod get(
            @NotNull KekropPlainClassBuilder body,
            @NotNull KekropType returnType,
            @Nullable KekropExpression result) {
        return new KekropPlainMethodBuilder("get", new KekropReturnTypeBuilder(returnType).build())
                .withOwnClass(body.build())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(
                        returning(result == null ? new NullExpressionBuilder().build() : result))
                .build();
    }

    @NotNull
    static KekropExpression produced() {
        return new StringLiteralExpressionBuilder().withValue(PRODUCED).build();
    }

    @NotNull
    static KekropExpression creation(
            @NotNull String supertype,
            @Nullable KekropType argument,
            @NotNull KekropPlainClassBuilder body) {
        return new NewExpressionBuilder()
                .withType(argument == null ? complex(supertype) : generic(supertype, argument))
                .withBody(body.build())
                .build();
    }

    @NotNull
    static ReturnStatement returning(@NotNull KekropExpression expression) {
        return new ReturnStatementBuilder().withExpression(expression).build();
    }

    @NotNull
    static KekropType variable(@NotNull String name) {
        return new KekropTypeVariableBuilder()
                .withParameter(new KekropTypeParameterBuilder(name).build())
                .build();
    }

    @NotNull
    static KekropComplexType listOf(@NotNull KekropType argument) {
        return generic("java.util.List", argument);
    }

    @NotNull
    static KekropComplexType complex(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    @NotNull
    private static KekropComplexType generic(@NotNull String qName, @NotNull KekropType argument) {
        return new KekropComplexTypeBuilder()
                .withQName(qName)
                .withArgumentList(
                        KekropTypeArgumentList.of(new KekropTypeArgumentBuilder(argument).build()))
                .build();
    }
}

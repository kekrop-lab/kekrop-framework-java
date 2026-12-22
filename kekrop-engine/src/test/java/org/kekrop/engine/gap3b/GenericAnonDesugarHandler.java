package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Creates four classes whose {@code static make(T v)} returns an anonymous {@code IntProducer} naming {@code T}:
 * {@code T} of the class or of the method, unbounded or bounded by {@code Number}. The body captures {@code v},
 * returns it from {@code T held()} and takes it in {@code T pick(T)}.
 */
public final class GenericAnonDesugarHandler implements Handler {

    /** The four outer classes, by where {@code T} is declared and its bound. */
    @NotNull public static final String CLASS_FREE = "org.kekrop.engine.gap3b.GenericClassFree";

    @NotNull public static final String CLASS_BOUND = "org.kekrop.engine.gap3b.GenericClassBound";

    @NotNull public static final String METHOD_FREE = "org.kekrop.engine.gap3b.GenericMethodFree";

    @NotNull public static final String METHOD_BOUND = "org.kekrop.engine.gap3b.GenericMethodBound";

    public GenericAnonDesugarHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        create(ctx, CLASS_FREE, true, null);
        create(ctx, CLASS_BOUND, true, "java.lang.Number");
        create(ctx, METHOD_FREE, false, null);
        create(ctx, METHOD_BOUND, false, "java.lang.Number");
    }

    private static void create(
            @NotNull Context ctx, @NotNull String qName, boolean onClass, @Nullable String bound) {
        KekropTypeParameterBuilder parameter = new KekropTypeParameterBuilder("T");
        if (bound != null) {
            parameter.withBound(new KekropTypeArgumentBuilder(complex(bound)).build());
        }
        KekropTypeParameter declared = parameter.build();
        KekropType t =
                new KekropTypeVariableBuilder()
                        .withParameter(new KekropTypeParameterBuilder("T").build())
                        .build();
        KekropPlainClassBuilder outer = ctx.createClass(qName);
        if (onClass) {
            outer.withTypeParameter(declared);
        }
        KekropMethodParameter v = new KekropMethodParameterBuilder("v", t).build();
        KekropPlainClassBuilder body =
                new KekropPlainClassBuilder()
                        .withQName("org.kekrop.engine.gap3b.AnonymousBodyPlaceholder");
        body.withMethod(
                new KekropPlainMethodBuilder("held", new KekropReturnTypeBuilder(t).build())
                        .withOwnClass(body.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returning(v))
                        .build());
        KekropMethodParameter other = new KekropMethodParameterBuilder("other", t).build();
        body.withMethod(
                new KekropPlainMethodBuilder("pick", new KekropReturnTypeBuilder(t).build())
                        .withOwnClass(body.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withParameter(other)
                        .withStatement(returning(other))
                        .build());
        KekropPlainMethodBuilder make =
                new KekropPlainMethodBuilder(
                                "make",
                                new KekropReturnTypeBuilder(
                                                complex("org.kekrop.engine.gap3a.IntProducer"))
                                        .build())
                        .withOwnClass(outer.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(v)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(
                                                                complex(
                                                                        "org.kekrop.engine.gap3a.IntProducer"))
                                                        .withBody(body.build())
                                                        .build())
                                        .build());
        if (!onClass) {
            make.withTypeParameter(declared);
        }
        outer.withMethod(make.build());
    }

    @NotNull
    private static org.kekrop.model.ast.statement.return_.ReturnStatement returning(
            @NotNull KekropMethodParameter parameter) {
        return new ReturnStatementBuilder()
                .withExpression(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(parameter)
                                .build())
                .build();
    }

    @NotNull
    private static KekropComplexType complex(@NotNull String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }
}

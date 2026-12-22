package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType.BoundType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Creates two classes whose {@code static make(Object v)} returns an anonymous {@code Supplier<List<?>>}: one in a
 * class declaring {@code <T, U>}, one in a method declaring them. The body names {@code ?} in a field (plain, nested,
 * in an array), in method signatures and in a method type parameter's bound. {@code T} is named only as
 * {@code ? extends T} and {@code U} only as {@code ? super U}. The desugar takes the supertype without its arguments.
 */
public final class UnboundedWildcardAnonDesugarHandler implements Handler {

    @NotNull public static final String IN_CLASS = "org.kekrop.engine.gap3b.WildcardInGenericClass";

    @NotNull
    public static final String IN_METHOD = "org.kekrop.engine.gap3b.WildcardInGenericMethod";

    public UnboundedWildcardAnonDesugarHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        create(ctx, IN_CLASS, true);
        create(ctx, IN_METHOD, false);
    }

    private static void create(@NotNull Context ctx, @NotNull String qName, boolean onClass) {
        KekropPlainClassBuilder outer = ctx.createClass(qName);
        KekropComplexType anyList = complex("java.util.List", unbounded());
        KekropType anyListArray = new KekropArrayTypeBuilder().withType(anyList).build();
        KekropComplexType supplier = complex("java.util.function.Supplier", anyList);

        KekropPlainClassBuilder body =
                new KekropPlainClassBuilder()
                        .withQName("org.kekrop.engine.gap3b.AnonymousBodyPlaceholder");
        field(body, "plain", anyList);
        field(body, "nested", complex("java.util.Map", complex("java.lang.String"), anyList));
        field(body, "array", anyListArray);
        field(body, "upper", complex("java.util.List", bounded(BoundType.EXTENDS, "T")));
        field(body, "lower", complex("java.util.List", bounded(BoundType.SUPER, "U")));

        KekropMethodParameter v =
                new KekropMethodParameterBuilder("v", complex("java.lang.Object")).build();
        body.withMethod(
                new KekropPlainMethodBuilder(
                                "get",
                                new KekropReturnTypeBuilder(complex("java.lang.Object")).build())
                        .withOwnClass(body.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(returning(v))
                        .build());
        body.withMethod(echo(body, "echo", anyList).build());
        body.withMethod(echo(body, "echoArray", anyListArray).build());

        KekropTypeParameterBuilder r = new KekropTypeParameterBuilder("R");
        r.withBound(
                new KekropTypeArgumentBuilder(complex("java.lang.Comparable", unbounded()))
                        .build());
        KekropType ofR = new KekropTypeVariableBuilder().withParameter(r.build()).build();
        body.withMethod(echo(body, "echoOwn", ofR).withTypeParameter(r.build()).build());

        KekropPlainMethodBuilder make =
                new KekropPlainMethodBuilder("make", new KekropReturnTypeBuilder(supplier).build())
                        .withOwnClass(outer.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(v)
                        .withStatement(
                                new ReturnStatementBuilder()
                                        .withExpression(
                                                new NewExpressionBuilder()
                                                        .withType(supplier)
                                                        .withBody(body.build())
                                                        .build())
                                        .build());
        for (String name : new String[] {"T", "U"}) {
            if (onClass) {
                outer.withTypeParameter(new KekropTypeParameterBuilder(name).build());
            } else {
                make.withTypeParameter(new KekropTypeParameterBuilder(name).build());
            }
        }
        outer.withMethod(make.build());
    }

    private static void field(
            @NotNull KekropPlainClassBuilder body, @NotNull String name, @NotNull KekropType type) {
        body.withField(new KekropClassFieldBuilder(name, type).build());
    }

    /** A method returning its only parameter, both of {@code type}. */
    @NotNull
    private static KekropPlainMethodBuilder echo(
            @NotNull KekropPlainClassBuilder body, @NotNull String name, @NotNull KekropType type) {
        KekropMethodParameter value = new KekropMethodParameterBuilder("value", type).build();
        return new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(type).build())
                .withOwnClass(body.build())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withParameter(value)
                .withStatement(returning(value));
    }

    @NotNull
    private static ReturnStatement returning(@NotNull KekropMethodParameter parameter) {
        return new ReturnStatementBuilder()
                .withExpression(
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(parameter)
                                .build())
                .build();
    }

    @NotNull
    private static KekropType unbounded() {
        return new KekropWildcardTypeBuilder().build();
    }

    @NotNull
    private static KekropType bounded(@NotNull BoundType kind, @NotNull String variable) {
        KekropType bound =
                new KekropTypeVariableBuilder()
                        .withParameter(new KekropTypeParameterBuilder(variable).build())
                        .build();
        return new KekropWildcardTypeBuilder()
                .withBoundType(kind)
                .withBound(new KekropTypeArgumentBuilder(bound).build())
                .build();
    }

    @NotNull
    private static KekropComplexType complex(@NotNull String qName, KekropType... arguments) {
        KekropTypeArgumentList list = KekropTypeArgumentList.of();
        for (KekropType argument : arguments) {
            list.add(new KekropTypeArgumentBuilder(argument).build());
        }
        return new KekropComplexTypeBuilder().withQName(qName).withArgumentList(list).build();
    }
}

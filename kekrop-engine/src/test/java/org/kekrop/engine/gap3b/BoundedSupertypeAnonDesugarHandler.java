package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Creates classes whose {@code static make(V v)} returns an anonymous class naming a bounded {@code V} of the class
 * or of the method: a {@code Supplier<E>} that captures {@code v} with {@code E extends Number}, a
 * {@code Comparator<T>} with {@code T extends Comparable<T>}, and an {@code IntProducer} that passes a captured
 * {@code E extends Number} on to a method that wants a {@code Number}.
 */
public final class BoundedSupertypeAnonDesugarHandler implements Handler {

    @NotNull private static final String PACKAGE = "org.kekrop.engine.gap3b.";

    @NotNull public static final String SUPPLIER_CLASS = PACKAGE + "SupplierOfClassVariable";

    @NotNull public static final String SUPPLIER_METHOD = PACKAGE + "SupplierOfMethodVariable";

    @NotNull
    public static final String FREE_SUPPLIER_CLASS = PACKAGE + "SupplierOfFreeClassVariable";

    @NotNull
    public static final String FREE_SUPPLIER_METHOD = PACKAGE + "SupplierOfFreeMethodVariable";

    @NotNull public static final String NULL_SUPPLIER_CLASS = PACKAGE + "NullOfClassVariable";

    @NotNull public static final String NULL_SUPPLIER_METHOD = PACKAGE + "NullOfMethodVariable";

    @NotNull public static final String COMPARATOR_CLASS = PACKAGE + "ComparatorOfClassVariable";

    @NotNull public static final String COMPARATOR_METHOD = PACKAGE + "ComparatorOfMethodVariable";

    @NotNull public static final String PASSING_CLASS = PACKAGE + "PassingClassVariable";

    @NotNull public static final String PASSING_METHOD = PACKAGE + "PassingMethodVariable";

    public BoundedSupertypeAnonDesugarHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        for (boolean onClass : new boolean[] {true, false}) {
            supplier(
                    ctx,
                    onClass ? SUPPLIER_CLASS : SUPPLIER_METHOD,
                    onClass,
                    boundedByNumber(),
                    true);
            supplier(
                    ctx,
                    onClass ? FREE_SUPPLIER_CLASS : FREE_SUPPLIER_METHOD,
                    onClass,
                    new KekropTypeParameterBuilder("E").build(),
                    true);
            supplier(
                    ctx,
                    onClass ? NULL_SUPPLIER_CLASS : NULL_SUPPLIER_METHOD,
                    onClass,
                    boundedByNumber(),
                    false);
            comparator(ctx, onClass ? COMPARATOR_CLASS : COMPARATOR_METHOD, onClass);
            passing(ctx, onClass ? PASSING_CLASS : PASSING_METHOD, onClass);
        }
    }

    /** A {@code Supplier<E>} with a body field of type {@code E}, returning the captured {@code v} or null. */
    private static void supplier(
            @NotNull Context ctx,
            @NotNull String qName,
            boolean onClass,
            @NotNull KekropTypeParameter declared,
            boolean captures) {
        KekropType e = variable("E");
        KekropMethodParameter v = new KekropMethodParameterBuilder("v", e).build();
        KekropPlainClassBuilder body = body();
        body.withField(new KekropClassFieldBuilder("kept", e).build());
        KekropExpression result = captures ? reference(v) : new NullExpressionBuilder().build();
        body.withMethod(method("get", e, body).withStatement(returning(result)).build());
        create(ctx, qName, onClass, declared, "java.util.function.Supplier", e, v, body);
    }

    private static void comparator(@NotNull Context ctx, @NotNull String qName, boolean onClass) {
        KekropType t = variable("T");
        KekropTypeParameter declared =
                new KekropTypeParameterBuilder("T")
                        .withBound(
                                new KekropTypeArgumentBuilder(generic("java.lang.Comparable", t))
                                        .build())
                        .build();
        KekropMethodParameter v = new KekropMethodParameterBuilder("v", t).build();
        KekropPlainClassBuilder body = body();
        body.withMethod(
                method(
                                "compare",
                                new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build(),
                                body)
                        .withParameter(new KekropMethodParameterBuilder("a", t).build())
                        .withParameter(new KekropMethodParameterBuilder("b", t).build())
                        .withStatement(
                                returning(new IntLiteralExpressionBuilder().withValue(7).build()))
                        .build());
        create(ctx, qName, onClass, declared, "java.util.Comparator", t, v, body);
    }

    private static void passing(@NotNull Context ctx, @NotNull String qName, boolean onClass) {
        KekropType e = variable("E");
        KekropType result = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
        KekropMethodParameter v = new KekropMethodParameterBuilder("v", e).build();
        KekropPlainClassBuilder body = body();
        KekropLocalVariable number =
                new KekropLocalVariableBuilder("number", complex("java.lang.Number")).build();
        KekropExpression taken =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(complex(NumberSink.class.getName()))
                        .withMethodName("take")
                        .withParameterType(complex("java.lang.Number"))
                        .withReturnType(new KekropReturnTypeBuilder(result).build())
                        .withArgument(
                                new LocalVariableReferenceExpressionBuilder()
                                        .withLocalVariable(number)
                                        .build())
                        .build();
        // The capture desugar rewrites no capture inside a call, so the captured value goes through
        // a local.
        body.withMethod(
                method("produce", result, body)
                        .withStatement(
                                new VariableDefinitionStatementBuilder()
                                        .withLocalVariable(number)
                                        .withInitializer(reference(v))
                                        .build())
                        .withStatement(returning(taken))
                        .build());
        create(
                ctx,
                qName,
                onClass,
                boundedByNumber(),
                "org.kekrop.engine.gap3a.IntProducer",
                null,
                v,
                body);
    }

    private static void create(
            @NotNull Context ctx,
            @NotNull String qName,
            boolean onClass,
            @NotNull KekropTypeParameter declared,
            @NotNull String supertype,
            KekropType argument,
            @NotNull KekropMethodParameter v,
            @NotNull KekropPlainClassBuilder body) {
        KekropPlainClassBuilder outer = ctx.createClass(qName);
        if (onClass) {
            outer.withTypeParameter(declared);
        }
        KekropComplexType created =
                argument == null ? complex(supertype) : generic(supertype, argument);
        KekropPlainMethodBuilder make =
                new KekropPlainMethodBuilder(
                                "make", new KekropReturnTypeBuilder(complex(supertype)).build())
                        .withOwnClass(outer.build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withParameter(v)
                        .withStatement(
                                returning(
                                        new NewExpressionBuilder()
                                                .withType(created)
                                                .withBody(body.build())
                                                .build()));
        if (!onClass) {
            make.withTypeParameter(declared);
        }
        outer.withMethod(make.build());
    }

    @NotNull
    private static KekropTypeParameter boundedByNumber() {
        return new KekropTypeParameterBuilder("E")
                .withBound(new KekropTypeArgumentBuilder(complex("java.lang.Number")).build())
                .build();
    }

    @NotNull
    private static KekropPlainClassBuilder body() {
        return new KekropPlainClassBuilder().withQName(PACKAGE + "AnonymousBodyPlaceholder");
    }

    @NotNull
    private static KekropPlainMethodBuilder method(
            @NotNull String name,
            @NotNull KekropType returnType,
            @NotNull KekropPlainClassBuilder body) {
        return new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(returnType).build())
                .withOwnClass(body.build())
                .withAccessLevel(AccessLevel.PUBLIC);
    }

    @NotNull
    private static org.kekrop.model.ast.statement.return_.ReturnStatement returning(
            @NotNull KekropExpression expression) {
        return new ReturnStatementBuilder().withExpression(expression).build();
    }

    @NotNull
    private static KekropExpression reference(@NotNull KekropMethodParameter parameter) {
        return new MethodParameterReferenceExpressionBuilder()
                .withMethodParameter(parameter)
                .build();
    }

    @NotNull
    private static KekropType variable(@NotNull String name) {
        return new KekropTypeVariableBuilder()
                .withParameter(new KekropTypeParameterBuilder(name).build())
                .build();
    }

    @NotNull
    private static KekropComplexType complex(@NotNull String qName) {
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

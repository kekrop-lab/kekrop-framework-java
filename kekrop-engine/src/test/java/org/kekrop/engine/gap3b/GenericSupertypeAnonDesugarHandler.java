package org.kekrop.engine.gap3b;

import java.lang.annotation.Annotation;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.e4.FeatureA;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Creates one outer class per combination of supertype kind, argument shape, the declaration of {@code E} and its
 * bound, each with a {@code static make()} returning an anonymous {@code Supplier} or {@code GenericSource}. Only
 * the direct {@code E} argument is also named by the body, as the return type of {@code get()}; in every other shape
 * the supertype alone names it. Also creates the raw and non-generic supertypes and two capturing bodies.
 */
public final class GenericSupertypeAnonDesugarHandler implements Handler {

    /** The supertype of the anonymous class. */
    public enum Supertype {
        INTERFACE("java.util.function.Supplier"),
        CLASS("org.kekrop.engine.gap3b.GenericSource");

        @NotNull private final String qName;

        Supertype(@NotNull String qName) {
            this.qName = qName;
        }

        @NotNull
        public String qName() {
            return qName;
        }
    }

    /** The type argument of the supertype. */
    public enum Argument {
        VARIABLE,
        NESTED,
        WILDCARD,
        ARRAY,
        CONCRETE
    }

    /** Where {@code E} is declared and how it is bounded. */
    public enum Declaration {
        CLASS_FREE(true, false),
        CLASS_BOUND(true, true),
        METHOD_FREE(false, false),
        METHOD_BOUND(false, true);

        private final boolean onClass;
        private final boolean bounded;

        Declaration(boolean onClass, boolean bounded) {
            this.onClass = onClass;
            this.bounded = bounded;
        }
    }

    /** A supertype written without arguments: raw or not generic. */
    public enum Bare {
        RAW_INTERFACE("java.util.function.Supplier"),
        RAW_CLASS("org.kekrop.engine.gap3b.GenericSource"),
        PLAIN_INTERFACE("org.kekrop.engine.gap3a.IntProducer"),
        PLAIN_CLASS("org.kekrop.engine.gap3b.PlainSource");

        @NotNull private final String qName;

        Bare(@NotNull String qName) {
            this.qName = qName;
        }

        @NotNull
        public String qName() {
            return qName;
        }
    }

    @NotNull private static final String PACKAGE = "org.kekrop.engine.gap3b.";

    public GenericSupertypeAnonDesugarHandler() {
        // ServiceLoader requires an accessible public no-arg constructor.
    }

    @NotNull
    public static String outer(
            @NotNull Supertype supertype,
            @NotNull Argument argument,
            @NotNull Declaration declaration) {
        return PACKAGE + "Generic_" + supertype + "_" + argument + "_" + declaration;
    }

    @NotNull
    public static String outer(@NotNull Bare bare) {
        return PACKAGE + "Bare_" + bare;
    }

    @NotNull
    public static String capturing(@NotNull Supertype supertype) {
        return PACKAGE + "Capturing_" + supertype;
    }

    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return FeatureA.class;
    }

    @Override
    public void handle(@NotNull Context ctx) {
        for (Supertype supertype : Supertype.values()) {
            for (Argument argument : Argument.values()) {
                for (Declaration declaration : Declaration.values()) {
                    generic(ctx, supertype, argument, declaration);
                }
            }
            capture(ctx, supertype);
        }
        for (Bare bare : Bare.values()) {
            bare(ctx, bare);
        }
    }

    private static void generic(
            @NotNull Context ctx,
            @NotNull Supertype supertype,
            @NotNull Argument argument,
            @NotNull Declaration declaration) {
        KekropType e = GenericSupertypeModels.variable("E");
        KekropPlainClassBuilder body = GenericSupertypeModels.body();
        body.withMethod(
                argument == Argument.VARIABLE
                        ? GenericSupertypeModels.get(body, e, null)
                        : GenericSupertypeModels.get(
                                body,
                                GenericSupertypeModels.complex("java.lang.Object"),
                                GenericSupertypeModels.produced()));
        KekropPlainClassBuilder outer = ctx.createClass(outer(supertype, argument, declaration));
        KekropTypeParameter declared = parameter(declaration.bounded);
        if (declaration.onClass) {
            outer.withTypeParameter(declared);
        }
        KekropPlainMethodBuilder make =
                make(outer, supertype.qName())
                        .withStatement(
                                GenericSupertypeModels.returning(
                                        GenericSupertypeModels.creation(
                                                supertype.qName(), argument(argument, e), body)));
        if (!declaration.onClass) {
            make.withTypeParameter(declared);
        }
        outer.withMethod(make.build());
    }

    private static void capture(@NotNull Context ctx, @NotNull Supertype supertype) {
        KekropType e = GenericSupertypeModels.variable("E");
        KekropMethodParameter v = new KekropMethodParameterBuilder("v", e).build();
        KekropPlainClassBuilder body = GenericSupertypeModels.body();
        body.withMethod(
                GenericSupertypeModels.get(
                        body,
                        e,
                        new MethodParameterReferenceExpressionBuilder()
                                .withMethodParameter(v)
                                .build()));
        KekropPlainClassBuilder outer = ctx.createClass(capturing(supertype));
        outer.withMethod(
                make(outer, supertype.qName())
                        .withTypeParameter(parameter(false))
                        .withParameter(v)
                        .withStatement(
                                GenericSupertypeModels.returning(
                                        GenericSupertypeModels.creation(
                                                supertype.qName(), e, body)))
                        .build());
    }

    /** The outer method declares {@code E}, which the anonymous class does not name. */
    private static void bare(@NotNull Context ctx, @NotNull Bare bare) {
        KekropPlainClassBuilder body = GenericSupertypeModels.body();
        if (bare == Bare.PLAIN_INTERFACE) {
            KekropType result = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
            body.withMethod(
                    new KekropPlainMethodBuilder(
                                    "produce", new KekropReturnTypeBuilder(result).build())
                            .withOwnClass(body.build())
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withStatement(
                                    GenericSupertypeModels.returning(
                                            new IntLiteralExpressionBuilder().withValue(7).build()))
                            .build());
        } else {
            body.withMethod(
                    GenericSupertypeModels.get(
                            body,
                            GenericSupertypeModels.complex("java.lang.Object"),
                            GenericSupertypeModels.produced()));
        }
        KekropPlainClassBuilder outer = ctx.createClass(outer(bare));
        outer.withMethod(
                make(outer, bare.qName())
                        .withTypeParameter(parameter(false))
                        .withStatement(
                                GenericSupertypeModels.returning(
                                        GenericSupertypeModels.creation(bare.qName(), null, body)))
                        .build());
    }

    @NotNull
    private static KekropPlainMethodBuilder make(
            @NotNull KekropPlainClassBuilder outer, @NotNull String supertype) {
        return new KekropPlainMethodBuilder(
                        "make",
                        new KekropReturnTypeBuilder(GenericSupertypeModels.complex(supertype))
                                .build())
                .withOwnClass(outer.build())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withModifier(KekropModifier.STATIC);
    }

    @NotNull
    private static KekropType argument(@NotNull Argument argument, @NotNull KekropType e) {
        return switch (argument) {
            case VARIABLE -> e;
            case NESTED -> GenericSupertypeModels.listOf(e);
            case WILDCARD ->
                    GenericSupertypeModels.listOf(
                            new KekropWildcardTypeBuilder()
                                    .withBoundType(KekropWildcardType.BoundType.EXTENDS)
                                    .withBound(new KekropTypeArgumentBuilder(e).build())
                                    .build());
            case ARRAY -> new KekropArrayTypeBuilder().withType(e).build();
            case CONCRETE -> GenericSupertypeModels.complex("java.lang.String");
        };
    }

    @NotNull
    private static KekropTypeParameter parameter(boolean bounded) {
        KekropTypeParameterBuilder parameter = new KekropTypeParameterBuilder("E");
        if (bounded) {
            parameter.withBound(
                    new KekropTypeArgumentBuilder(
                                    GenericSupertypeModels.complex("java.lang.Number"))
                            .build());
        }
        return parameter.build();
    }
}

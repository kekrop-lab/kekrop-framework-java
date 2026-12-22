package org.kekrop.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.cast.CastExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType.BoundType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

class EnclosingTypeVariablesTest {

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName("a method's type parameter hides the class's parameter of the same name")
    void methodParameterHidesClassParameter() {
        KekropTypeParameter ofMethod = parameter("T", variable("U"));
        KekropPlainClass owner =
                new KekropPlainClassBuilder()
                        .withQName("com.example.Outer")
                        .withTypeParameter(parameter("T", null))
                        .withTypeParameter(parameter("U", null))
                        .build();
        KekropPlainMethod method = method("make", variable("T"), ofMethod);

        List<KekropTypeParameter> visible = EnclosingTypeVariables.visibleIn(owner, method);

        assertThat(visible).containsExactly(ofMethod, parameter("U", null));
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName(
            "the satellite declares only the variables it names, through arrays and wildcards, without bounds")
    void declaresNamedVariablesWithoutBounds() {
        KekropTypeParameter a = parameter("A", variable("B"));
        KekropTypeParameter b = parameter("B", null);
        KekropTypeParameter c = parameter("C", null);
        KekropTypeParameter d = parameter("D", null);
        KekropTypeParameter unused = parameter("E", null);
        KekropTypeParameter hidden = parameter("R", null);
        KekropComplexType list =
                complex(
                        "java.util.List",
                        new KekropWildcardTypeBuilder()
                                .withBoundType(BoundType.EXTENDS)
                                .withBound(new KekropTypeArgumentBuilder(variable("C")).build())
                                .build());
        KekropPlainClassBuilder satellite =
                new KekropPlainClassBuilder()
                        .withQName("com.example.Outer$anon1")
                        .withSuperClass(complex("com.example.Base", variable("A")))
                        .withField(new KekropClassFieldBuilder("all", list).build());
        satellite.withMethod(
                method(
                        "keep",
                        new KekropArrayTypeBuilder().withType(variable("D")).build(),
                        parameter("R", null)));
        satellite.withMethod(method("own", variable("R"), parameter("R", null)));

        EnclosingTypeVariables.declareNamed(satellite, List.of(a, b, c, d, unused, hidden));

        // B is named by the bound of A only, which the satellite does not take over.
        assertThat(satellite.build().getTypeParameterList())
                .containsExactly(parameter("A", null), parameter("C", null), parameter("D", null));
    }

    // Pins ENGINE-DESUGAR-5.
    @Test
    @DisplayName("a captured value is passed to the satellite as the type that its field erases to")
    void capturedValueIsPassedAsTheSatelliteErasesIt() {
        KekropExpression value = new NullExpressionBuilder().build();
        List<KekropTypeParameter> declared = List.of(parameter("E", null));
        KekropType array = new KekropArrayTypeBuilder().withType(variable("E")).build();

        assertThat(EnclosingTypeVariables.passedAs(value, complex("java.lang.String"), declared))
                .isSameAs(value);
        assertThat(EnclosingTypeVariables.passedAs(value, variable("E"), declared))
                .isInstanceOfSatisfying(
                        CastExpression.class,
                        cast -> assertThat(cast.getType()).isEqualTo(complex("java.lang.Object")));
        assertThat(EnclosingTypeVariables.passedAs(value, array, declared))
                .isInstanceOfSatisfying(
                        CastExpression.class,
                        cast ->
                                assertThat(cast.getType())
                                        .isEqualTo(
                                                new KekropArrayTypeBuilder()
                                                        .withType(complex("java.lang.Object"))
                                                        .build()));
    }

    @NotNull
    private static KekropPlainMethod method(
            @NotNull String name,
            @NotNull KekropType returnType,
            @NotNull KekropTypeParameter own) {
        return new KekropPlainMethodBuilder(name, new KekropReturnTypeBuilder(returnType).build())
                .withOwnClass(new KekropPlainClassBuilder().withQName("com.example.Stub").build())
                .withTypeParameter(own)
                .build();
    }

    @NotNull
    private static KekropTypeParameter parameter(@NotNull String name, KekropType bound) {
        KekropTypeParameterBuilder builder = new KekropTypeParameterBuilder(name);
        if (bound != null) {
            builder.withBound(new KekropTypeArgumentBuilder(bound).build());
        }
        return builder.build();
    }

    @NotNull
    private static KekropType variable(@NotNull String name) {
        return new KekropTypeVariableBuilder()
                .withParameter(new KekropTypeParameterBuilder(name).build())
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

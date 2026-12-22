package org.kekrop.web.handler.route;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;

/**
 * Task #956: the refusals of {@code DispatcherGenerator.typedJsonRead}, built on model types directly because no
 * compiled source can reach them: a source that is not a {@code byte[]}, and an element that has no canonical form.
 */
class TypedJsonReadRefusalTest {

    private static final String SITE = "route com.example.C#m()";

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName("a String source is refused, never read through the erased class")
    void nonByteArraySourceIsRefused() {
        assertThatThrownBy(() ->
                        DispatcherGenerator.typedJsonRead(
                                source(),
                                type("java.lang.String", null),
                                list(type("com.example.Item", null)),
                                SITE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("byte[]");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a List of an array of a parameterised type is a build error naming the route and the type")
    void arrayOfParameterisedComponentIsABuildError() {
        KekropType wrapper = type("com.example.Wrapper", type("com.example.Item", null));
        KekropType array = new KekropArrayTypeBuilder().withType(wrapper).build();
        KekropComplexType declared = list(array);

        assertThatThrownBy(() ->
                        DispatcherGenerator.typedJsonRead(
                                source(), byteArrayType(), declared, SITE))
                .isInstanceOf(RouteTableException.class)
                .hasMessageContaining(SITE)
                .hasMessageContaining("java.util.List<com.example.Wrapper<com.example.Item>[]>");
    }

    // Pins WEB-HANDLER-BINDING-1.
    @Test
    @DisplayName(
            "a wildcard and an array render by upper bound and binary name: the call is built without an error")
    void wildcardAndArrayElementsRender() {
        KekropType array =
                new KekropArrayTypeBuilder().withType(type("com.example.Item", null)).build();

        assertThat(
                        DispatcherGenerator.typedJsonRead(
                                source(),
                                byteArrayType(),
                                list(type("com.example.Wrapper", array)),
                                SITE))
                .isNotNull();
    }

    @NotNull
    private static KekropType byteArrayType() {
        return new KekropArrayTypeBuilder()
                .withType(new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.BYTE).build())
                .build();
    }

    @NotNull
    private static KekropExpression source() {
        return new NullExpressionBuilder().build();
    }

    @NotNull
    private static KekropComplexType list(@NotNull KekropType element) {
        return type("java.util.List", element);
    }

    @NotNull
    private static KekropComplexType type(@NotNull String name, @Nullable KekropType argument) {
        KekropComplexTypeBuilder builder = new KekropComplexTypeBuilder().withQName(name);
        if (argument != null) {
            builder.withArgumentList(
                    KekropTypeArgumentList.of(new KekropTypeArgumentBuilder(argument).build()));
        }
        return builder.build();
    }
}

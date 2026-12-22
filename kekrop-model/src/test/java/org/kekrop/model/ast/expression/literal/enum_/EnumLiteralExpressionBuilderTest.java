package org.kekrop.model.ast.expression.literal.enum_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("EnumLiteralExpressionBuilder Tests")
class EnumLiteralExpressionBuilderTest {

    private static KekropComplexType enumType() {
        return new KekropComplexTypeBuilder().withQName("com.example.Color").build();
    }

    @Test
    @DisplayName("Should build an enum literal with a valid constant name")
    void shouldBuildWithValidConstantName() {
        KekropComplexType type = enumType();

        EnumLiteralExpression expression =
                new EnumLiteralExpressionBuilder()
                        .withEnumType(type)
                        .withEnumConstantName("RED")
                        .build();

        assertThat(expression.getEnumType()).isSameAs(type);
        assertThat(expression.getEnumConstantName()).isEqualTo("RED");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the enum type is missing")
    void shouldRejectMissingEnumType() {
        assertThatThrownBy(() ->
                        new EnumLiteralExpressionBuilder().withEnumConstantName("RED").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must be set");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the constant name is missing")
    void shouldRejectMissingConstantName() {
        assertThatThrownBy(
                        () -> new EnumLiteralExpressionBuilder().withEnumType(enumType()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("must be set");
    }

    @Test
    @DisplayName("Should reject a constant name that is not a valid Java identifier")
    void shouldRejectInvalidConstantName() {
        assertThatThrownBy(() ->
                        new EnumLiteralExpressionBuilder()
                                .withEnumType(enumType())
                                .withEnumConstantName("1RED")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid enum constant name");
    }
}

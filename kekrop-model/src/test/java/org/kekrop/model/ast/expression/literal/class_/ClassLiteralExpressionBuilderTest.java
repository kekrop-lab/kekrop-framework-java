package org.kekrop.model.ast.expression.literal.class_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("ClassLiteralExpressionBuilder Tests")
class ClassLiteralExpressionBuilderTest {

    private static KekropSimpleType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    @Test
    @DisplayName("Should build a class literal carrying its type")
    void shouldBuildWithType() {
        KekropSimpleType type = intType();
        ClassLiteralExpression expression =
                new ClassLiteralExpressionBuilder().withType(type).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getType()).isSameAs(type);
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the type is never set")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new ClassLiteralExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("type must be set");
    }
}

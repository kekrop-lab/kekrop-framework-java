package org.kekrop.model.ast.expression.literal.float_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("FloatLiteralExpressionBuilder Tests")
class FloatLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build FloatLiteralExpression with correct value")
    void shouldBuildWithCorrectValue() {
        float expectedValue = 3.14f;
        FloatLiteralExpression expression =
                new FloatLiteralExpressionBuilder().withValue(expectedValue).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(expectedValue);
    }

    @Test
    @DisplayName("Should build with default value zero")
    void shouldBuildWithDefaultValue() {
        FloatLiteralExpression expression = new FloatLiteralExpressionBuilder().build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(0.0f);
    }
}

package org.kekrop.model.ast.expression.literal.int_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("IntLiteralExpressionBuilder Tests")
class IntLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build IntLiteralExpression with correct value")
    void shouldBuildWithCorrectValue() {
        int expectedValue = 42;
        IntLiteralExpression expression =
                new IntLiteralExpressionBuilder().withValue(expectedValue).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(expectedValue);
    }

    @Test
    @DisplayName("Should build with default value zero")
    void shouldBuildWithDefaultValue() {
        IntLiteralExpression expression = new IntLiteralExpressionBuilder().build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(0);
    }
}

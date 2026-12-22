package org.kekrop.model.ast.expression.literal.double_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("DoubleLiteralExpressionBuilder Tests")
class DoubleLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build DoubleLiteralExpression with correct value")
    void shouldBuildWithCorrectValue() {
        double expectedValue = 2.718281828;
        DoubleLiteralExpression expression =
                new DoubleLiteralExpressionBuilder().withValue(expectedValue).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(expectedValue);
    }

    @Test
    @DisplayName("Should build with default value zero")
    void shouldBuildWithDefaultValue() {
        DoubleLiteralExpression expression = new DoubleLiteralExpressionBuilder().build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(0.0);
    }
}

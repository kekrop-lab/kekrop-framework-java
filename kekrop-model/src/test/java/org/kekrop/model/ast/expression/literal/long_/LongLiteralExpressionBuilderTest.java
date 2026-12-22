package org.kekrop.model.ast.expression.literal.long_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("LongLiteralExpressionBuilder Tests")
class LongLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build LongLiteralExpression with correct value")
    void shouldBuildWithCorrectValue() {
        long expectedValue = 9_000_000_000L;
        LongLiteralExpression expression =
                new LongLiteralExpressionBuilder().withValue(expectedValue).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(expectedValue);
    }

    @Test
    @DisplayName("Should build with default value zero")
    void shouldBuildWithDefaultValue() {
        LongLiteralExpression expression = new LongLiteralExpressionBuilder().build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(0L);
    }
}

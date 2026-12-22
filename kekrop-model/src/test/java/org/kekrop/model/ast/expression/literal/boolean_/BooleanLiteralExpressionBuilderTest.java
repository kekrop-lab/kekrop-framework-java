package org.kekrop.model.ast.expression.literal.boolean_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BooleanLiteralExpressionBuilder Tests")
class BooleanLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build a true boolean literal")
    void shouldBuildTrue() {
        BooleanLiteralExpression expression =
                new BooleanLiteralExpressionBuilder().withValue(true).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isTrue();
    }

    @Test
    @DisplayName("Should default to a false boolean literal")
    void shouldDefaultToFalse() {
        BooleanLiteralExpression expression = new BooleanLiteralExpressionBuilder().build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isFalse();
    }
}

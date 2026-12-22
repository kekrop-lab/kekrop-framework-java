package org.kekrop.model.ast.expression.literal.char_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("CharLiteralExpressionBuilder Tests")
class CharLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build CharLiteralExpression with correct value")
    void shouldBuildWithCorrectValue() {
        char expectedValue = 'a';
        CharLiteralExpression expression =
                new CharLiteralExpressionBuilder().withValue(expectedValue).build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo(expectedValue);
    }

    @Test
    @DisplayName("Should build with default value (the null character)")
    void shouldBuildWithDefaultValue() {
        CharLiteralExpression expression = new CharLiteralExpressionBuilder().build();

        assertThat(expression).isNotNull();
        // The default char is the null character U+0000; assert on its code point to avoid a NUL
        // literal.
        assertThat((int) expression.getValue()).isZero();
    }
}

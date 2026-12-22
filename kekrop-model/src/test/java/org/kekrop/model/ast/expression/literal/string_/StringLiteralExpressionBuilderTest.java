package org.kekrop.model.ast.expression.literal.string_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;

@DisplayName("StringLiteralExpressionBuilder Tests")
class StringLiteralExpressionBuilderTest {

    @Test
    @DisplayName("Should build a string literal carrying its value")
    void shouldBuildWithValue() {
        StringLiteralExpression expression =
                new StringLiteralExpressionBuilder().withValue("hello").build();

        assertThat(expression).isNotNull();
        assertThat(expression.getValue()).isEqualTo("hello");
    }

    @Test
    @DisplayName("Should preserve the empty string as a valid value")
    void shouldBuildWithEmptyString() {
        StringLiteralExpression expression =
                new StringLiteralExpressionBuilder().withValue("").build();

        assertThat(expression.getValue()).isEmpty();
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the value is never set")
    void shouldRejectMissingValue() {
        assertThatThrownBy(() -> new StringLiteralExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("value must be set");
    }
}

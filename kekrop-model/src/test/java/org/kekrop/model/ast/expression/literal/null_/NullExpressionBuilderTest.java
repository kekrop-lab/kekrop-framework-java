package org.kekrop.model.ast.expression.literal.null_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("NullExpressionBuilder Tests")
class NullExpressionBuilderTest {

    @Test
    @DisplayName("Should return the shared singleton NullExpression")
    void shouldReturnSingleton() {
        NullExpression first = new NullExpressionBuilder().build();
        NullExpression second = new NullExpressionBuilder().build();

        assertThat(first).isNotNull();
        assertThat(first).isSameAs(NullExpression.INSTANCE);
        assertThat(first).isSameAs(second);
    }
}

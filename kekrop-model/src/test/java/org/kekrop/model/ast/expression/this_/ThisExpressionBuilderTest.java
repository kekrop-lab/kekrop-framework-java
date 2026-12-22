package org.kekrop.model.ast.expression.this_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ThisExpressionBuilder Tests")
class ThisExpressionBuilderTest {

    @Test
    @DisplayName("Should return the shared singleton ThisExpression")
    void shouldReturnSingleton() {
        ThisExpression first = new ThisExpressionBuilder().build();
        ThisExpression second = new ThisExpressionBuilder().build();

        assertThat(first).isNotNull();
        assertThat(first).isSameAs(ThisExpression.INSTANCE);
        assertThat(first).isSameAs(second);
    }
}

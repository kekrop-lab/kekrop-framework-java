package org.kekrop.model.ast.expression.super_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SuperExpressionBuilder Tests")
class SuperExpressionBuilderTest {

    @Test
    @DisplayName("Should return the shared singleton SuperExpression")
    void shouldReturnSingleton() {
        SuperExpression first = new SuperExpressionBuilder().build();
        SuperExpression second = new SuperExpressionBuilder().build();

        assertThat(first).isNotNull();
        assertThat(first).isSameAs(SuperExpression.INSTANCE);
        assertThat(first).isSameAs(second);
    }
}

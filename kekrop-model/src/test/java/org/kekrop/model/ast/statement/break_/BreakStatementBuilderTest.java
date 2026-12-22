package org.kekrop.model.ast.statement.break_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("BreakStatementBuilder Tests")
class BreakStatementBuilderTest {

    @Test
    @DisplayName("Should return the shared singleton BreakStatement")
    void shouldReturnSingleton() {
        BreakStatement first = new BreakStatementBuilder().build();
        BreakStatement second = new BreakStatementBuilder().build();

        assertThat(first).isNotNull();
        assertThat(first).isSameAs(BreakStatement.INSTANCE);
        assertThat(first).isSameAs(second);
    }
}

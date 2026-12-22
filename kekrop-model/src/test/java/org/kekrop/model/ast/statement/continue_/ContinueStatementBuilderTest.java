package org.kekrop.model.ast.statement.continue_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ContinueStatementBuilder Tests")
class ContinueStatementBuilderTest {

    @Test
    @DisplayName("Should return the shared singleton ContinueStatement")
    void shouldReturnSingleton() {
        ContinueStatement first = new ContinueStatementBuilder().build();
        ContinueStatement second = new ContinueStatementBuilder().build();

        assertThat(first).isNotNull();
        assertThat(first).isSameAs(ContinueStatement.INSTANCE);
        assertThat(first).isSameAs(second);
    }
}

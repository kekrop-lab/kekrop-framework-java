package org.kekrop.model.ast.statement.empty;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("EmptyStatementBuilder Tests")
class EmptyStatementBuilderTest {

    @Test
    @DisplayName("Should build a non-null EmptyStatement")
    void shouldBuild() {
        EmptyStatement statement = new EmptyStatementBuilder().build();

        assertThat(statement).isNotNull();
    }
}

package org.kekrop.model.ast.statement.for_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;

@DisplayName("ForStatementBuilder Tests")
class ForStatementBuilderTest {

    private static KekropStatement statement() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build a for statement with only a body (all optional parts null)")
    void shouldBuildWithBodyOnly() {
        KekropStatement body = statement();

        ForStatement statement = new ForStatementBuilder().withBody(body).build();

        assertThat(statement.getBody()).isSameAs(body);
        assertThat(statement.getInitialization()).isNull();
        assertThat(statement.getCondition()).isNull();
        assertThat(statement.getUpdate()).isNull();
    }

    @Test
    @DisplayName("Should throw when the body is missing")
    void shouldRejectMissingBody() {
        assertThatThrownBy(() -> new ForStatementBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("body must be set");
    }
}

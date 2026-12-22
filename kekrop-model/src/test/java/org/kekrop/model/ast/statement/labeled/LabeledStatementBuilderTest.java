package org.kekrop.model.ast.statement.labeled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;

@DisplayName("LabeledStatementBuilder Tests")
class LabeledStatementBuilderTest {

    private static KekropStatement statement() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build a labeled statement with a label and inner statement")
    void shouldBuildComplete() {
        KekropStatement inner = statement();

        LabeledStatement labeled =
                new LabeledStatementBuilder().withLabel("loop").withStatement(inner).build();

        assertThat(labeled.getLabel()).isEqualTo("loop");
        assertThat(labeled.getStatement()).isSameAs(inner);
    }

    @Test
    @DisplayName("Should throw when the label is missing")
    void shouldRejectMissingLabel() {
        assertThatThrownBy(() -> new LabeledStatementBuilder().withStatement(statement()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("label must be set");
    }

    @Test
    @DisplayName("Should throw when the label is empty")
    void shouldRejectEmptyLabel() {
        assertThatThrownBy(() ->
                        new LabeledStatementBuilder()
                                .withLabel("")
                                .withStatement(statement())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("label cannot be empty");
    }

    @Test
    @DisplayName("Should throw when the inner statement is missing")
    void shouldRejectMissingStatement() {
        assertThatThrownBy(() -> new LabeledStatementBuilder().withLabel("loop").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("statement must be set");
    }
}

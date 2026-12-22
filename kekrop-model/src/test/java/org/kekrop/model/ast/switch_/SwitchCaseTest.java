package org.kekrop.model.ast.switch_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;

@DisplayName("SwitchCase Tests")
class SwitchCaseTest {

    private static SwitchCase sampleCase() {
        return new SwitchCaseBuilder()
                .withLabels(
                        KekropExpressionList.of(
                                new IntLiteralExpressionBuilder().withValue(1).build()))
                .withStatements(
                        KekropStatementList.of(
                                new ReturnStatementBuilder().withExpression(null).build()))
                .withDefault(false)
                .build();
    }

    @Test
    @DisplayName("Should build a switch case carrying its labels and statements")
    void shouldBuildCase() {
        SwitchCase switchCase = sampleCase();

        assertThat(switchCase.getLabels().size()).isEqualTo(1);
        assertThat(switchCase.getStatements().size()).isEqualTo(1);
        assertThat(switchCase.isDefault()).isFalse();
    }

    @Test
    @DisplayName("Should seal labels against a downcast-and-mutate")
    void shouldSealLabels() {
        // The getter is typed as a ReadOnly view but the runtime object is the mutable subclass;
        // a downcast must not provide a mutation path into a finished case.
        KekropExpressionList labels = (KekropExpressionList) sampleCase().getLabels();

        assertThat(labels.isReadOnly()).isTrue();
        assertThatThrownBy(() -> labels.add(new IntLiteralExpressionBuilder().withValue(2).build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    @DisplayName("Should seal statements against a downcast-and-mutate")
    void shouldSealStatements() {
        KekropStatementList statements = (KekropStatementList) sampleCase().getStatements();

        assertThat(statements.isReadOnly()).isTrue();
        assertThatThrownBy(() ->
                        statements.add(new ReturnStatementBuilder().withExpression(null).build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}

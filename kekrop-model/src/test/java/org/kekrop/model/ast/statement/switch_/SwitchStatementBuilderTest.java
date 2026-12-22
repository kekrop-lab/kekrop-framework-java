package org.kekrop.model.ast.statement.switch_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;

@DisplayName("SwitchStatementBuilder Tests")
class SwitchStatementBuilderTest {

    @Test
    @DisplayName("Should build a switch statement with a case")
    void shouldBuildWithCase() {
        SwitchStatement statement =
                new SwitchStatementBuilder()
                        .withSelector(new IntLiteralExpressionBuilder().withValue(1).build())
                        .withCase(
                                KekropExpressionList.of(
                                        new IntLiteralExpressionBuilder().withValue(1).build()),
                                KekropStatementList.of(new EmptyStatementBuilder().build()),
                                false)
                        .build();

        assertThat(statement.getCases().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the selector is missing")
    void shouldRejectMissingSelector() {
        assertThatThrownBy(() -> new SwitchStatementBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("selector must be set");
    }
}

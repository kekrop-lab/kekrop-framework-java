package org.kekrop.model.ast.expression.switch_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;

@DisplayName("SwitchExpressionBuilder Tests")
class SwitchExpressionBuilderTest {

    @Test
    @DisplayName("Should build a switch expression with a case")
    void shouldBuildWithCase() {
        SwitchExpression expression =
                new SwitchExpressionBuilder()
                        .withSelector(new IntLiteralExpressionBuilder().withValue(1).build())
                        .withCase(
                                KekropExpressionList.of(
                                        new IntLiteralExpressionBuilder().withValue(1).build()),
                                KekropStatementList.of(
                                        new ReturnStatementBuilder().withExpression(null).build()),
                                false)
                        .build();

        assertThat(expression.getCases().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the selector is missing")
    void shouldRejectMissingSelector() {
        assertThatThrownBy(() -> new SwitchExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("selector must be set");
    }
}

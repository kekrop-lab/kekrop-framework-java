package org.kekrop.model.ast.statement.assert_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;

@DisplayName("AssertStatementBuilder Tests")
class AssertStatementBuilderTest {

    private static KekropExpression condition() {
        return new BooleanLiteralExpressionBuilder().withValue(true).build();
    }

    @Test
    @DisplayName("Should build an assert statement with a detail expression")
    void shouldBuildWithDetail() {
        KekropExpression condition = condition();
        KekropExpression detail = new StringLiteralExpressionBuilder().withValue("boom").build();

        AssertStatement statement =
                new AssertStatementBuilder().withCondition(condition).withDetail(detail).build();

        assertThat(statement.getCondition()).isSameAs(condition);
        assertThat(statement.getDetail()).isSameAs(detail);
    }

    @Test
    @DisplayName("Should allow a null detail expression")
    void shouldAllowNullDetail() {
        AssertStatement statement =
                new AssertStatementBuilder().withCondition(condition()).withDetail(null).build();

        assertThat(statement.getDetail()).isNull();
    }

    @Test
    @DisplayName("Should throw when the condition is missing")
    void shouldRejectMissingCondition() {
        assertThatThrownBy(() -> new AssertStatementBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition must be set");
    }
}

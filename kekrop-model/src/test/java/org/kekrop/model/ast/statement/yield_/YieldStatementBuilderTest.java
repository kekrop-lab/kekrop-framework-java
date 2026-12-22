package org.kekrop.model.ast.statement.yield_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;

@DisplayName("YieldStatementBuilder Tests")
class YieldStatementBuilderTest {

    @Test
    @DisplayName("Should build a yield statement carrying its expression")
    void shouldBuildWithExpression() {
        KekropExpression expression = new IntLiteralExpressionBuilder().withValue(42).build();

        YieldStatement statement = new YieldStatementBuilder().withExpression(expression).build();

        assertThat(statement.getExpression()).isSameAs(expression);
    }

    @Test
    @DisplayName("Should throw when the expression is missing")
    void shouldRejectMissingExpression() {
        assertThatThrownBy(() -> new YieldStatementBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("expression must be set");
    }
}

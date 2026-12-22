package org.kekrop.model.ast.statement.throw_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;

@DisplayName("ThrowStatementBuilder Tests")
class ThrowStatementBuilderTest {

    @Test
    @DisplayName("Should build a throw statement carrying its expression")
    void shouldBuildWithExpression() {
        KekropExpression expression = new NullExpressionBuilder().build();

        ThrowStatement statement = new ThrowStatementBuilder().withExpression(expression).build();

        assertThat(statement.getExpression()).isSameAs(expression);
    }

    @Test
    @DisplayName("Should throw when the expression is missing")
    void shouldRejectMissingExpression() {
        assertThatThrownBy(() -> new ThrowStatementBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("expression must be set");
    }
}

package org.kekrop.model.ast.statement.return_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;

@DisplayName("ReturnStatementBuilder Tests")
class ReturnStatementBuilderTest {

    @Test
    @DisplayName("Should build ReturnStatement with expression")
    void shouldBuildWithExpression() {
        IntLiteralExpression expression = new IntLiteralExpressionBuilder().withValue(42).build();
        ReturnStatement statement = new ReturnStatementBuilder().withExpression(expression).build();

        assertThat(statement).isNotNull();
        assertThat(statement.getExpression()).isSameAs(expression);
    }

    @Test
    @DisplayName("Should build ReturnStatement with null expression (void return)")
    void shouldBuildWithNullExpression() {
        ReturnStatement statement = new ReturnStatementBuilder().withExpression(null).build();

        assertThat(statement).isNotNull();
        assertThat(statement.getExpression()).isNull();
    }
}

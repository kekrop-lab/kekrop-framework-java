package org.kekrop.model.ast.statement.do_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;

@DisplayName("DoWhileStatementBuilder Tests")
class DoWhileStatementBuilderTest {

    private static KekropExpression condition() {
        return new BooleanLiteralExpressionBuilder().withValue(true).build();
    }

    private static KekropStatement body() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build a do-while statement with body and condition")
    void shouldBuildComplete() {
        KekropStatement body = body();
        KekropExpression condition = condition();

        DoWhileStatement statement =
                new DoWhileStatementBuilder().withBody(body).withCondition(condition).build();

        assertThat(statement.getBody()).isSameAs(body);
        assertThat(statement.getCondition()).isSameAs(condition);
    }

    @Test
    @DisplayName("Should throw when the body is missing")
    void shouldRejectMissingBody() {
        assertThatThrownBy(() -> new DoWhileStatementBuilder().withCondition(condition()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("body must be set");
    }

    @Test
    @DisplayName("Should throw when the condition is missing")
    void shouldRejectMissingCondition() {
        assertThatThrownBy(() -> new DoWhileStatementBuilder().withBody(body()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition must be set");
    }
}

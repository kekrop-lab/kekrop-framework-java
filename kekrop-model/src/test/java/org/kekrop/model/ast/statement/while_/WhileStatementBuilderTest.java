package org.kekrop.model.ast.statement.while_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;

@DisplayName("WhileStatementBuilder Tests")
class WhileStatementBuilderTest {

    private static KekropExpression condition() {
        return new BooleanLiteralExpressionBuilder().withValue(true).build();
    }

    private static KekropStatement body() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build a while statement with condition and body")
    void shouldBuildComplete() {
        KekropExpression condition = condition();
        KekropStatement body = body();

        WhileStatement statement =
                new WhileStatementBuilder().withCondition(condition).withBody(body).build();

        assertThat(statement.getCondition()).isSameAs(condition);
        assertThat(statement.getBody()).isSameAs(body);
    }

    @Test
    @DisplayName("Should throw when the condition is missing")
    void shouldRejectMissingCondition() {
        assertThatThrownBy(() -> new WhileStatementBuilder().withBody(body()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition and body must be set");
    }

    @Test
    @DisplayName("Should throw when the body is missing")
    void shouldRejectMissingBody() {
        assertThatThrownBy(() -> new WhileStatementBuilder().withCondition(condition()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition and body must be set");
    }
}

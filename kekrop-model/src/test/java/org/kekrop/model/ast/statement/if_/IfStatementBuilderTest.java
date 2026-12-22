package org.kekrop.model.ast.statement.if_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;

@DisplayName("IfStatementBuilder Tests")
class IfStatementBuilderTest {

    private static KekropExpression condition() {
        return new BooleanLiteralExpressionBuilder().withValue(true).build();
    }

    private static KekropStatement statement() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build an if/else statement")
    void shouldBuildWithElse() {
        KekropExpression condition = condition();
        KekropStatement thenStmt = statement();
        KekropStatement elseStmt = statement();

        IfStatement statement =
                new IfStatementBuilder()
                        .withCondition(condition)
                        .withThenStatement(thenStmt)
                        .withElseStatement(elseStmt)
                        .build();

        assertThat(statement.getCondition()).isSameAs(condition);
        assertThat(statement.getThenStatement()).isSameAs(thenStmt);
        assertThat(statement.getElseStatement()).isSameAs(elseStmt);
    }

    @Test
    @DisplayName("Should allow a null else statement")
    void shouldAllowNullElse() {
        IfStatement statement =
                new IfStatementBuilder()
                        .withCondition(condition())
                        .withThenStatement(statement())
                        .build();

        assertThat(statement.getElseStatement()).isNull();
    }

    @Test
    @DisplayName("Should throw when the condition is missing")
    void shouldRejectMissingCondition() {
        assertThatThrownBy(() -> new IfStatementBuilder().withThenStatement(statement()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition and thenStatement must be set");
    }

    @Test
    @DisplayName("Should throw when the then statement is missing")
    void shouldRejectMissingThen() {
        assertThatThrownBy(() -> new IfStatementBuilder().withCondition(condition()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition and thenStatement must be set");
    }
}

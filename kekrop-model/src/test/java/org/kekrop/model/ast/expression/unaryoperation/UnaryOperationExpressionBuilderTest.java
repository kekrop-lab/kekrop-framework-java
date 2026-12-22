package org.kekrop.model.ast.expression.unaryoperation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.operator.UnaryOperator;

@DisplayName("UnaryOperationExpressionBuilder Tests")
class UnaryOperationExpressionBuilderTest {

    private static KekropExpression literal() {
        return new IntLiteralExpressionBuilder().withValue(1).build();
    }

    @Test
    @DisplayName("Should default to prefix notation")
    void shouldDefaultToPrefix() {
        UnaryOperationExpression expression =
                new UnaryOperationExpressionBuilder()
                        .withExpression(literal())
                        .withOperator(UnaryOperator.MINUS)
                        .build();

        assertThat(expression.getOperator()).isEqualTo(UnaryOperator.MINUS);
        assertThat(expression.isPrefix()).isTrue();
    }

    @Test
    @DisplayName("Should honour an explicit postfix flag")
    void shouldHonourPostfix() {
        UnaryOperationExpression expression =
                new UnaryOperationExpressionBuilder()
                        .withExpression(literal())
                        .withOperator(UnaryOperator.INCREMENT)
                        .withPrefix(false)
                        .build();

        assertThat(expression.isPrefix()).isFalse();
    }

    @Test
    @DisplayName("Should throw when the expression is missing")
    void shouldRejectMissingExpression() {
        assertThatThrownBy(() ->
                        new UnaryOperationExpressionBuilder()
                                .withOperator(UnaryOperator.NOT)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("expression and operator must be set");
    }

    @Test
    @DisplayName("Should throw when the operator is missing")
    void shouldRejectMissingOperator() {
        assertThatThrownBy(() ->
                        new UnaryOperationExpressionBuilder().withExpression(literal()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("expression and operator must be set");
    }
}

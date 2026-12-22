package org.kekrop.model.ast.expression.binaryoperation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;

@DisplayName("BinaryOperationExpressionBuilder Tests")
class BinaryOperationExpressionBuilderTest {

    private static KekropExpression literal(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    @Test
    @DisplayName("Should build a binary operation with left, operator and right operands")
    void shouldBuildComplete() {
        KekropExpression left = literal(1);
        KekropExpression right = literal(2);

        BinaryOperationExpression expression =
                new BinaryOperationExpressionBuilder()
                        .withLeft(left)
                        .withOperator(BinaryOperator.PLUS)
                        .withRight(right)
                        .build();

        assertThat(expression.getLeft()).isSameAs(left);
        assertThat(expression.getOperator()).isEqualTo(BinaryOperator.PLUS);
        assertThat(expression.getRight()).isSameAs(right);
    }

    @Test
    @DisplayName("Should throw when the left operand is missing")
    void shouldRejectMissingLeft() {
        assertThatThrownBy(() ->
                        new BinaryOperationExpressionBuilder()
                                .withOperator(BinaryOperator.PLUS)
                                .withRight(literal(2))
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("left, operator and right must be set");
    }

    @Test
    @DisplayName("Should throw when the operator is missing")
    void shouldRejectMissingOperator() {
        assertThatThrownBy(() ->
                        new BinaryOperationExpressionBuilder()
                                .withLeft(literal(1))
                                .withRight(literal(2))
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("left, operator and right must be set");
    }

    @Test
    @DisplayName("Should throw when the right operand is missing")
    void shouldRejectMissingRight() {
        assertThatThrownBy(() ->
                        new BinaryOperationExpressionBuilder()
                                .withLeft(literal(1))
                                .withOperator(BinaryOperator.PLUS)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("left, operator and right must be set");
    }
}

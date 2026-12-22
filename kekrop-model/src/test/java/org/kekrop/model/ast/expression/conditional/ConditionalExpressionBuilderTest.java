package org.kekrop.model.ast.expression.conditional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;

@DisplayName("ConditionalExpressionBuilder Tests")
class ConditionalExpressionBuilderTest {

    private static KekropExpression condition() {
        return new BooleanLiteralExpressionBuilder().withValue(true).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    @Test
    @DisplayName("Should build a conditional expression with all three operands set")
    void shouldBuildWithAllOperands() {
        KekropExpression condition = condition();
        KekropExpression whenTrue = intLiteral(1);
        KekropExpression whenFalse = intLiteral(0);

        ConditionalExpression expression =
                new ConditionalExpressionBuilder()
                        .withCondition(condition)
                        .withTrueExpression(whenTrue)
                        .withFalseExpression(whenFalse)
                        .build();

        assertThat(expression.getCondition()).isSameAs(condition);
        assertThat(expression.getTrueExpression()).isSameAs(whenTrue);
        assertThat(expression.getFalseExpression()).isSameAs(whenFalse);
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the condition is missing")
    void shouldRejectMissingCondition() {
        assertThatThrownBy(() ->
                        new ConditionalExpressionBuilder()
                                .withTrueExpression(intLiteral(1))
                                .withFalseExpression(intLiteral(0))
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("condition must be set");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the true branch is missing")
    void shouldRejectMissingTrueExpression() {
        assertThatThrownBy(() ->
                        new ConditionalExpressionBuilder()
                                .withCondition(condition())
                                .withFalseExpression(intLiteral(0))
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("trueExpression must be set");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the false branch is missing")
    void shouldRejectMissingFalseExpression() {
        assertThatThrownBy(() ->
                        new ConditionalExpressionBuilder()
                                .withCondition(condition())
                                .withTrueExpression(intLiteral(1))
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("falseExpression must be set");
    }
}

package org.kekrop.model.ast.expression.assignment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("AssignmentExpressionBuilder Tests")
class AssignmentExpressionBuilderTest {

    @Test
    @DisplayName("Should build AssignmentExpression with valid parameters")
    void shouldBuildWithValidParameters() {
        LocalVariableReferenceExpression lhs =
                new LocalVariableReferenceExpressionBuilder()
                        .withLocalVariable(
                                new KekropLocalVariableBuilder()
                                        .withName("x")
                                        .withType(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(
                                                                KekropSimpleType.SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .build();
        var rhs = new IntLiteralExpressionBuilder().withValue(42).build();

        AssignmentExpression expression =
                new AssignmentExpressionBuilder()
                        .withLeftHandSide(lhs)
                        .withOperator(AssignmentOperator.ASSIGN)
                        .withExpression(rhs)
                        .build();

        assertThat(expression).isNotNull();
        assertThat(expression.getLeftHandSide()).isSameAs(lhs);
        assertThat(expression.getOperator()).isEqualTo(AssignmentOperator.ASSIGN);
        assertThat(expression.getExpression()).isSameAs(rhs);
    }

    @Test
    @DisplayName("Should throw KekropStructureException when leftHandSide is missing")
    void shouldThrowWhenLhsMissing() {
        var rhs = new IntLiteralExpressionBuilder().withValue(42).build();

        assertThatThrownBy(() -> new AssignmentExpressionBuilder().withExpression(rhs).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessage("leftHandSide must be set");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when expression is missing")
    void shouldThrowWhenExpressionMissing() {
        LocalVariableReferenceExpression lhs =
                new LocalVariableReferenceExpressionBuilder()
                        .withLocalVariable(
                                new KekropLocalVariableBuilder()
                                        .withName("x")
                                        .withType(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(
                                                                KekropSimpleType.SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .build();

        assertThatThrownBy(() -> new AssignmentExpressionBuilder().withLeftHandSide(lhs).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessage("expression must be set");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when leftHandSide is not a variable")
    void shouldThrowWhenLhsNotVariable() {
        var lhs = new IntLiteralExpressionBuilder().withValue(1).build();
        var rhs = new IntLiteralExpressionBuilder().withValue(42).build();

        assertThatThrownBy(() ->
                        new AssignmentExpressionBuilder()
                                .withLeftHandSide(lhs)
                                .withExpression(rhs)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("leftHandSide must be a variable");
    }
}

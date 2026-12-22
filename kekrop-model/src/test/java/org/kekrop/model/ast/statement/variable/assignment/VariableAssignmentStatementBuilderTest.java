package org.kekrop.model.ast.statement.variable.assignment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("VariableAssignmentStatementBuilder Tests")
class VariableAssignmentStatementBuilderTest {

    private static KekropExpression target() throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new LocalVariableReferenceExpressionBuilder()
                .withLocalVariable(
                        new KekropLocalVariableBuilder().withName("counter").withType(type).build())
                .build();
    }

    private static KekropExpression value() {
        return new IntLiteralExpressionBuilder().withValue(1).build();
    }

    @Test
    @DisplayName("Should build an assignment with target and value")
    void shouldBuildComplete() throws KekropStructureException {
        KekropExpression target = target();
        KekropExpression value = value();

        VariableAssignmentStatement statement =
                new VariableAssignmentStatementBuilder()
                        .withTarget(target)
                        .withValue(value)
                        .build();

        assertThat(statement.getTarget()).isSameAs(target);
        assertThat(statement.getValue()).isSameAs(value);
    }

    @Test
    @DisplayName("Should throw when the target is missing")
    void shouldRejectMissingTarget() {
        assertThatThrownBy(
                        () -> new VariableAssignmentStatementBuilder().withValue(value()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("target and value must be set");
    }

    @Test
    @DisplayName("Should throw when the value is missing")
    void shouldRejectMissingValue() throws KekropStructureException {
        KekropExpression target = target();
        assertThatThrownBy(
                        () -> new VariableAssignmentStatementBuilder().withTarget(target).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("target and value must be set");
    }
}

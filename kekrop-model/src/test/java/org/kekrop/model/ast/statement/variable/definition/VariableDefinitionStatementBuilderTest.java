package org.kekrop.model.ast.statement.variable.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("VariableDefinitionStatementBuilder Tests")
class VariableDefinitionStatementBuilderTest {

    private static KekropLocalVariable variable() throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropLocalVariableBuilder().withName("counter").withType(type).build();
    }

    private static KekropExpression initializer() {
        return new IntLiteralExpressionBuilder().withValue(0).build();
    }

    @Test
    @DisplayName("Should build a definition with variable and initializer")
    void shouldBuildComplete() throws KekropStructureException {
        KekropLocalVariable variable = variable();
        KekropExpression initializer = initializer();

        VariableDefinitionStatement statement =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(variable)
                        .withInitializer(initializer)
                        .build();

        assertThat(statement.getLocalVariable()).isSameAs(variable);
        assertThat(statement.getInitializer()).isSameAs(initializer);
    }

    @Test
    @DisplayName("Should throw when the variable is missing")
    void shouldRejectMissingVariable() {
        assertThatThrownBy(() ->
                        new VariableDefinitionStatementBuilder()
                                .withInitializer(initializer())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("localVariable and initializer must be set");
    }

    @Test
    @DisplayName("Should throw when the initializer is missing")
    void shouldRejectMissingInitializer() throws KekropStructureException {
        KekropLocalVariable variable = variable();
        assertThatThrownBy(() ->
                        new VariableDefinitionStatementBuilder()
                                .withLocalVariable(variable)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("localVariable and initializer must be set");
    }
}

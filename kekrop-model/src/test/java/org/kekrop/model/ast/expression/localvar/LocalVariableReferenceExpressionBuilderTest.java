package org.kekrop.model.ast.expression.localvar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("LocalVariableReferenceExpressionBuilder Tests")
class LocalVariableReferenceExpressionBuilderTest {

    private static KekropLocalVariable variable() throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropLocalVariableBuilder().withName("counter").withType(type).build();
    }

    @Test
    @DisplayName("Should build a reference to the given local variable")
    void shouldBuildWithVariable() throws KekropStructureException {
        KekropLocalVariable variable = variable();

        LocalVariableReferenceExpression reference =
                new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable).build();

        assertThat(reference.getLocalVariable()).isSameAs(variable);
    }

    @Test
    @DisplayName("Should throw when the local variable is missing")
    void shouldRejectMissingVariable() {
        assertThatThrownBy(() -> new LocalVariableReferenceExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("localVariable must be set");
    }
}

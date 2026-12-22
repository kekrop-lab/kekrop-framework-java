package org.kekrop.model.ast.expression.arrayaccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("ArrayAccessExpressionBuilder Tests")
class ArrayAccessExpressionBuilderTest {

    private static LocalVariableReferenceExpression arrayReference() {
        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new LocalVariableReferenceExpressionBuilder()
                .withLocalVariable(
                        new KekropLocalVariableBuilder()
                                .withName("array")
                                .withType(intType)
                                .build())
                .build();
    }

    private static KekropExpression intIndex(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    @Test
    @DisplayName("Should build an array access from a non-literal target and an integral index")
    void shouldBuildWithValidTargetAndIndex() {
        LocalVariableReferenceExpression target = arrayReference();
        KekropExpression index = intIndex(0);

        ArrayAccessExpression expression =
                new ArrayAccessExpressionBuilder().withTarget(target).withIndex(index).build();

        assertThat(expression.getTarget()).isSameAs(target);
        assertThat(expression.getIndex()).isSameAs(index);
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the target is missing")
    void shouldRejectMissingTarget() {
        assertThatThrownBy(() -> new ArrayAccessExpressionBuilder().withIndex(intIndex(0)).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("target must be set");
    }

    @Test
    @DisplayName("Should reject a literal target")
    void shouldRejectLiteralTarget() {
        assertThatThrownBy(() ->
                        new ArrayAccessExpressionBuilder()
                                .withTarget(intIndex(1))
                                .withIndex(intIndex(0))
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("target cannot be a literal");
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the index is missing")
    void shouldRejectMissingIndex() {
        assertThatThrownBy(() ->
                        new ArrayAccessExpressionBuilder().withTarget(arrayReference()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("index must be set");
    }

    @Test
    @DisplayName("Should reject a non-integral (null literal) index")
    void shouldRejectNonIntegralIndex() {
        assertThatThrownBy(() ->
                        new ArrayAccessExpressionBuilder()
                                .withTarget(arrayReference())
                                .withIndex(new NullExpressionBuilder().build())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("index must be an integral expression");
    }
}

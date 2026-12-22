package org.kekrop.model.ast.expression.fieldaccessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("FieldAccessorExpressionBuilder Tests")
class FieldAccessorExpressionBuilderTest {

    private static KekropField field() throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropClassFieldBuilder().withName("value").withType(type).build();
    }

    @Test
    @DisplayName("Should build a field accessor with a target")
    void shouldBuildWithTarget() throws KekropStructureException {
        KekropExpression target = new ThisExpressionBuilder().build();
        KekropField field = field();

        FieldAccessorExpression accessor =
                new FieldAccessorExpressionBuilder().withTarget(target).withField(field).build();

        assertThat(accessor.getTarget()).isSameAs(target);
        assertThat(accessor.getField()).isSameAs(field);
    }

    @Test
    @DisplayName("Should allow a null target for a static field access")
    void shouldAllowNullTarget() throws KekropStructureException {
        FieldAccessorExpression accessor =
                new FieldAccessorExpressionBuilder().withTarget(null).withField(field()).build();

        assertThat(accessor.getTarget()).isNull();
    }

    @Test
    @DisplayName("Should throw when the field is missing")
    void shouldRejectMissingField() {
        assertThatThrownBy(() -> new FieldAccessorExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("field must be set");
    }
}

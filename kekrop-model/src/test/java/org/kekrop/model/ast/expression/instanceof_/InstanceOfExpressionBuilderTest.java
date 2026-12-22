package org.kekrop.model.ast.expression.instanceof_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("InstanceOfExpressionBuilder Tests")
class InstanceOfExpressionBuilderTest {

    private static KekropExpression literal() {
        return new IntLiteralExpressionBuilder().withValue(1).build();
    }

    private static KekropComplexType stringType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    }

    @Test
    @DisplayName("Should build instanceof with a pattern variable name")
    void shouldBuildWithPattern() {
        KekropExpression expression = literal();
        KekropComplexType type = stringType();

        InstanceOfExpression instanceOf =
                new InstanceOfExpressionBuilder()
                        .withExpression(expression)
                        .withType(type)
                        .withPatternVariableName("s")
                        .build();

        assertThat(instanceOf.getExpression()).isSameAs(expression);
        assertThat(instanceOf.getType()).isSameAs(type);
        assertThat(instanceOf.getPatternVariableName()).isEqualTo("s");
    }

    @Test
    @DisplayName("Should build a classic instanceof without a pattern variable")
    void shouldBuildWithoutPattern() {
        InstanceOfExpression instanceOf =
                new InstanceOfExpressionBuilder()
                        .withExpression(literal())
                        .withType(stringType())
                        .build();

        assertThat(instanceOf.getPatternVariableName()).isNull();
    }

    @Test
    @DisplayName("Should throw when the expression is missing")
    void shouldRejectMissingExpression() {
        assertThatThrownBy(() -> new InstanceOfExpressionBuilder().withType(stringType()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("expression and type must be set");
    }

    @Test
    @DisplayName("Should throw when the type is missing")
    void shouldRejectMissingType() {
        assertThatThrownBy(
                        () -> new InstanceOfExpressionBuilder().withExpression(literal()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("expression and type must be set");
    }
}

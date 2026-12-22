package org.kekrop.model.ast.expression.cast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("CastExpressionBuilder Tests")
class CastExpressionBuilderTest {

    private static KekropSimpleType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    private static KekropExpression literal() {
        return new IntLiteralExpressionBuilder().withValue(1).build();
    }

    @Test
    @DisplayName("Should build a cast with target type and expression")
    void shouldBuildComplete() {
        KekropSimpleType type = intType();
        KekropExpression expression = literal();

        CastExpression cast =
                new CastExpressionBuilder().withType(type).withExpression(expression).build();

        assertThat(cast.getType()).isSameAs(type);
        assertThat(cast.getExpression()).isSameAs(expression);
    }

    @Test
    @DisplayName("Should throw when the type is missing")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new CastExpressionBuilder().withExpression(literal()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("type and expression must be set");
    }

    @Test
    @DisplayName("Should throw when the expression is missing")
    void shouldRejectMissingExpression() {
        assertThatThrownBy(() -> new CastExpressionBuilder().withType(intType()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("type and expression must be set");
    }
}

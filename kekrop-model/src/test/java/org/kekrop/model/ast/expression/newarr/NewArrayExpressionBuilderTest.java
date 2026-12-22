package org.kekrop.model.ast.expression.newarr;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("NewArrayExpressionBuilder Tests")
class NewArrayExpressionBuilderTest {

    private static KekropSimpleType intType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    }

    @Test
    @DisplayName("Should build a new array with a dimension")
    void shouldBuildWithDimension() {
        NewArrayExpression expression =
                new NewArrayExpressionBuilder()
                        .withType(intType())
                        .withDimension(new IntLiteralExpressionBuilder().withValue(5).build())
                        .build();

        assertThat(expression.getDimensions().size()).isEqualTo(1);
        assertThat(expression.getInitializers()).isEmpty();
    }

    @Test
    @DisplayName("Should throw when the type is missing")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new NewArrayExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("type must be set");
    }

    @Test
    @DisplayName("Should seal dimensions and initializers against a downcast-and-mutate")
    void shouldSealCollections() {
        NewArrayExpression expression =
                new NewArrayExpressionBuilder()
                        .withType(intType())
                        .withDimension(new IntLiteralExpressionBuilder().withValue(5).build())
                        .withInitializer(new IntLiteralExpressionBuilder().withValue(1).build())
                        .build();

        KekropExpressionList dimensions = (KekropExpressionList) expression.getDimensions();
        KekropExpressionList initializers = (KekropExpressionList) expression.getInitializers();

        assertThat(dimensions.isReadOnly()).isTrue();
        assertThat(initializers.isReadOnly()).isTrue();
        assertThatThrownBy(() ->
                        dimensions.add(new IntLiteralExpressionBuilder().withValue(9).build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}

package org.kekrop.model.ast.expression.new_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("NewExpressionBuilder Tests")
class NewExpressionBuilderTest {

    private static KekropComplexType type() {
        return new KekropComplexTypeBuilder().withQName("java.util.ArrayList").build();
    }

    @Test
    @DisplayName("Should build a new expression with constructor arguments")
    void shouldBuildWithArguments() throws KekropStructureException {
        KekropComplexType type = type();

        NewExpression expression =
                new NewExpressionBuilder()
                        .withType(type)
                        .withArgument(new IntLiteralExpressionBuilder().withValue(16).build())
                        .build();

        assertThat(expression.getType()).isSameAs(type);
        assertThat(expression.getArguments().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the type is missing")
    void shouldRejectMissingType() {
        assertThatThrownBy(() -> new NewExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("type must be set");
    }

    @Test
    @DisplayName("Should seal the arguments against a downcast-and-mutate")
    void shouldSealArguments() throws KekropStructureException {
        NewExpression expression =
                new NewExpressionBuilder()
                        .withType(type())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(16).build())
                        .build();

        KekropExpressionList arguments = (KekropExpressionList) expression.getArguments();

        assertThat(arguments.isReadOnly()).isTrue();
        assertThatThrownBy(
                        () -> arguments.add(new IntLiteralExpressionBuilder().withValue(2).build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}

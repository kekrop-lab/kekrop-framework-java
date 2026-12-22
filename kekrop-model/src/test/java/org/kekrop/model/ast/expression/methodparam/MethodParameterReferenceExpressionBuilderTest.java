package org.kekrop.model.ast.expression.methodparam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("MethodParameterReferenceExpressionBuilder Tests")
class MethodParameterReferenceExpressionBuilderTest {

    private static KekropMethodParameter parameter(String name) throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropMethodParameterBuilder(name, type).build();
    }

    @Test
    @DisplayName("Should build a reference to the given method parameter")
    void shouldBuildWithParameter() throws KekropStructureException {
        KekropMethodParameter parameter = parameter("count");

        MethodParameterReferenceExpression reference =
                new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(parameter)
                        .build();

        assertThat(reference.getMethodParameter()).isSameAs(parameter);
    }

    @Test
    @DisplayName("Should throw when the method parameter is missing")
    void shouldRejectMissingParameter() {
        assertThatThrownBy(() -> new MethodParameterReferenceExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("methodParameter must be set");
    }

    @Test
    @DisplayName("Should be equal when referencing equal method parameters")
    void shouldBeEqualForEqualParameters() throws KekropStructureException {
        MethodParameterReferenceExpression first =
                new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(parameter("count"))
                        .build();
        MethodParameterReferenceExpression second =
                new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(parameter("count"))
                        .build();

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }

    @Test
    @DisplayName("Should not be equal when referencing different method parameters")
    void shouldNotBeEqualForDifferentParameters() throws KekropStructureException {
        MethodParameterReferenceExpression first =
                new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(parameter("count"))
                        .build();
        MethodParameterReferenceExpression second =
                new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(parameter("total"))
                        .build();

        assertThat(first).isNotEqualTo(second);
    }
}

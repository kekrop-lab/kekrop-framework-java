package org.kekrop.model.ast.expression.methodinv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("ExternalMethodInvocationExpressionBuilder Tests")
class ExternalMethodInvocationExpressionBuilderTest {

    private static KekropComplexType ownerType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.Math").build();
    }

    private static KekropReturnType intReturnType() {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropReturnTypeBuilder(type).build();
    }

    @Test
    @DisplayName("Should build a complete external method invocation")
    void shouldBuildComplete() {
        ExternalMethodInvocationExpression invocation =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(ownerType())
                        .withMethodName("abs")
                        .withReturnType(intReturnType())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                        .build();

        assertThat(invocation.getMethodName()).isEqualTo("abs");
        assertThat(invocation.getArguments().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the owner type is missing")
    void shouldRejectMissingOwnerType() {
        assertThatThrownBy(() ->
                        new ExternalMethodInvocationExpressionBuilder()
                                .withMethodName("abs")
                                .withReturnType(intReturnType())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("ownerType must be set");
    }

    @Test
    @DisplayName("Should throw when the method name is missing")
    void shouldRejectMissingMethodName() {
        assertThatThrownBy(() ->
                        new ExternalMethodInvocationExpressionBuilder()
                                .withOwnerType(ownerType())
                                .withReturnType(intReturnType())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("methodName must be set");
    }

    @Test
    @DisplayName("Should throw when the return type is missing")
    void shouldRejectMissingReturnType() {
        assertThatThrownBy(() ->
                        new ExternalMethodInvocationExpressionBuilder()
                                .withOwnerType(ownerType())
                                .withMethodName("abs")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("returnType must be set");
    }

    @Test
    @DisplayName("Should seal the arguments against a downcast-and-mutate")
    void shouldSealArguments() {
        ExternalMethodInvocationExpression invocation =
                new ExternalMethodInvocationExpressionBuilder()
                        .withOwnerType(ownerType())
                        .withMethodName("abs")
                        .withReturnType(intReturnType())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(-1).build())
                        .build();

        KekropExpressionList arguments = (KekropExpressionList) invocation.getArguments();

        assertThat(arguments.isReadOnly()).isTrue();
        assertThatThrownBy(
                        () -> arguments.add(new IntLiteralExpressionBuilder().withValue(2).build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }
}

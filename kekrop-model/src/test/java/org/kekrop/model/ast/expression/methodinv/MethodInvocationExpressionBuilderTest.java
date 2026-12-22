package org.kekrop.model.ast.expression.methodinv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("MethodInvocationExpressionBuilder Tests")
class MethodInvocationExpressionBuilderTest {

    private static KekropMethod method() throws KekropStructureException {
        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Owner").build();
        KekropSimpleType voidType =
                new KekropSimpleTypeBuilder()
                        .withType(KekropSimpleType.SimpleTypeEnum.VOID)
                        .build();
        return new KekropPlainMethodBuilder()
                .withName("doWork")
                .withReturnType(voidType)
                .withOwnClass(owner)
                .build();
    }

    @Test
    @DisplayName("Should build a method invocation with arguments")
    void shouldBuildWithArguments() throws KekropStructureException {
        KekropMethod method = method();

        MethodInvocationExpression invocation =
                new MethodInvocationExpressionBuilder()
                        .withMethod(method)
                        .withArgument(new IntLiteralExpressionBuilder().withValue(1).build())
                        .build();

        assertThat(invocation.getMethod()).isSameAs(method);
        assertThat(invocation.getArguments().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the method is missing")
    void shouldRejectMissingMethod() {
        assertThatThrownBy(() -> new MethodInvocationExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("method must be set");
    }

    @Test
    @DisplayName("Should seal the arguments against a downcast-and-mutate")
    void shouldSealArguments() throws KekropStructureException {
        MethodInvocationExpression invocation =
                new MethodInvocationExpressionBuilder()
                        .withMethod(method())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(1).build())
                        .build();

        KekropExpressionList arguments = (KekropExpressionList) invocation.getArguments();

        assertThat(arguments.isReadOnly()).isTrue();
        assertThatThrownBy(
                        () -> arguments.add(new IntLiteralExpressionBuilder().withValue(2).build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    @DisplayName("Should not let continued builder use mutate an already-built invocation")
    void shouldNotLeakBuilderState() throws KekropStructureException {
        MethodInvocationExpressionBuilder builder =
                new MethodInvocationExpressionBuilder()
                        .withMethod(method())
                        .withArgument(new IntLiteralExpressionBuilder().withValue(1).build());

        MethodInvocationExpression first = builder.build();
        builder.withArgument(new IntLiteralExpressionBuilder().withValue(2).build());

        assertThat(first.getArguments().size()).isEqualTo(1);
    }
}

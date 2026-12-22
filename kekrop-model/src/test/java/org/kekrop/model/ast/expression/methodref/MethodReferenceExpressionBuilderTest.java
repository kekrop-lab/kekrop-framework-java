package org.kekrop.model.ast.expression.methodref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.KekropMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("MethodReferenceExpressionBuilder Tests")
class MethodReferenceExpressionBuilderTest {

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
    @DisplayName("Should build a method reference carrying its method")
    void shouldBuildWithMethod() throws KekropStructureException {
        KekropMethod method = method();

        MethodReferenceExpression reference =
                new MethodReferenceExpressionBuilder().withMethod(method).build();

        assertThat(reference.getMethod()).isSameAs(method);
        assertThat(reference.getQualifier()).isNull();
        assertThat(reference.getTypeQualifier()).isNull();
    }

    @Test
    @DisplayName("Should throw when the method is missing")
    void shouldRejectMissingMethod() {
        assertThatThrownBy(() -> new MethodReferenceExpressionBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("method must be set");
    }
}

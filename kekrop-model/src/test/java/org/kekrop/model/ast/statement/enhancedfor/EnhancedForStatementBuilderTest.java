package org.kekrop.model.ast.statement.enhancedfor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

@DisplayName("EnhancedForStatementBuilder Tests")
class EnhancedForStatementBuilderTest {

    private static KekropLocalVariable variable() throws KekropStructureException {
        KekropSimpleType type =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        return new KekropLocalVariableBuilder().withName("item").withType(type).build();
    }

    private static KekropExpression iterable() throws KekropStructureException {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(variable()).build();
    }

    private static KekropStatement body() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build an enhanced-for statement with variable, iterable and body")
    void shouldBuildComplete() throws KekropStructureException {
        KekropLocalVariable variable = variable();
        KekropExpression iterable = iterable();
        KekropStatement body = body();

        EnhancedForStatement statement =
                new EnhancedForStatementBuilder()
                        .withVariable(variable)
                        .withIterable(iterable)
                        .withBody(body)
                        .build();

        assertThat(statement.getVariable()).isSameAs(variable);
        assertThat(statement.getIterable()).isSameAs(iterable);
        assertThat(statement.getBody()).isSameAs(body);
    }

    @Test
    @DisplayName("Should throw when the variable is missing")
    void shouldRejectMissingVariable() throws KekropStructureException {
        KekropExpression iterable = iterable();
        assertThatThrownBy(() ->
                        new EnhancedForStatementBuilder()
                                .withIterable(iterable)
                                .withBody(body())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("variable must be set");
    }

    @Test
    @DisplayName("Should throw when the iterable is missing")
    void shouldRejectMissingIterable() throws KekropStructureException {
        KekropLocalVariable variable = variable();
        assertThatThrownBy(() ->
                        new EnhancedForStatementBuilder()
                                .withVariable(variable)
                                .withBody(body())
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("iterable must be set");
    }

    @Test
    @DisplayName("Should throw when the body is missing")
    void shouldRejectMissingBody() throws KekropStructureException {
        KekropLocalVariable variable = variable();
        KekropExpression iterable = iterable();
        assertThatThrownBy(() ->
                        new EnhancedForStatementBuilder()
                                .withVariable(variable)
                                .withIterable(iterable)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("body must be set");
    }
}

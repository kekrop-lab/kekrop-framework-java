package org.kekrop.model.ast.statement.try_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;

@DisplayName("TryStatementBuilder Tests")
class TryStatementBuilderTest {

    private static KekropStatement emptyReturn() {
        return new ReturnStatementBuilder().withExpression(null).build();
    }

    private static KekropComplexType exceptionType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.Exception").build();
    }

    @Test
    @DisplayName("Should build a try statement with a try block and a finally block")
    void shouldBuildWithTryAndFinally() {
        TryStatement statement =
                new TryStatementBuilder()
                        .withTryBlock(emptyReturn())
                        .withFinallyBlock(emptyReturn())
                        .build();

        assertThat(statement).isNotNull();
    }

    @Test
    @DisplayName("Should build a try statement with a catch clause")
    void shouldBuildWithCatchClause() {
        TryStatement statement =
                new TryStatementBuilder()
                        .withTryBlock(emptyReturn())
                        .withCatchClause(KekropTypeList.of(exceptionType()), "ex", emptyReturn())
                        .build();

        assertThat(statement).isNotNull();
    }

    @Test
    @DisplayName("Should throw KekropStructureException when the try block is missing")
    void shouldRejectMissingTryBlock() {
        assertThatThrownBy(() -> new TryStatementBuilder().withFinallyBlock(emptyReturn()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("tryBlock must be set");
    }

    @Test
    @DisplayName("Should reject a try statement that has neither catch, finally, nor resources")
    void shouldRejectBareTryBlock() {
        assertThatThrownBy(() -> new TryStatementBuilder().withTryBlock(emptyReturn()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("at least one catch clause");
    }

    @Test
    @DisplayName("Should seal a catch clause's types against a downcast-and-mutate")
    void shouldSealCatchClauseTypes() {
        TryStatement statement =
                new TryStatementBuilder()
                        .withTryBlock(emptyReturn())
                        .withCatchClause(KekropTypeList.of(exceptionType()), "ex", emptyReturn())
                        .build();

        // The getter is typed as a ReadOnly view but the runtime object is the mutable subclass;
        // a downcast must not provide a mutation path into the finished catch clause.
        KekropTypeList<?> types = (KekropTypeList<?>) statement.getCatchClauses().get(0).getTypes();

        assertThat(types.isReadOnly()).isTrue();
        assertThatThrownBy(types::clear)
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    @DisplayName("Should reject a catch clause with an invalid parameter name")
    void shouldRejectInvalidCatchParameterName() {
        assertThatThrownBy(() ->
                        new TryStatementBuilder()
                                .withTryBlock(emptyReturn())
                                .withCatchClause(
                                        KekropTypeList.of(exceptionType()),
                                        "bad-name",
                                        emptyReturn()))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid catch parameter name");
    }
}

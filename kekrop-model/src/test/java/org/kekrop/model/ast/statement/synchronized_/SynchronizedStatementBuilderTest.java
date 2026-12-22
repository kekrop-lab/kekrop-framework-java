package org.kekrop.model.ast.statement.synchronized_;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;

@DisplayName("SynchronizedStatementBuilder Tests")
class SynchronizedStatementBuilderTest {

    private static KekropExpression lock() {
        return new ThisExpressionBuilder().build();
    }

    private static KekropStatement body() {
        return new EmptyStatementBuilder().build();
    }

    @Test
    @DisplayName("Should build a synchronized statement with lock and body")
    void shouldBuildComplete() {
        KekropExpression lock = lock();
        KekropStatement body = body();

        SynchronizedStatement statement =
                new SynchronizedStatementBuilder().withLock(lock).withBody(body).build();

        assertThat(statement.getLock()).isSameAs(lock);
        assertThat(statement.getBody()).isSameAs(body);
    }

    @Test
    @DisplayName("Should throw when the lock is missing")
    void shouldRejectMissingLock() {
        assertThatThrownBy(() -> new SynchronizedStatementBuilder().withBody(body()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("lock and body must be set");
    }

    @Test
    @DisplayName("Should throw when the body is missing")
    void shouldRejectMissingBody() {
        assertThatThrownBy(() -> new SynchronizedStatementBuilder().withLock(lock()).build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("lock and body must be set");
    }
}

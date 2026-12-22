package org.kekrop.model.ast.statement.synchronized_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a {@code synchronized} statement.
 */
public final class SynchronizedStatement implements KekropStatement {
    @NotNull private final KekropExpression lock;
    @NotNull private final KekropStatement body;

    SynchronizedStatement(@NotNull KekropExpression lock, @NotNull KekropStatement body) {
        this.lock = lock;
        this.body = body;
    }

    @NotNull
    public KekropExpression getLock() {
        return lock;
    }

    @NotNull
    public KekropStatement getBody() {
        return body;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SynchronizedStatement that = (SynchronizedStatement) o;
        return Objects.equals(lock, that.lock) && Objects.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(lock, body);
    }
}

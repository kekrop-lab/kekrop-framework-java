package org.kekrop.model.ast.statement.synchronized_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link SynchronizedStatement}.
 */
public final class SynchronizedStatementBuilder {
    /**
     * Constructs a new {@code SynchronizedStatementBuilder}.
     */
    public SynchronizedStatementBuilder() {}

    private KekropExpression lock;
    private KekropStatement body;

    @NotNull
    public SynchronizedStatementBuilder withLock(@NotNull KekropExpression lock) {
        this.lock = lock;
        return this;
    }

    @NotNull
    public SynchronizedStatementBuilder withBody(@NotNull KekropStatement body) {
        this.body = body;
        return this;
    }

    @NotNull
    public SynchronizedStatement build() {
        if (lock == null || body == null) {
            throw new KekropStructureException("lock and body must be set");
        }
        return new SynchronizedStatement(lock, body);
    }
}

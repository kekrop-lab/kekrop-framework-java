package org.kekrop.model.ast.statement.try_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;
import org.kekrop.model.ast.statement.try_.list.ReadOnlyKekropCatchClauseList;

/**
 * Represents a {@code try} statement.
 */
public final class TryStatement implements KekropStatement {
    private final ReadOnlyKekropStatementList resources;
    private final KekropStatement tryBlock;
    private final ReadOnlyKekropCatchClauseList catchClauses;
    @Nullable private final KekropStatement finallyBlock;

    TryStatement(
            @NotNull ReadOnlyKekropStatementList resources,
            @NotNull KekropStatement tryBlock,
            @NotNull ReadOnlyKekropCatchClauseList catchClauses,
            @Nullable KekropStatement finallyBlock) {
        this.resources = resources;
        this.tryBlock = tryBlock;
        this.catchClauses = catchClauses;
        this.finallyBlock = finallyBlock;
    }

    @NotNull
    public ReadOnlyKekropStatementList getResources() {
        return resources;
    }

    @NotNull
    public KekropStatement getTryBlock() {
        return tryBlock;
    }

    @NotNull
    public ReadOnlyKekropCatchClauseList getCatchClauses() {
        return catchClauses;
    }

    @Nullable
    public KekropStatement getFinallyBlock() {
        return finallyBlock;
    }

    /**
     * Equality and {@link #hashCode()} delegate to the content-only equality of the underlying
     * {@code Kekrop*} collection(s), which intentionally ignores each collection's concrete kind
     * (see {@code KekropList}/{@code KekropMap}). Two otherwise-identical nodes whose collections
     * differ only in <em>kind</em>, not contents, can therefore collide; avoid relying on
     * cross-kind distinctness when using this node as a {@code Set} element or {@code Map} key.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TryStatement that = (TryStatement) o;
        return Objects.equals(resources, that.resources)
                && Objects.equals(tryBlock, that.tryBlock)
                && Objects.equals(catchClauses, that.catchClauses)
                && Objects.equals(finallyBlock, that.finallyBlock);
    }

    @Override
    public int hashCode() {
        return Objects.hash(resources, tryBlock, catchClauses, finallyBlock);
    }
}

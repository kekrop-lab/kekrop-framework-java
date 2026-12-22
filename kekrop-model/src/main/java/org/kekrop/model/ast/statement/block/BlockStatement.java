package org.kekrop.model.ast.statement.block;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;

/**
 * Represents a block of statements enclosed in braces {@code { ... }}.
 */
public final class BlockStatement implements KekropStatement {
    private final ReadOnlyKekropStatementList statements;

    BlockStatement(@NotNull ReadOnlyKekropStatementList statements) {
        this.statements = statements;
    }

    @NotNull
    public ReadOnlyKekropStatementList getStatements() {
        return statements;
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
        BlockStatement that = (BlockStatement) o;
        return Objects.equals(statements, that.statements);
    }

    @Override
    public int hashCode() {
        return Objects.hash(statements);
    }
}

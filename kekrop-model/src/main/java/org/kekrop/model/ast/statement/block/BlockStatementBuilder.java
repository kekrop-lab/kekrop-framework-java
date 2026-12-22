package org.kekrop.model.ast.statement.block;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.list.KekropStatementList;

/**
 * A builder for {@link BlockStatement}.
 */
public final class BlockStatementBuilder {
    /**
     * Constructs a new {@code BlockStatementBuilder}.
     */
    public BlockStatementBuilder() {}

    private KekropStatementList statements = KekropStatementList.empty();

    @NotNull
    public BlockStatementBuilder withStatement(@NotNull KekropStatement statement) {
        if (this.statements.isReadOnly()) {
            this.statements = KekropStatementList.copyOf(this.statements);
        }
        this.statements.add(statement);
        return this;
    }

    @NotNull
    public BlockStatement build() {
        KekropStatementList sealedStatements = KekropStatementList.copyOf(statements);
        sealedStatements.seal();
        return new BlockStatement(sealedStatements);
    }
}

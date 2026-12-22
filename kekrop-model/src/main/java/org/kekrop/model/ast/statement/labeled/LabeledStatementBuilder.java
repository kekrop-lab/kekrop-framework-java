package org.kekrop.model.ast.statement.labeled;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link LabeledStatement}.
 */
public final class LabeledStatementBuilder {
    /**
     * Constructs a new {@code LabeledStatementBuilder}.
     */
    public LabeledStatementBuilder() {}

    private String label;
    private KekropStatement statement;

    @NotNull
    public LabeledStatementBuilder withLabel(@NotNull String label) {
        this.label = label;
        return this;
    }

    @NotNull
    public LabeledStatementBuilder withStatement(@NotNull KekropStatement statement) {
        this.statement = statement;
        return this;
    }

    @NotNull
    public LabeledStatement build() {
        if (label == null) {
            throw new KekropStructureException("label must be set");
        }
        if (label.isEmpty()) {
            throw new KekropStructureException("label cannot be empty");
        }
        if (statement == null) {
            throw new KekropStructureException("statement must be set");
        }
        return new LabeledStatement(label, statement);
    }
}

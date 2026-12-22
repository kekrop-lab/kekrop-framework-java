package org.kekrop.model.ast.statement.labeled;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * Represents a labeled statement (e.g., {@code label: statement}).
 */
public final class LabeledStatement implements KekropStatement {
    private final String label;
    private final KekropStatement statement;

    LabeledStatement(@NotNull String label, @NotNull KekropStatement statement) {
        if (label.isEmpty()) {
            throw new IllegalArgumentException("label cannot be empty");
        }
        this.label = label;
        this.statement = statement;
    }

    @NotNull
    public String getLabel() {
        return label;
    }

    @NotNull
    public KekropStatement getStatement() {
        return statement;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        LabeledStatement that = (LabeledStatement) o;
        return Objects.equals(label, that.label) && Objects.equals(statement, that.statement);
    }

    @Override
    public int hashCode() {
        return Objects.hash(label, statement);
    }
}

package org.kekrop.model.ast.switch_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.list.ReadOnlyKekropStatementList;

/**
 * Builder for {@link SwitchCase}.
 * <p>
 * Lives in the same package as {@link SwitchCase} so it can invoke its package-private
 * constructor, while remaining the single public entry point for assembling switch cases from
 * sibling builder packages (statement/expression switches).
 */
public final class SwitchCaseBuilder {
    /**
     * Constructs a new {@code SwitchCaseBuilder}.
     */
    public SwitchCaseBuilder() {}

    private ReadOnlyKekropExpressionList labels = KekropExpressionList.empty();
    private ReadOnlyKekropStatementList statements = KekropStatementList.empty();
    private boolean isDefault;

    /**
     * Sets the case labels (the expressions matched by this case).
     *
     * @param labels the case labels
     * @return this builder instance
     */
    @NotNull
    public SwitchCaseBuilder withLabels(@NotNull ReadOnlyKekropExpressionList labels) {
        this.labels = labels;
        return this;
    }

    /**
     * Sets the statements executed by this case.
     *
     * @param statements the case body statements
     * @return this builder instance
     */
    @NotNull
    public SwitchCaseBuilder withStatements(@NotNull ReadOnlyKekropStatementList statements) {
        this.statements = statements;
        return this;
    }

    /**
     * Marks whether this case is the {@code default} case.
     *
     * @param isDefault {@code true} if this is the default case
     * @return this builder instance
     */
    @NotNull
    public SwitchCaseBuilder withDefault(boolean isDefault) {
        this.isDefault = isDefault;
        return this;
    }

    /**
     * Builds and returns a {@code SwitchCase} instance. The supplied label and statement lists are
     * defensively copied and sealed by the model constructor.
     *
     * @return the constructed switch case
     */
    @NotNull
    public SwitchCase build() {
        return new SwitchCase(labels, statements, isDefault);
    }
}

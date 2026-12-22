package org.kekrop.model.ast.statement.for_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

/**
 * A builder for {@link ForStatement}.
 */
public final class ForStatementBuilder {
    /**
     * Constructs a new {@code ForStatementBuilder}.
     */
    public ForStatementBuilder() {}

    private KekropStatement initialization;
    private KekropExpression condition;
    private KekropExpression update;
    private KekropStatement body;

    /**
     * Sets the initialization statement of the {@code for} loop.
     * This section is optional and can be {@code null}.
     *
     * @param initialization the initialization statement
     * @return this builder instance
     */
    @NotNull
    public ForStatementBuilder withInitialization(@Nullable KekropStatement initialization) {
        this.initialization = initialization;
        return this;
    }

    /**
     * Sets the condition expression of the {@code for} loop.
     * If {@code null}, the condition is treated as {@code true}.
     *
     * @param condition the condition expression
     * @return this builder instance
     */
    @NotNull
    public ForStatementBuilder withCondition(@Nullable KekropExpression condition) {
        this.condition = condition;
        return this;
    }

    /**
     * Sets the update expression of the {@code for} loop.
     * This section is optional and can be {@code null}.
     *
     * @param update the update expression
     * @return this builder instance
     */
    @NotNull
    public ForStatementBuilder withUpdate(@Nullable KekropExpression update) {
        this.update = update;
        return this;
    }

    /**
     * Sets the body of the {@code for} loop.
     * The body is mandatory and cannot be {@code null}.
     *
     * @param body the body statement
     * @return this builder instance
     */
    @NotNull
    public ForStatementBuilder withBody(@NotNull KekropStatement body) {
        this.body = body;
        return this;
    }

    @NotNull
    public ForStatement build() throws KekropStructureException {
        if (body == null) {
            throw new KekropStructureException("body must be set");
        }
        return new ForStatement(initialization, condition, update, body);
    }
}

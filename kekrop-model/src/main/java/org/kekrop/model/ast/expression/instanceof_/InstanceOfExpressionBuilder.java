package org.kekrop.model.ast.expression.instanceof_;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.KekropType;

/**
 * A builder for {@link InstanceOfExpression}.
 */
public final class InstanceOfExpressionBuilder {
    /**
     * Constructs a new {@code InstanceOfExpressionBuilder}.
     */
    public InstanceOfExpressionBuilder() {}

    private KekropExpression expression;
    private KekropType type;
    private String patternVariableName;

    @NotNull
    public InstanceOfExpressionBuilder withExpression(@NotNull KekropExpression expression) {
        this.expression = expression;
        return this;
    }

    @NotNull
    public InstanceOfExpressionBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public InstanceOfExpressionBuilder withPatternVariableName(
            @Nullable String patternVariableName) {
        this.patternVariableName = patternVariableName;
        return this;
    }

    /**
     * Builds and returns an {@link InstanceOfExpression} instance.
     *
     * @return the constructed instance of expression
     * @throws KekropStructureException if the builder state is invalid
     */
    @NotNull
    public InstanceOfExpression build() throws KekropStructureException {
        validate();
        return new InstanceOfExpression(expression, type, patternVariableName);
    }

    private void validate() throws KekropStructureException {
        if (expression == null || type == null) {
            throw new KekropStructureException("expression and type must be set");
        }
    }
}

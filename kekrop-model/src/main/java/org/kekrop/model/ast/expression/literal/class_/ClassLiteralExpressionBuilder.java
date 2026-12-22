package org.kekrop.model.ast.expression.literal.class_;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.type.KekropType;

/**
 * A builder for {@link ClassLiteralExpression}.
 */
public final class ClassLiteralExpressionBuilder {
    /**
     * Constructs a new {@code ClassLiteralExpressionBuilder}.
     */
    public ClassLiteralExpressionBuilder() {}

    private KekropType type;

    @NotNull
    public ClassLiteralExpressionBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public ClassLiteralExpression build() {
        if (type == null) {
            throw new KekropStructureException("type must be set");
        }
        return new ClassLiteralExpression(type);
    }
}

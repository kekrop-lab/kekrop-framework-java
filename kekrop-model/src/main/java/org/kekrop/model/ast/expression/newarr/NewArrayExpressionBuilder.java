package org.kekrop.model.ast.expression.newarr;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.KekropExpressionList;
import org.kekrop.model.ast.type.KekropType;

/**
 * A builder for {@link NewArrayExpression}.
 */
public final class NewArrayExpressionBuilder {
    /**
     * Constructs a new {@code NewArrayExpressionBuilder}.
     */
    public NewArrayExpressionBuilder() {}

    private KekropType type;
    private KekropExpressionList dimensions = KekropExpressionList.empty();
    private KekropExpressionList initializers = KekropExpressionList.empty();

    @NotNull
    public NewArrayExpressionBuilder withType(@NotNull KekropType type) {
        this.type = type;
        return this;
    }

    @NotNull
    public NewArrayExpressionBuilder withDimension(@NotNull KekropExpression dimension) {
        if (this.dimensions.isReadOnly()) {
            this.dimensions = KekropExpressionList.copyOf(this.dimensions);
        }
        this.dimensions.add(dimension);
        return this;
    }

    @NotNull
    public NewArrayExpressionBuilder withInitializer(@NotNull KekropExpression initializer) {
        if (this.initializers.isReadOnly()) {
            this.initializers = KekropExpressionList.copyOf(this.initializers);
        }
        this.initializers.add(initializer);
        return this;
    }

    @NotNull
    public NewArrayExpression build() {
        if (type == null) {
            throw new KekropStructureException("type must be set");
        }
        // Defensive copies so that continued use of this builder after build()
        // cannot mutate the already-constructed (immutable) expression.
        KekropExpressionList sealedDimensions = KekropExpressionList.copyOf(dimensions);
        sealedDimensions.seal();
        KekropExpressionList sealedInitializers = KekropExpressionList.copyOf(initializers);
        sealedInitializers.seal();
        return new NewArrayExpression(type, sealedDimensions, sealedInitializers);
    }
}

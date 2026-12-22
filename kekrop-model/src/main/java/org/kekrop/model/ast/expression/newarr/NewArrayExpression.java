package org.kekrop.model.ast.expression.newarr;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.type.KekropType;

/**
 * Represents an array creation expression (e.g., {@code new int[10]} or {@code new String[]{"a", "b"}}).
 */
public final class NewArrayExpression implements KekropExpression {
    private final KekropType type;
    private final ReadOnlyKekropExpressionList dimensions;
    private final ReadOnlyKekropExpressionList initializers;

    NewArrayExpression(
            @NotNull KekropType type,
            @NotNull ReadOnlyKekropExpressionList dimensions,
            @NotNull ReadOnlyKekropExpressionList initializers) {
        this.type = type;
        this.dimensions = dimensions;
        this.initializers = initializers;
    }

    @NotNull
    public KekropType getType() {
        return type;
    }

    @NotNull
    public ReadOnlyKekropExpressionList getDimensions() {
        return dimensions;
    }

    @NotNull
    public ReadOnlyKekropExpressionList getInitializers() {
        return initializers;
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
        NewArrayExpression that = (NewArrayExpression) o;
        return Objects.equals(type, that.type)
                && Objects.equals(dimensions, that.dimensions)
                && Objects.equals(initializers, that.initializers);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, dimensions, initializers);
    }
}

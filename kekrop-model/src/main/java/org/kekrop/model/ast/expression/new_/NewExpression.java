package org.kekrop.model.ast.expression.new_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.list.ReadOnlyKekropExpressionList;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Represents an object creation expression (e.g., {@code new String("abc")}).
 */
public final class NewExpression implements KekropExpression {
    private final KekropComplexType type;
    private final ReadOnlyKekropExpressionList arguments;
    private final KekropClass<?> body;

    NewExpression(
            @NotNull KekropComplexType type,
            @NotNull ReadOnlyKekropExpressionList arguments,
            @Nullable KekropClass<?> body) {
        this.type = type;
        this.arguments = arguments;
        this.body = body;
    }

    @NotNull
    public KekropComplexType getType() {
        return type;
    }

    @NotNull
    public ReadOnlyKekropExpressionList getArguments() {
        return arguments;
    }

    @Nullable
    public KekropClass<?> getBody() {
        return body;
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
        NewExpression that = (NewExpression) o;
        return Objects.equals(type, that.type)
                && Objects.equals(arguments, that.arguments)
                && Objects.equals(body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, arguments, body);
    }
}

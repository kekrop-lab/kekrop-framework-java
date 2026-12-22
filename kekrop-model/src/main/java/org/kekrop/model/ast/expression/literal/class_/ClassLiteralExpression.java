package org.kekrop.model.ast.expression.literal.class_;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.type.KekropType;

/**
 * An expression representing a class literal (e.g., {@code MyClass.class}).
 */
public final class ClassLiteralExpression implements KekropExpression {
    private final KekropType type;

    ClassLiteralExpression(@NotNull KekropType type) {
        this.type = type;
    }

    @NotNull
    public KekropType getType() {
        return type;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ClassLiteralExpression that = (ClassLiteralExpression) o;
        return Objects.equals(type, that.type);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type);
    }
}
